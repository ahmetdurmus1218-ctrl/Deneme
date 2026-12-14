package io.github.ahmetdurmus1218.jarvis.android

import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * A Studio clip as an H.264 MP4 (D76), with the phone's own encoder: the gallery and every player open
 * it, unlike the Motion-JPEG AVI the PC writes. Nothing leaves the phone; the file is made in the app's
 * cache and read back.
 */
object AndroidMp4 {
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val TIMEOUT_US = 10_000L

    fun encode(jpegFrames: List<ByteArray>, width: Int, height: Int, fps: Int, cacheDir: File): ByteArray? {
        if (jpegFrames.isEmpty() || width % 2 != 0 || height % 2 != 0 || fps <= 0) return null
        val out = File.createTempFile("clip", ".mp4", cacheDir)
        try {
            write(jpegFrames, width, height, fps, out)
            return out.readBytes().takeIf { it.isNotEmpty() }
        } finally {
            out.delete()
        }
    }

    private fun write(jpegFrames: List<ByteArray>, width: Int, height: Int, fps: Int, out: File) {
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            // ~0.4 bits per pixel: clean for an AI clip with soft motion.
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * fps * 0.4).toInt().coerceAtLeast(500_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MIME)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var next = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val pts = next * 1_000_000L / fps
                        if (next == jpegFrames.size) {
                            codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val image = codec.getInputImage(index) ?: error("encoder gave no image")
                            fillYuv(image, argbOf(jpegFrames[next], width, height), width, height)
                            codec.queueInputBuffer(index, 0, width * height * 3 / 2, pts, 0)
                            next++
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxing) { "format changed twice" }
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxing = true
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buffer != null && info.size > 0 && !config && muxing) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxing) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun argbOf(jpeg: ByteArray, width: Int, height: Int): IntArray {
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: error("unreadable frame")
        try {
            require(bmp.width == width && bmp.height == height) { "frame size ${bmp.width}x${bmp.height}" }
            return IntArray(width * height).also { bmp.getPixels(it, 0, width, 0, 0, width, height) }
        } finally {
            bmp.recycle()
        }
    }

    /** ARGB into the encoder's YUV 4:2:0 planes (BT.601 limited range), whatever their strides. */
    internal fun fillYuv(image: android.media.Image, argb: IntArray, width: Int, height: Int) {
        val planes = image.planes
        val y = planes[0]
        val u = planes[1]
        val v = planes[2]
        for (row in 0 until height) {
            for (col in 0 until width) {
                val p = argb[row * width + col]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                y.buffer.put(row * y.rowStride + col * y.pixelStride, luma(r, g, b).toByte())
            }
        }
        for (row in 0 until height / 2) {
            for (col in 0 until width / 2) {
                // The average of the 2x2 block the chroma sample covers.
                var r = 0; var g = 0; var b = 0
                for (dy in 0..1) for (dx in 0..1) {
                    val p = argb[(row * 2 + dy) * width + col * 2 + dx]
                    r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                }
                r /= 4; g /= 4; b /= 4
                u.buffer.put(row * u.rowStride + col * u.pixelStride, cb(r, g, b).toByte())
                v.buffer.put(row * v.rowStride + col * v.pixelStride, cr(r, g, b).toByte())
            }
        }
    }

    internal fun luma(r: Int, g: Int, b: Int): Int = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
    internal fun cb(r: Int, g: Int, b: Int): Int = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
    internal fun cr(r: Int, g: Int, b: Int): Int = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
}
