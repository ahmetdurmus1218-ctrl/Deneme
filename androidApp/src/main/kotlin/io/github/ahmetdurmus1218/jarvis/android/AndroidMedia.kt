package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.media.AudioChunks
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.MediaPlan
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.ui.MediaReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder

/**
 * Video and sound files on the phone (D81), read with Android's own decoders: frames with
 * MediaMetadataRetriever, the sound with MediaExtractor + MediaCodec, turned into mono 16 kHz.
 * The file is read from where the user picked it and nothing is copied or kept.
 */
class AndroidMedia(private val context: Context, private val pickUri: suspend () -> Uri?) : MediaReader {
    override suspend fun pick(): MediaClip? {
        val uri = pickUri() ?: return null
        return withContext(Dispatchers.IO) { runCatching { read(uri) }.onFailure { Log.w(TAG, "media read failed", it) }.getOrNull() }
    }

    override fun jpeg(p: ImageTo3D.Pixels): ByteArray {
        val bmp = Bitmap.createBitmap(p.argb, p.width, p.height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
    }

    /** Reads a file the user gave (D100) with [maxSeconds] of sound. */
    fun readUri(uri: Uri, maxSeconds: Int): MediaClip = read(uri, maxSeconds)

    private fun read(uri: Uri, maxSeconds: Int = AudioChunks.maxSeconds(phone = true)): MediaClip {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "dosya"
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Pair<Long, ImageTo3D.Pixels>>()
        var duration = 0L
        try {
            retriever.setDataSource(context, uri)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") {
                for (t in MediaPlan.frameTimes(duration)) {
                    val bmp = retriever.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FRAME, FRAME) ?: continue
                    val soft = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
                    val argb = IntArray(soft.width * soft.height)
                    soft.getPixels(argb, 0, soft.width, 0, 0, soft.width, soft.height)
                    frames += t to ImageTo3D.Pixels(soft.width, soft.height, argb)
                }
            }
        } finally {
            retriever.release()
        }
        val (audio, cut) = runCatching { decodeAudio(uri, maxSeconds) }.onFailure { Log.w(TAG, "no sound", it) }.getOrNull() ?: (null to false)
        if (duration <= 0 && audio != null) duration = audio.size * 1000L / AudioChunks.RATE
        require(frames.isNotEmpty() || audio != null) { "nothing readable" }
        return MediaClip(name, duration, frames, audio, cut)
    }

    /** The first audio track as mono 16 kHz, at most [maxSeconds]; (samples, whether it was cut). */
    private fun decodeAudio(uri: Uri, maxSeconds: Int): Pair<FloatArray, Boolean>? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            val mono = FloatArrayBuilder()
            var cut = false
            codec.configure(format, null, null, 0)
            codec.start()
            try {
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = extractor.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floats = codec.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                codec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            if (floats) {
                                val fb = buf.asFloatBuffer()
                                for (f in 0 until fb.remaining() / channels) {
                                    var sum = 0f
                                    for (c in 0 until channels) sum += fb.get(f * channels + c)
                                    mono.add(sum / channels)
                                }
                            } else {
                                val shorts = buf.asShortBuffer()
                                for (f in 0 until shorts.remaining() / channels) {
                                    var sum = 0f
                                    for (c in 0 until channels) sum += shorts.get(f * channels + c) / 32768f
                                    mono.add(sum / channels)
                                }
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            if (mono.size >= maxSeconds.toLong() * rate) { cut = true; outputDone = true }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            return AudioChunks.resample(mono.toArray(), rate) to cut
        } finally {
            extractor.release()
        }
    }

    /** A growable float list without boxing. */
    private class FloatArrayBuilder {
        private var data = FloatArray(1 shl 16)
        var size = 0
            private set
        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
        fun toArray(): FloatArray = data.copyOf(size)
    }

    companion object {
        private const val TAG = "RickMedia"
        /** Frames are read at most this big: the contact sheet's cells are 336 pixels. */
        private const val FRAME = 448
    }
}
