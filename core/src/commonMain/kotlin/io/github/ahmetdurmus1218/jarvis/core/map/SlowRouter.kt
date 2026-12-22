package io.github.ahmetdurmus1218.jarvis.core.map

/** The way on foot or by bicycle: a plain search (A*) over the roads themselves, these ways are short. */
class SlowRouter(private val roads: Roads) {

    internal fun way(starts: List<Seed>, goals: List<Seed>, goal: LatLon, by: Travel, stop: () -> Boolean = { false }): FoundWay? {
        val cost = IntMap(1 shl 14); val byCode = IntMap(1 shl 14)
        val heap = CostHeap()
        // Straight ahead at walking (cycling) speed is never slower than the best road.
        val perMeter = 10 / ((if (by == Travel.BIKE) 16.0 else 4.8) / 3.6)
        fun guess(n: Int) = (Geo.meters(roads.node(n), goal) * perMeter * 0.999).toInt()
        starts.forEachIndexed { i, s ->
            if (s.cost < cost.get(s.node, Int.MAX_VALUE)) { cost[s.node] = s.cost; byCode[s.node] = -1 - i; heap.add(s.cost + guess(s.node), s.node) }
        }
        val ends = goals.groupBy { it.node }
        val done = HashSet<Int>()
        var best = Int.MAX_VALUE
        var bestSeed: Seed? = null
        while (heap.size > 0 && heap.topCost < best) {
            val u = heap.take()
            if (!done.add(u)) continue
            if (done.size > MAX_NODES || (done.size and 4095 == 0 && stop())) return null
            val c = cost.get(u, 0)
            ends[u]?.forEach { if (c + it.cost < best) { best = c + it.cost; bestSeed = it } }
            roads.around(u) { e ->
                val fwd = roads.a(e) == u
                val at = roads.attr(e)
                if (Attr.open(at, fwd, by)) {
                    val v = if (fwd) roads.b(e) else roads.a(e)
                    val n = c + (RoadCost.slow(at, roads.length(e), by) * RoadCost.dislike(at, by)).toInt()
                    if (n < cost.get(v, Int.MAX_VALUE)) { cost[v] = n; byCode[v] = e * 2 + (if (fwd) 0 else 1); heap.add(n + guess(v), v) }
                }
            }
        }
        val end = bestSeed ?: return null
        val codes = ArrayList<Int>()
        codes += end.code
        var n = end.node
        while (true) {
            val k = byCode.get(n, 0)
            if (k < 0) { codes += starts[-1 - k].code; break }
            codes += k
            n = if (k and 1 == 0) roads.a(k ushr 1) else roads.b(k ushr 1)
        }
        return FoundWay(codes.asReversed().toIntArray(), best)
    }

    private companion object { const val MAX_NODES = 900_000 }
}
