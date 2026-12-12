package io.github.ahmetdurmus1218.jarvis.core.studio.picture

import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Text → picture with a distilled Stable Diffusion (SD-Turbo, D69), in common code: the CLIP text
 * encoder reads the prompt, the UNet removes noise in 1–4 Euler steps ("trailing" timesteps, no
 * guidance — the model was trained for that), the VAE decoder turns the latent into pixels. Each part
 * is opened only while it runs, so the phone never holds all three in memory at once.
 */
class PicturePipeline(
    private val tokenizer: ClipTokenizer,
    /** Opens one part of the model; the pipeline closes it. */
    private val open: suspend (Part) -> Net,
) {
    enum class Part { TEXT, UNET, VAE }

    /** What the pipeline is doing, for the progress line. */
    /** LOADING: the model files are being read (D82; the GGUF engines report it). */
    enum class Stage { LOADING, READING, DRAWING, FINISHING }

    suspend fun make(
        prompt: String,
        seed: Long,
        steps: Int = 1,
        width: Int = 512,
        height: Int = 512,
        onStage: (Stage) -> Unit = {},
    ): ImageTo3D.Pixels {
        require(width % 64 == 0 && height % 64 == 0) { "size must be a multiple of 64" }
        val n = steps.coerceIn(1, 4)
        onStage(Stage.READING)
        val context = open(Part.TEXT).use { net ->
            val port = net.inputs.first()
            val ids = tokenizer.encode(prompt)
            val out = net.run(mapOf(port.name to Tensor.ints(port.kind, longArrayOf(1, ids.size.toLong()), ids)))
            out["last_hidden_state"] ?: out.values.first()
        }
        val ctxF = context.floats()

        onStage(Stage.DRAWING)
        val h = height / 8
        val w = width / 8
        val shape = longArrayOf(1, 4, h.toLong(), w.toLong())
        val sched = schedule(n)
        val rnd = Random(seed)
        var x = gaussian(rnd, 4 * h * w).also { for (i in it.indices) it[i] *= sched.sigmas[0] }
        open(Part.UNET).use { net ->
            for (i in 0 until n) {
                val sigma = sched.sigmas[i]
                val scale = 1f / sqrt(sigma * sigma + 1f)
                val input = FloatArray(x.size) { x[it] * scale }
                val feed = LinkedHashMap<String, Tensor>()
                for (p in net.inputs) {
                    val name = p.name.lowercase()
                    feed[p.name] = when {
                        "time" in name -> Tensor.of(p.kind, longArrayOf(1), floatArrayOf(sched.timesteps[i].toFloat()))
                        "hidden" in name || "encoder" in name -> Tensor.of(p.kind, context.shape, ctxF)
                        else -> Tensor.of(p.kind, shape, input)
                    }
                }
                val eps = net.run(feed).values.first().floats()
                val next = sched.sigmas[i + 1]
                // Euler on the probability-flow ODE: x0 = x − σ·ε, then step to the next σ.
                x = FloatArray(x.size) { k ->
                    val denoised = x[k] - sigma * eps[k]
                    if (next == 0f) denoised else x[k] + (x[k] - denoised) / sigma * (next - sigma)
                }
            }
        }

        onStage(Stage.FINISHING)
        val image = open(Part.VAE).use { net ->
            val port = net.inputs.first()
            val latent = FloatArray(x.size) { x[it] / VAE_SCALE }
            net.run(mapOf(port.name to Tensor.of(port.kind, shape, latent))).values.first()
        }
        return toPixels(image.floats(), width, height)
    }

    internal class Schedule(val timesteps: IntArray, val sigmas: FloatArray)

    companion object {
        /** SD 2.x latent scale. */
        const val VAE_SCALE = 0.18215f
        private const val TRAIN_STEPS = 1000

        /** Euler "trailing" timesteps and their σ, as the model's scheduler_config.json asks (scaled_linear β). */
        internal fun schedule(steps: Int): Schedule {
            val b0 = sqrt(0.00085)
            val b1 = sqrt(0.012)
            val alphasCum = DoubleArray(TRAIN_STEPS)
            var prod = 1.0
            for (i in 0 until TRAIN_STEPS) {
                val b = b0 + (b1 - b0) * i / (TRAIN_STEPS - 1)
                prod *= 1.0 - b * b
                alphasCum[i] = prod
            }
            val ts = IntArray(steps) { i -> (TRAIN_STEPS - i * TRAIN_STEPS.toDouble() / steps).roundToInt() - 1 }
            val sig = FloatArray(steps + 1) { i -> if (i == steps) 0f else sqrt((1 - alphasCum[ts[i]]) / alphasCum[ts[i]]).toFloat() }
            return Schedule(ts, sig)
        }

        internal fun gaussian(rnd: Random, n: Int): FloatArray {
            val out = FloatArray(n)
            var i = 0
            while (i < n) {
                val u1 = rnd.nextDouble().coerceAtLeast(1e-12)
                val u2 = rnd.nextDouble()
                val r = sqrt(-2.0 * ln(u1))
                out[i++] = (r * cos(2 * PI * u2)).toFloat()
                if (i < n) out[i++] = (r * kotlin.math.sin(2 * PI * u2)).toFloat()
            }
            return out
        }

        /** VAE output [1,3,H,W] in −1…1 → ARGB pixels. */
        internal fun toPixels(v: FloatArray, width: Int, height: Int): ImageTo3D.Pixels {
            val plane = width * height
            require(v.size >= 3 * plane) { "decoder gave ${v.size} values" }
            fun c(x: Float): Int = ((x / 2f + 0.5f).coerceIn(0f, 1f) * 255f).roundToInt()
            val argb = IntArray(plane) { p -> (0xFF shl 24) or (c(v[p]) shl 16) or (c(v[plane + p]) shl 8) or c(v[2 * plane + p]) }
            return ImageTo3D.Pixels(width, height, argb)
        }
    }
}
