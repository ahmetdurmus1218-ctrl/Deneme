package io.github.ahmetdurmus1218.jarvis.core.map

/** Whole numbers to whole numbers, without boxes: a route looks at tens of thousands of junctions. */
class IntMap(start: Int = 1024) {
    private var keys = IntArray(start) { EMPTY }
    private var values = IntArray(start)
    var size = 0; private set

    private fun slot(k: Int): Int {
        var i = (k * -1640531527) ushr 7 and (keys.size - 1)
        while (keys[i] != EMPTY && keys[i] != k) i = (i + 1) and (keys.size - 1)
        return i
    }
    fun get(k: Int, none: Int): Int = slot(k).let { if (keys[it] == k) values[it] else none }
    operator fun contains(k: Int): Boolean = keys[slot(k)] == k
    operator fun set(k: Int, v: Int) {
        var i = slot(k)
        if (keys[i] != k) {
            if (++size * 2 > keys.size) {
                val ok = keys; val ov = values
                keys = IntArray(ok.size * 2) { EMPTY }; values = IntArray(ok.size * 2)
                for (j in ok.indices) if (ok[j] != EMPTY) { val n = slot(ok[j]); keys[n] = ok[j]; values[n] = ov[j] }
                i = slot(k)
            }
            keys[i] = k
        }
        values[i] = v
    }
    inline fun forEach(use: (Int, Int) -> Unit) { for (i in 0 until room()) if (keyAt(i) != EMPTY) use(keyAt(i), valueAt(i)) }
    fun room() = keys.size
    fun keyAt(i: Int) = keys[i]
    fun valueAt(i: Int) = values[i]

    companion object { const val EMPTY = Int.MIN_VALUE }
}

/** Smallest cost first. */
class CostHeap {
    private var a = LongArray(1024)
    var size = 0; private set
    fun add(cost: Int, item: Int) {
        if (size == a.size) a = a.copyOf(size * 2)
        val x = (cost.toLong() shl 32) or (item.toLong() and 0xffffffffL)
        var i = size++
        while (i > 0) { val p = (i - 1) shr 1; if (a[p] <= x) break; a[i] = a[p]; i = p }
        a[i] = x
    }
    val topCost: Int get() = if (size == 0) Int.MAX_VALUE else (a[0] ushr 32).toInt()
    fun take(): Int {
        val top = a[0].toInt()
        val x = a[--size]
        var i = 0
        while (true) {
            var c = i * 2 + 1
            if (c >= size) break
            if (c + 1 < size && a[c + 1] < a[c]) c++
            if (a[c] >= x) break
            a[i] = a[c]; i = c
        }
        a[i] = x
        return top
    }
    fun clear() { size = 0 }
}
