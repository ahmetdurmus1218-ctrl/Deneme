package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.CarRouter
import io.github.ahmetdurmus1218.jarvis.core.map.CostHeap

/**
 * Prepares the fast car search: junctions are taken out one by one, the least important first, and a shortcut
 * replaces every fastest way that led over one. The result keeps for each junction only the arcs to more
 * important ones, which is all [CarRouter] needs.
 */
class Contraction(private val n: Int, from: IntArray, to: IntArray, cost: IntArray, code: IntArray, private val log: (String) -> Unit = {}) {
    // Rows of (junction, cost, link) for the ways out of and into each junction that is still there.
    private val out = arrayOfNulls<IntArray>(n); private val outN = IntArray(n)
    private val inn = arrayOfNulls<IntArray>(n); private val inN = IntArray(n)
    private val gone = BooleanArray(n)
    private val depth = IntArray(n)
    /** The finished arcs of each junction: target, cost with direction bits, link. */
    val up = arrayOfNulls<IntArray>(n)

    init { for (i in from.indices) if (from[i] != to[i]) { put(out, outN, from[i], to[i], cost[i], code[i]); put(inn, inN, to[i], from[i], cost[i], code[i]) } }

    private fun put(rows: Array<IntArray?>, size: IntArray, at: Int, other: Int, cost: Int, link: Int) {
        var r = rows[at] ?: IntArray(9).also { rows[at] = it }
        val m = size[at] * 3
        var i = 0
        while (i < m) { if (r[i] == other) { if (cost < r[i + 1]) { r[i + 1] = cost; r[i + 2] = link }; return }; i += 3 }
        if (m == r.size) { r = r.copyOf(m * 2); rows[at] = r }
        r[m] = other; r[m + 1] = cost; r[m + 2] = link; size[at]++
    }

    private fun drop(rows: Array<IntArray?>, size: IntArray, at: Int, other: Int) {
        val r = rows[at] ?: return; val m = size[at] * 3
        var i = 0
        while (i < m) { if (r[i] == other) { r[i] = r[m - 3]; r[i + 1] = r[m - 2]; r[i + 2] = r[m - 1]; size[at]--; return }; i += 3 }
    }

    /** One small search per thread, reused. */
    private inner class Witness {
        val cost = IntArray(n) { Int.MAX_VALUE }; val touched = Ints(256); val heap = CostHeap()
        fun run(from: Int, skip: Int, most: Int, settle: Int) {
            for (i in 0 until touched.size) cost[touched[i]] = Int.MAX_VALUE
            touched.size = 0; heap.clear()
            cost[from] = 0; touched.add(from); heap.add(0, from)
            var left = settle
            while (heap.size > 0 && left-- > 0) {
                val c = heap.topCost; val u = heap.take()
                if (c > cost[u]) { left++; continue }
                if (c > most) return
                val r = out[u] ?: continue
                var i = 0; val m = outN[u] * 3
                while (i < m) {
                    val v = r[i]; val d = c + r[i + 1]
                    if (v != skip && d < cost[v] && d <= most) { if (cost[v] == Int.MAX_VALUE) touched.add(v); cost[v] = d; heap.add(d, v) }
                    i += 3
                }
            }
        }
    }
    private val witnesses = ThreadLocal.withInitial { Witness() }

    /** How many shortcuts taking [v] out needs; [make] adds them. */
    private fun shortcuts(v: Int, w: Witness, settle: Int, make: ((Int, Int, Int) -> Unit)?): Int {
        val ri = inn[v]; val ro = out[v]
        if (ri == null || ro == null) return 0
        val mi = inN[v] * 3; val mo = outN[v] * 3
        var count = 0
        var i = 0
        while (i < mi) {
            val u = ri[i]; val cu = ri[i + 1]
            var most = -1; var j = 0; var only = -1; var targets = 0
            while (j < mo) { if (ro[j] != u) { most = maxOf(most, cu + ro[j + 1]); only = ro[j]; targets++ }; j += 3 }
            if (targets > 0) {
                w.run(u, v, most, settle)
                j = 0
                while (j < mo) { val x = ro[j]; if (x != u && w.cost[x] > cu + ro[j + 1]) { count++; make?.invoke(u, x, cu + ro[j + 1]) }; j += 3 }
            }
            i += 3
        }
        return count
    }

    private fun priority(v: Int, w: Witness): Int = shortcuts(v, w, 60, null) * 4 - (inN[v] + outN[v]) * 2 + depth[v] * 3 + 1_000

    fun run(): Contraction {
        val prio = IntArray(n)
        java.util.stream.IntStream.range(0, n).parallel().forEach { prio[it] = priority(it, witnesses.get()) }
        val heap = CostHeap()
        for (v in 0 until n) heap.add(prio[v].coerceAtLeast(0), v)
        val w = witnesses.get()
        val added = Ints(64)
        var done = 0
        val t0 = System.nanoTime()
        while (heap.size > 0) {
            val p = heap.topCost; val v = heap.take()
            if (gone[v] || p != prio[v].coerceAtLeast(0)) continue
            // Its neighbours may have gone meanwhile: looked at again, and put back when others are now cheaper.
            val now = priority(v, w).coerceAtLeast(0)
            if (now > p && heap.size > 0 && now > heap.topCost) { prio[v] = now; heap.add(now, v); continue }
            added.size = 0
            shortcuts(v, w, if (n - done < 20_000) 1_500 else 250) { u, x, c -> added.add(u); added.add(x); added.add(c) }
            finish(v)
            for (i in 0 until added.size step 3) { put(out, outN, added[i], added[i + 1], added[i + 2], -1 - v); put(inn, inN, added[i + 1], added[i], added[i + 2], -1 - v) }
            if (++done % 200_000 == 0) log("  $done of $n junctions, ${(System.nanoTime() - t0) / 1_000_000_000} s")
        }
        return this
    }

    private fun finish(v: Int) {
        gone[v] = true
        val rows = ArrayList<IntArray>()
        val ro = out[v]; val ri = inn[v]
        for (i in 0 until outN[v]) rows += intArrayOf(ro!![i * 3], ro[i * 3 + 1] or CarRouter.FORWARD, ro[i * 3 + 2])
        for (i in 0 until inN[v]) {
            val t = ri!![i * 3]; val c = ri[i * 3 + 1]; val l = ri[i * 3 + 2]
            // The same road both ways at the same cost is one row.
            val same = rows.firstOrNull { it[0] == t && it[1] == (c or CarRouter.FORWARD) && (if (l >= 0) it[2] == l xor 1 else it[2] == l) }
            if (same != null) same[1] = same[1] or CarRouter.BACKWARD else rows += intArrayOf(t, c or CarRouter.BACKWARD, l)
        }
        for (i in 0 until outN[v]) { val t = ro!![i * 3]; drop(inn, inN, t, v); depth[t] = maxOf(depth[t], depth[v] + 1) }
        for (i in 0 until inN[v]) { val t = ri!![i * 3]; drop(out, outN, t, v); depth[t] = maxOf(depth[t], depth[v] + 1) }
        up[v] = IntArray(rows.size * 3) { rows[it / 3][it % 3] }
        out[v] = null; inn[v] = null; outN[v] = 0; inN[v] = 0
    }
}
