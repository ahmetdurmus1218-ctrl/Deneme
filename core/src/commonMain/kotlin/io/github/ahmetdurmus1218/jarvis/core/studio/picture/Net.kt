package io.github.ahmetdurmus1218.jarvis.core.studio.picture

/**
 * One neural network part of the picture model (D69), as the platform's ONNX Runtime opens it. The
 * pipeline in common code only sees names, element kinds and plain arrays, so the same steps run on
 * the phone and the PC and can be tested without the runtime.
 */
interface Net : AutoCloseable {
    /** The inputs, in the model's order. */
    val inputs: List<Port>

    /** Runs the part; the outputs by name, in the model's order. */
    suspend fun run(feed: Map<String, Tensor>): Map<String, Tensor>
}

data class Port(val name: String, val kind: Tensor.Kind)

/** A plain n-dimensional array: [data] is a FloatArray (F32), ShortArray (F16 bits), IntArray (I32) or LongArray (I64). */
class Tensor(val shape: LongArray, val kind: Kind, val data: Any) {
    enum class Kind { F32, F16, I32, I64 }

    val size: Int get() = shape.fold(1L) { a, b -> a * b }.toInt()

    init {
        val n = when (kind) {
            Kind.F32 -> (data as FloatArray).size
            Kind.F16 -> (data as ShortArray).size
            Kind.I32 -> (data as IntArray).size
            Kind.I64 -> (data as LongArray).size
        }
        require(n == size) { "tensor holds $n values for shape ${shape.toList()}" }
    }

    /** The values as floats, whatever the kind. */
    fun floats(): FloatArray = when (kind) {
        Kind.F32 -> data as FloatArray
        Kind.F16 -> (data as ShortArray).let { h -> FloatArray(h.size) { Half.toFloat(h[it]) } }
        Kind.I32 -> (data as IntArray).let { v -> FloatArray(v.size) { v[it].toFloat() } }
        Kind.I64 -> (data as LongArray).let { v -> FloatArray(v.size) { v[it].toFloat() } }
    }

    companion object {
        /** [values] stored as [kind], the element type a model's input asks for. */
        fun of(kind: Kind, shape: LongArray, values: FloatArray): Tensor = when (kind) {
            Kind.F32 -> Tensor(shape, kind, values)
            Kind.F16 -> Tensor(shape, kind, ShortArray(values.size) { Half.fromFloat(values[it]) })
            Kind.I32 -> Tensor(shape, kind, IntArray(values.size) { values[it].toInt() })
            Kind.I64 -> Tensor(shape, kind, LongArray(values.size) { values[it].toLong() })
        }

        fun ints(kind: Kind, shape: LongArray, values: IntArray): Tensor = when (kind) {
            Kind.I32 -> Tensor(shape, kind, values)
            Kind.I64 -> Tensor(shape, kind, LongArray(values.size) { values[it].toLong() })
            else -> of(kind, shape, FloatArray(values.size) { values[it].toFloat() })
        }
    }
}

/** IEEE 754 half precision ↔ float, round to nearest even. */
object Half {
    fun toFloat(h: Short): Float {
        val bits = h.toInt() and 0xFFFF
        val sign = (bits ushr 15) shl 31
        val exp = (bits ushr 10) and 0x1F
        val mant = bits and 0x3FF
        val out = when {
            exp == 0 && mant == 0 -> sign
            exp == 0 -> { // subnormal
                var e = -14
                var m = mant
                while (m and 0x400 == 0) { m = m shl 1; e-- }
                sign or ((e + 127) shl 23) or ((m and 0x3FF) shl 13)
            }
            exp == 0x1F -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp - 15 + 127) shl 23) or (mant shl 13)
        }
        return Float.fromBits(out)
    }

    fun fromFloat(f: Float): Short {
        val bits = f.toRawBits()
        val sign = (bits ushr 16) and 0x8000
        val exp = (bits ushr 23) and 0xFF
        var mant = bits and 0x7FFFFF
        if (exp == 0xFF) return (sign or 0x7C00 or (if (mant != 0) 0x200 else 0)).toShort()
        val e = exp - 127 + 15
        if (e >= 0x1F) return (sign or 0x7C00).toShort()
        if (e <= 0) {
            if (e < -10) return sign.toShort()
            mant = mant or 0x800000
            val shift = 14 - e
            var h = mant ushr shift
            val rest = mant and ((1 shl shift) - 1)
            val half = 1 shl (shift - 1)
            if (rest > half || (rest == half && h and 1 == 1)) h++
            return (sign or h).toShort()
        }
        var h = (e shl 10) or (mant ushr 13)
        val rest = mant and 0x1FFF
        if (rest > 0x1000 || (rest == 0x1000 && h and 1 == 1)) h++
        return (sign or h).toShort()
    }
}
