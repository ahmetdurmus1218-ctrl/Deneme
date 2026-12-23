package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section

/** One way found: the road pieces in order (edge*2 + 1 when driven from b to a) and the time in tenths of a second. */
class FoundWay(val codes: IntArray, val cost: Int)

/** Where a way may start or end: a junction, the cost of the piece up to it, and that piece's code. */
internal class Seed(val node: Int, val cost: Int, val code: Int)

/**
 * The fastest way by car across the whole country in a few milliseconds: the map file carries shortcuts over
 * the unimportant junctions (a contraction hierarchy), so only a few hundred of them are looked at.
 */
class CarRouter(private val map: RickMap, private val atSection: Section, private val arcSection: Section) {
    private val arcFrom = map.start(arcSection)
    private val count = map.ints(atSection) - 1

    private class Side {
        val cost = IntMap(4096)
        /** The arc (its number) the junction was reached by; -1 - seed for a start. */
        val by = IntMap(4096)
        val from = IntMap(4096)
        val heap = CostHeap()
        val done = HashSet<Int>()
    }

    private fun target(k: Int) = map.bytes.i32(arcFrom + k * 12L)
    private fun weight(k: Int) = map.bytes.i32(arcFrom + k * 12L + 4)
    private fun link(k: Int) = map.bytes.i32(arcFrom + k * 12L + 8)

    private fun search(starts: List<Seed>, goals: List<Seed>, stretch: Double): Triple<Side, Side, List<Pair<Int, Int>>> {
        val f = Side(); val b = Side()
        fun seed(s: Side, seeds: List<Seed>) = seeds.forEachIndexed { i, x ->
            if (x.cost < s.cost.get(x.node, Int.MAX_VALUE)) { s.cost[x.node] = x.cost; s.by[x.node] = -1 - i; s.heap.add(x.cost, x.node) }
        }
        seed(f, starts); seed(b, goals)
        var best = Int.MAX_VALUE
        val meets = ArrayList<Pair<Int, Int>>()
        while (true) {
            val limit = if (best == Int.MAX_VALUE) Int.MAX_VALUE.toDouble() else best * stretch
            val forward = f.heap.topCost <= b.heap.topCost
            val s = if (forward) f else b
            val o = if (forward) b else f
            if (s.heap.size == 0 || s.heap.topCost > limit) break
            val c = s.heap.topCost
            val u = s.heap.take()
            if (c > s.cost.get(u, Int.MAX_VALUE) || !s.done.add(u)) continue
            val i0 = map.int(atSection, u); val i1 = map.int(atSection, u + 1)
            if (i1 - i0 !in 0..Roads.MOST_AT_ONE) throw RickMap.Broken("Harita dosyası bozuk")
            // A higher junction reaches this one faster: nothing good continues from here.
            var stalled = false
            for (k in i0 until i1) {
                val w = weight(k)
                if (w and (if (forward) BACKWARD else FORWARD) == 0) continue
                val up = s.cost.get(target(k), Int.MAX_VALUE)
                if (up != Int.MAX_VALUE && up.toLong() + (w and COST) < c) { stalled = true; break }
            }
            if (stalled) continue
            val other = o.cost.get(u, Int.MAX_VALUE)
            if (other != Int.MAX_VALUE) {
                val total = c.toLong() + other
                if (total < Int.MAX_VALUE) { meets += u to total.toInt(); if (total < best) best = total.toInt() }
            }
            for (k in i0 until i1) {
                val w = weight(k)
                if (w and (if (forward) FORWARD else BACKWARD) == 0) continue
                val v = target(k)
                val n = c.toLong() + (w and COST)
                if (n < s.cost.get(v, Int.MAX_VALUE)) {
                    s.cost[v] = n.toInt(); s.by[v] = k; s.from[v] = u; s.heap.add(n.toInt(), v)
                }
            }
        }
        // A junction may have been met before its cost on the other side was final.
        val out = meets.map { it.first }.distinct().map { it to f.cost.get(it, 0) + b.cost.get(it, 0) }.sortedBy { it.second }
        return Triple(f, b, out)
    }

