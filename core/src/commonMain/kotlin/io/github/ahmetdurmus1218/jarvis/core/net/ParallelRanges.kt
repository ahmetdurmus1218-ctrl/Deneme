package io.github.ahmetdurmus1218.jarvis.core.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * How far a split download got: everything before [prefix] is on disk with no gaps, and the pieces
 * starting at [done] (each [chunk] bytes, the last one shorter) are complete too. Kept on disk next to
 * the partial file, so a stopped download (dropped connection, Rick closed, phone restarted) continues
 * without fetching a finished piece again.
 */
data class PieceProgress(val prefix: Long, val chunk: Long, val done: Set<Long> = emptySet()) {
    /** Bytes complete so far (prefix plus the finished pieces past it). */
    fun completeBytes(size: Long): Long = prefix + done.sumOf { minOf(it + chunk, size) - it }

    fun encode(): String = "$prefix|$chunk|" + done.sorted().joinToString(",")

    companion object {
        fun decode(text: String?): PieceProgress? {
            val parts = text?.trim()?.split('|') ?: return null
            if (parts.size == 1) return parts[0].toLongOrNull()?.takeIf { it >= 0 }?.let { PieceProgress(it, ParallelRanges.CHUNK_BYTES) } // 1.6.1: prefix only
            if (parts.size != 3) return null
            val prefix = parts[0].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val chunk = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
            val done = parts[2].split(',').filter { it.isNotBlank() }.map { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: return null }.toSet()
            return PieceProgress(prefix, chunk, done)
        }
    }
}

/**
 * Plans the download of one file over several connections, and from several servers (mirrors), at once.
 * Download servers limit the speed of one connection, and some servers are much faster than others;
 * pieces fetched side by side with Range requests fill the line, and a fast server simply takes more
 * pieces than a slow one.
 *
 * There is no network code here: each lane (one connection to one server) fetches a piece and writes
 * it at its own position. A piece that fails goes back to the queue for another lane; a lane that keeps
 * failing stops, the others carry on. The run fails only when every lane has given up (or on a [fatal]
 * error such as a cancel). [progress] always says what is complete, so nothing finished is fetched again.
 */
class ParallelRanges(
    /** Where the file stands now (what is already on disk). */
    start: PieceProgress,
    /** Size of the whole file. */
    private val size: Long,
) {
    private val chunk = start.chunk

    init {
        require(start.prefix in 0..size) { "prefix ${start.prefix} outside 0..$size" }
        require(chunk > 0) { "chunk must be positive" }
    }

    private val starts: List<Long> = run {
        val out = ArrayList<Long>()
        var s = start.prefix
        while (s < size) { out.add(s); s += chunk }
        out
    }
    private val done = BooleanArray(starts.size) { starts[it] in start.done }
    private val queue = ArrayDeque(starts.indices.filter { !done[it] })
    private var inProgress = 0
    private var firstUndone = 0
    private val lock = Mutex()

    /** Number of pieces still to fetch when the run started. */
    val pieces: Int get() = queue.size

    /** What is complete now (gap-free prefix plus finished pieces past it). */
    var progress: PieceProgress = advance(start)
        private set

    private fun advance(p: PieceProgress): PieceProgress {
        while (firstUndone < starts.size && done[firstUndone]) firstUndone++
        val prefix = if (firstUndone == starts.size) size else starts[firstUndone]
        val later = buildSet { for (i in firstUndone until starts.size) if (done[i]) add(starts[i]) }
        return p.copy(prefix = maxOf(p.prefix, prefix), done = later)
    }

    /** Same [fetch] on [connections] lanes (one server). */
    suspend fun run(
        connections: Int = CONNECTIONS,
        onProgress: (PieceProgress) -> Unit = {},
        fatal: (Throwable) -> Boolean = { false },
        retryDelayMs: Long = RETRY_DELAY_MS,
        fetch: suspend (start: Long, endExclusive: Long) -> Unit,
    ) = runLanes(List(connections.coerceAtLeast(1)) { fetch }, onProgress, fatal, retryDelayMs)

    /**
     * Fetches all pieces over [lanes] (each one connection, possibly to different servers). [onProgress]
     * is called, in order, after every finished piece. Throws the last error when every lane gave up
     * before the file was complete, or at once on a [fatal] error.
     */
    suspend fun runLanes(
        lanes: List<suspend (start: Long, endExclusive: Long) -> Unit>,
        onProgress: (PieceProgress) -> Unit = {},
        fatal: (Throwable) -> Boolean = { false },
        retryDelayMs: Long = RETRY_DELAY_MS,
        maxLaneFailures: Int = MAX_LANE_FAILURES,
    ) {
        var lastError: Throwable? = null
        coroutineScope {
            for (fetch in lanes) launch {
                var failures = 0
                while (true) {
                    val i: Int = lock.withLock {
                        val next = queue.removeFirstOrNull()
                        when {
                            next != null -> { inProgress++; next }
                            inProgress == 0 -> -1 // nothing left anywhere: this lane is done
                            else -> -2 // others are still working; a piece may come back
                        }
                    }
                    if (i == -1) break
                    if (i == -2) { delay(WAIT_MS); continue }
                    val start = starts[i]
                    try {
                        fetch(start, minOf(start + chunk, size))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        lock.withLock {
                            queue.addLast(i) // tried again later, by any lane; the other pieces go on meanwhile
                            inProgress--
                            lastError = e
                        }
                        if (fatal(e)) throw e
                        if (++failures >= maxLaneFailures) break // this connection gives up; the others go on
                        delay(retryDelayMs * failures)
                        continue
                    }
                    failures = 0
                    lock.withLock {
                        done[i] = true
                        inProgress--
                        progress = advance(progress)
                        onProgress(progress)
                    }
                }
            }
        }
        if (progress.prefix < size) throw lastError ?: IllegalStateException("İndirme tamamlanamadı")
    }

    companion object {
        /** 16 MB pieces: few enough requests, little lost when a connection drops. */
        const val CHUNK_BYTES: Long = 16L shl 20
        /** Connections when there is one server. */
        const val CONNECTIONS = 4
        /** Connections per server when there are mirrors, and the most in total. */
        const val PER_SOURCE = 2
        const val MAX_LANES = 10
        /** Smaller files are not worth splitting. */
        const val MIN_PARALLEL_BYTES: Long = 32L shl 20
        const val MAX_LANE_FAILURES = 4
        const val RETRY_DELAY_MS = 1_500L
        private const val WAIT_MS = 200L

        /** Whether [remaining] bytes are worth several connections. */
        fun worthIt(remaining: Long): Boolean = remaining >= MIN_PARALLEL_BYTES

        /** How many connections each of [sources] servers gets. */
        fun lanesPerSource(sources: Int): Int = when {
            sources <= 0 -> 0
            sources == 1 -> CONNECTIONS
            else -> maxOf(1, minOf(PER_SOURCE, MAX_LANES / sources))
        }

        /** "bytes 100-199/1000" → 100 (null when missing or malformed). */
        fun contentRangeStart(header: String?): Long? =
            header?.let { Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$").find(it.trim())?.groupValues?.get(1)?.toLongOrNull() }

        /** "bytes 100-199/1000" → 1000 (null when missing, unknown "*" or malformed). */
        fun contentRangeTotal(header: String?): Long? =
            header?.let { Regex("^bytes (\\d+)-(\\d+)/(\\d+)$").find(it.trim())?.groupValues?.get(3)?.toLongOrNull() }
    }
}
