package io.github.ahmetdurmus1218.jarvis.core.models

/**
 * An ONNX graph names the file that holds its weights. Rick saves that file under its own name (an extension the
 * download rules allow, and a name no other model shares), so the name inside the graph is changed the same way in
 * memory before loading: same length, so nothing else in the graph moves. The file on disk keeps its locked hash.
 */
object OnnxWeights {
    fun renamed(graph: ByteArray, from: String, to: String): ByteArray {
        val a = from.encodeToByteArray()
        val b = to.encodeToByteArray()
        require(a.size == b.size && a.isNotEmpty()) { "weights names must have the same length" }
        val out = graph.copyOf()
        var found = 0
        var i = 0
        while (i <= out.size - a.size) {
            var match = true
            for (k in a.indices) if (out[i + k] != a[k]) { match = false; break }
            if (match) {
                b.copyInto(out, i)
                found++
                i += a.size
            } else {
                i++
            }
        }
        require(found > 0) { "the graph does not name $from" }
        return out
    }
}
