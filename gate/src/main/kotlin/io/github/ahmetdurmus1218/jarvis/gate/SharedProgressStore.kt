package io.github.ahmetdurmus1218.jarvis.gate

import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress

/**
 * The piece record of one transfer, kept in two places: the gate's own store and Rick's copy next
 * to the partial file (Rick owns that file). Either may be missing or behind: the gate's after it
 * was reinstalled or its data cleared, Rick's if it died before writing the last update. Both only
 * ever name bytes already forced to disk, so the one that trusts more of the file is used.
 */
class SharedProgressStore(
    private val own: GateDownloader.ProgressStore,
    /** What Rick sent with the request (null: Rick has none, or is older than 1.18). */
    private val fromRick: PieceProgress?,
    private val size: Long,
    /** Sends the new record (null: cleared) to Rick. */
    private val toRick: (PieceProgress?) -> Unit,
) : GateDownloader.ProgressStore {
    override fun get(sha256: String): PieceProgress? =
        listOfNotNull(own.get(sha256), fromRick).maxByOrNull { it.completeBytes(size) }

    override fun set(sha256: String, progress: PieceProgress) {
        own.set(sha256, progress)
        toRick(progress)
    }

    override fun clear(sha256: String) {
        own.clear(sha256)
        toRick(null)
    }
}
