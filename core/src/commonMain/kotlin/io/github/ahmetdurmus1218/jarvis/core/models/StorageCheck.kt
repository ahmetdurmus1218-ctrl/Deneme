package io.github.ahmetdurmus1218.jarvis.core.models

/**
 * Free-space rules for downloads and the "storage almost full" warning. A full phone stops working
 * properly (photos, messages, updates), so Rick never fills it to the last byte.
 */
object StorageCheck {
    /** Always left free for the phone itself after a download. */
    const val RESERVE_BYTES: Long = 1_000_000_000L

    /** Below this, Rick warns that storage is running out. */
    const val LOW_BYTES: Long = 2_000_000_000L

    /** True when [needed] bytes fit into [free] and [RESERVE_BYTES] still remain. Unknown free space (<= 0) never blocks. */
    fun fits(free: Long, needed: Long): Boolean = free <= 0 || free - needed >= RESERVE_BYTES

    /** How much the user has to free up before [needed] bytes fit. */
    fun shortfall(free: Long, needed: Long): Long = (needed + RESERVE_BYTES - free).coerceAtLeast(0)

    fun notEnoughText(free: Long, needed: Long): String =
        "Yer yetersiz: ${formatBytes(needed)} gerekiyor, ${formatBytes(free.coerceAtLeast(0))} boş. " +
            "Önce yaklaşık ${formatBytes(shortfall(free, needed))} yer açın (telefonun kendisi için 1 GB boş bırakılır)."

    /** The warning shown while free space is low; null when there is enough (or it is unknown). */
    fun lowWarning(free: Long): String? =
        if (free in 1 until LOW_BYTES) {
            "Depolama dolmak üzere: yalnızca ${formatBytes(free)} boş. Kullanmadığınız kitapları ya da modelleri silerek yer açabilirsiniz."
        } else {
            null
        }
}