    /** The best way and up to [others] clearly different ones that take at most a third longer. */
    internal fun ways(starts: List<Seed>, goals: List<Seed>, others: Int = 0): List<FoundWay> {
        val (f, b, meets) = search(starts, goals, if (others > 0) STRETCH else 1.0)
        val out = ArrayList<FoundWay>()
        val taken = ArrayList<Map<Int, Int>>()
        var tried = 0
        for ((node, cost) in meets) {
            if (out.isNotEmpty() && (out.size > others || tried++ > 60 || cost > out[0].cost * STRETCH)) break
            val codes = unpack(f, b, node, starts, goals)
            if (out.isNotEmpty()) {
                if (codes.toSet().size != codes.size || codes.any { it xor 1 in codes.toSet() }) continue // out and back again
                val roads = Roads0(map)
                val mine = codes.sumOf { roads.length(it ushr 1) }
                val same = taken.maxOf { t -> codes.sumOf { if (it in t) roads.length(it ushr 1) else 0 } }
                if (same > mine * 0.65) continue
            }
            out += FoundWay(codes, cost)
            taken += codes.associateWith { 1 }
        }
        return out
    }

    private class Roads0(val map: RickMap) {
        val from = map.start(Section.EDGES)
        fun length(e: Int) = map.bytes.i32(from + e * Roads.EDGE_BYTES + 12)
    }

    private fun unpack(f: Side, b: Side, meet: Int, starts: List<Seed>, goals: List<Seed>): IntArray {
        val head = ArrayList<Int>() // arcs from the start, in reverse order
        val out = Codes()
        var n = meet
        while (true) { val k = f.by.get(n, 0); if (k < 0) { out.add(starts[-1 - k].code); break }; head += k; if (head.size > LONGEST) throw RickMap.Broken("Harita dosyasında dönen yol"); n = f.from.get(n, 0) }
        var u = n
        for (k in head.asReversed()) { open(u, k, true, out); u = target(k) }
        n = meet
        while (true) {
            val k = b.by.get(n, 0)
            if (k < 0) { out.add(goals[-1 - k].code); break }
            val lower = b.from.get(n, 0)
            open(lower, k, false, out)
            n = lower
        }
        return out.array()
    }

    private class Codes { private var a = IntArray(256); private var n = 0
        fun add(x: Int) { if (n > LONGEST) throw RickMap.Broken("Harita dosyasında dönen yol"); if (n == a.size) a = a.copyOf(n * 2); a[n++] = x }
        fun array() = a.copyOf(n)
    }

    /** Writes the road pieces of arc [k0] of junction [low0]; [up0]: driven from [low0] to its target. */
    private fun open(low0: Int, k0: Int, up0: Boolean, out: Codes) {
        // A stack instead of recursion: shortcuts lie deep in each other.
        val lows = ArrayDeque<Int>(); val arcs = ArrayDeque<Int>(); val ups = ArrayDeque<Boolean>()
        lows.addLast(low0); arcs.addLast(k0); ups.addLast(up0)
        while (arcs.isNotEmpty()) {
            val low = lows.removeLast(); val k = arcs.removeLast(); val up = ups.removeLast()
            val l = link(k)
            if (l >= 0) {
                // Stored for the direction low → target; both ways share it when the road is open both ways.
                val w = weight(k)
                out.add(if (up || w and FORWARD == 0) l else l xor 1)
                continue
            }
            if (arcs.size > LONGEST) throw RickMap.Broken("Harita dosyasında dönen kısayol")
            val mid = -1 - l
            val from = if (up) low else target(k)
            val to = if (up) target(k) else low
            // from → mid is the arc of mid that leads up to `from`, driven down; mid → to is driven up.
            lows.addLast(mid); arcs.addLast(arcOf(mid, to, FORWARD)); ups.addLast(true)
            lows.addLast(mid); arcs.addLast(arcOf(mid, from, BACKWARD)); ups.addLast(false)
        }
    }

    private fun arcOf(low: Int, to: Int, flag: Int): Int {
        var best = -1; var w = Int.MAX_VALUE
        for (k in map.int(atSection, low) until map.int(atSection, low + 1)) {
            if (target(k) != to) continue
            val x = weight(k)
            if (x and flag != 0 && (x and COST) < w) { best = k; w = x and COST }
        }
        if (best < 0) throw RickMap.Broken("Harita dosyasında kopuk kısayol")
        return best
    }

    val nodeCount: Int get() = count

    companion object {
        const val FORWARD = 1 shl 30
        const val BACKWARD = 1 shl 29
        const val COST = BACKWARD - 1
        const val STRETCH = 1.3
        /** More pieces than the longest way over the whole country has. */
        private const val LONGEST = 2_000_000
    }
}
