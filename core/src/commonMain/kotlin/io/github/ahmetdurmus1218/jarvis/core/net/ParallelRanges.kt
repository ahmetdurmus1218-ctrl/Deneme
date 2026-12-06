package io.github.ahmetdurmus1218.jarvis.core.net

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Plans the download of one file over several connections at once. Download servers (Kiwix's mirror,
 * Hugging Face's CDN) limit the speed of a single connection; a few connections side by side, each
 * fetching its own piece with a Range request, fill the line much better.
 *
 * There is no network code here: the caller fetches each piece and writes it at its own position.
 * The file is cut into pieces of [chunk] bytes, handed out in order, so the finished part is always
 * a [prefix] plus at most a few pieces past it. Resuming keeps working as before: after a failure the
 * caller cuts the file back to [prefix] (the bytes past it may have gaps), and the next attempt
 * continues from there.
 */
class ParallelRanges(
    /** First byte still missing (what is before it is already on disk). */
    private val from: Long,
    /** Size of the whole file. */
    private val size: Long,
    private val chunk: Long = CHUNK_BYTES,
) {
    init {
        require(from in 0..size) { "from $from outside 0..$size" }
        require(chunk > 0) { "chunk must be positive" }
    }

    private val starts: List<Long> = run {
        val out = ArrayList<Long>()
        var s = from
        while (s < size) { out.add(s); s += chunk }
        out
    }
    private val done = BooleanArray(starts.size)
    private var nextPiece = 0
    private var firstUndone = 0
    private val lock = Mutex()

    /** Number of pieces still to fetch when the run started. */
    val pieces: Int get() = starts.size

    /** Everything before this offset is on disk with no gaps. */
    var prefix: Long = from
        private set

    /**
     * Fetches all pieces with up to [connections] at a time. [fetch] must write exactly the bytes
     * `start until endExclusive` or throw; the first failure stops the others and is thrown from here
     * (read [prefix] then). [onPrefix] is called, in order, each time the gap-free part grows.
     */
    suspend fun run(
        connections: Int = CONNECTIONS,
        onPrefix: (Long) -> Unit = {},
        fetch: suspend (start: Long, endExclusive: Long) -> Unit,
    ) = coroutineScope {
        repeat(minOf(connections.coerceAtLeast(1), starts.size)) {
            launch {
                while (true) {
                    val i = lock.withLock { if (nextPiece < starts.size) nextPiece++ else -1 }
                    if (i < 0) break
                    val start = starts[i]
                    fetch(start, minOf(start + chunk, size))
                    lock.withLock {
                        done[i] = true
                        val before = prefix
                        while (firstUndone < starts.size && done[firstUndone]) firstUndone++
                        prefix = if (firstUndone == starts.size) size else starts[firstUndone]
                        if (prefix != before) onPrefix(prefix)
                    }
                }
            }
        }
    }

    companion object {
        /** 16 MB pieces: few enough requests, little lost when a connection drops. */
        const val CHUNK_BYTES: Long = 16L shl 20
        const val CONNECTIONS = 4
        /** Smaller files are not worth splitting. */
        const val MIN_PARALLEL_BYTES: Long = 32L shl 20

        /** Whether [remaining] bytes are worth several connections. */
        fun worthIt(remaining: Long): Boolean = remaining >= MIN_PARALLEL_BYTES

        /** "bytes 100-199/1000" → 100 (null when missing or malformed). */
        fun contentRangeStart(header: String?): Long? =
            header?.let { Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$").find(it.trim())?.groupValues?.get(1)?.toLongOrNull() }

        /** "bytes 100-199/1000" → 1000 (null when missing, unknown "*" or malformed). */
        fun contentRangeTotal(header: String?): Long? =
            header?.let { Regex("^bytes (\\d+)-(\\d+)/(\\d+)$").find(it.trim())?.groupValues?.get(3)?.toLongOrNull() }
    }
}
