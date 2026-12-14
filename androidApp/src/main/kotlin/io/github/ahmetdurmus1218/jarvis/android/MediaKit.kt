package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The phone's media work for file jobs (D100), with Android's own codecs: decoding any sound to PCM,
 * AAC and H.264 encoding, re-encoding a video frame by frame (to draw subtitles on it) and putting
 * tracks together into an MP4. Each step writes a file of its own in the cache; nothing leaves the phone.
 */
internal object MediaKit {
    private const val T = 10_000L

    /** Where samples or a track come from: the user's file or one of Rick's own. */
    class Source(val uri: Uri? = null, val file: File? = null) {
        fun open(context: Context): MediaExtractor = MediaExtractor().apply {
            if (file != null) setDataSource(file.path) else setDataSource(context, uri!!, null)
        }
    }

    class TrackInfo(val index: Int, val format: MediaFormat) {
        val mime: String get() = format.getString(MediaFormat.KEY_MIME).orEmpty()
    }

    fun tracks(context: Context, src: Source): List<TrackInfo> {
        val ex = src.open(context)
        try {
            return (0 until ex.trackCount).map { TrackInfo(it, ex.getTrackFormat(it)) }
        } finally {
            ex.release()
        }
    }

    fun audioTrack(t: List<TrackInfo>) = t.firstOrNull { it.mime.startsWith("audio/") }
    fun videoTrack(t: List<TrackInfo>) = t.firstOrNull { it.mime.startsWith("video/") }

    /** Video kinds the phone's MP4 writer takes as they are. */
    val MP4_VIDEO = setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_MPEG4, MediaFormat.MIMETYPE_VIDEO_H263)

    // ---- Sound ----

    /**
     * Decodes the first audio track as 16-bit interleaved PCM; [onPcm] gets (samples, frames, rate,
     * channels) and returns false to stop. Returns (rate, channels), or null when there is no sound.
     */
    fun decodeAudio(context: Context, src: Source, onPcm: (ShortArray, Int, Int, Int) -> Boolean): Pair<Int, Int>? {
        val ex = src.open(context)
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            codec.configure(format, null, null, 0)
            codec.start()
            try {
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(T)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, T)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floats = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val shorts = if (floats) {
                            val fb = buf.asFloatBuffer()
                            ShortArray(fb.remaining()) { (fb.get(it).coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                        } else {
                            val sb = buf.asShortBuffer()
                            ShortArray(sb.remaining()).also { sb.get(it) }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (shorts.isNotEmpty() && !onPcm(shorts, shorts.size / channels, rate, channels)) break
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            return rate to channels
        } finally {
            ex.release()
        }
    }

    /**
     * An AAC (M4A) file from PCM: [produce] is called with a writer and pushes 16-bit interleaved
     * samples (frames given) until it returns.
     */
    fun encodeAac(out: File, rate: Int, channels: Int, bitrate: Int = 192_000, produce: ((ShortArray, Int) -> Unit) -> Unit) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var written = 0L
        val info = MediaCodec.BufferInfo()
        fun drain(end: Boolean) {
            while (true) {
                val o = codec.dequeueOutputBuffer(info, if (end) T else 0)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    o >= 0 -> {
                        val b = codec.getOutputBuffer(o)!!
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            muxer.writeSampleData(track, b, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    else -> if (!end) return
                }
            }
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            produce { pcm, frames ->
                var at = 0
                while (at < frames) {
                    val i = codec.dequeueInputBuffer(T)
                    if (i < 0) { drain(false); continue }
                    val buf = codec.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                    val n = minOf(frames - at, buf.capacity() / (2 * channels))
                    buf.clear()
                    buf.asShortBuffer().put(pcm, at * channels, n * channels)
                    codec.queueInputBuffer(i, 0, n * 2 * channels, written * 1_000_000L / rate, 0)
                    written += n
                    at += n
                    drain(false)
                }
            }
            while (true) {
                val i = codec.dequeueInputBuffer(T)
                if (i >= 0) { codec.queueInputBuffer(i, 0, 0, written * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
                drain(false)
            }
            drain(true)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (track >= 0) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    // ---- Pictures ----

    /** An H.264 MP4 (video only) of [count] frames at [fps], each drawn by [frame] into a [w]×[h] ARGB array. */
    fun encodeVideo(out: File, w: Int, h: Int, fps: Int, count: Int, progress: (Int) -> Unit = {}, frame: (Int, IntArray) -> Unit) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * fps * 0.25).toInt().coerceIn(800_000, 12_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        val argb = IntArray(w * h)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var next = 0
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(T)
                    if (i >= 0) {
                        val pts = next * 1_000_000L / fps
                        if (next == count) { codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else {
                            frame(next, argb)
                            AndroidMp4.fillYuv(codec.getInputImage(i) ?: error("encoder gave no image"), argb, w, h)
                            codec.queueInputBuffer(i, 0, w * h * 3 / 2, pts, 0)
                            next++
                            if (next % fps == 0) progress(next * 100 / count)
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, T)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                else if (o >= 0) {
                    val b = codec.getOutputBuffer(o)
                    if (b != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) {
                        b.position(info.offset); b.limit(info.offset + info.size)
                        muxer.writeSampleData(track, b, info)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (track >= 0) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    /**
     * The video of [src] decoded and encoded again, each frame upright and drawn on by [draw] (subtitles)
     * before encoding; at most [maxSide] pixels on its long side. Video only; the sound is put back by [mux].
     */
    fun reencode(context: Context, src: Source, out: File, maxSide: Int = 1920, progress: (Int) -> Unit = {}, draw: (Canvas, Long) -> Unit) {
        val ex = src.open(context)
        val dec: MediaCodec
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?: run { ex.release(); error("no video") }
        ex.selectTrack(track)
        val inFormat = ex.getTrackFormat(track)
        val rotation = if (inFormat.containsKey(MediaFormat.KEY_ROTATION)) inFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
        val durationUs = if (inFormat.containsKey(MediaFormat.KEY_DURATION)) inFormat.getLong(MediaFormat.KEY_DURATION) else 0L
        val fps = if (inFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) inFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(10, 60) else 30
        inFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        dec = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(inFormat, null, null, 0)
        dec.start()
        var enc: MediaCodec? = null
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var outTrack = -1
        var srcBmp: Bitmap? = null
        var dstBmp: Bitmap? = null
        var w = 0; var h = 0
        var argb = IntArray(0)
        val info = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        fun drainEncoder(end: Boolean) {
            val e = enc ?: return
            while (true) {
                val o = e.dequeueOutputBuffer(encInfo, if (end) T else 0)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { outTrack = muxer.addTrack(e.outputFormat); muxer.start() }
                    o >= 0 -> {
                        val b = e.getOutputBuffer(o)
                        if (b != null && encInfo.size > 0 && encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && outTrack >= 0) {
                            b.position(encInfo.offset); b.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(outTrack, b, encInfo)
                        }
                        e.releaseOutputBuffer(o, false)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    else -> if (!end) return
                }
            }
        }
        try {
            var inputDone = false
            var lastPts = 0L
            while (true) {
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(T)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, T)
                if (o >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val image = if (info.size > 0) dec.getOutputImage(o) else null
                    if (image != null) {
                        val iw = image.width; val ih = image.height
                        if (srcBmp == null) {
                            val upW = if (rotation % 180 == 0) iw else ih
                            val upH = if (rotation % 180 == 0) ih else iw
                            val k = minOf(1.0, maxSide.toDouble() / maxOf(upW, upH))
                            w = ((upW * k).toInt() / 2) * 2; h = ((upH * k).toInt() / 2) * 2
                            srcBmp = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888)
                            dstBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            argb = IntArray(maxOf(iw * ih, w * h))
                            val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                                setInteger(MediaFormat.KEY_BIT_RATE, (w * h * fps * 0.2).toInt().coerceIn(1_000_000, 16_000_000))
                                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                            }
                            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also {
                                it.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start()
                            }
                        }
                        yuvToArgb(image, argb, iw, ih)
                        image.close()
                        srcBmp!!.setPixels(argb, 0, iw, 0, 0, iw, ih)
                        val c = Canvas(dstBmp!!)
                        val m = Matrix()
                        m.postRotate(rotation.toFloat(), iw / 2f, ih / 2f)
                        val rw = if (rotation % 180 == 0) iw else ih
                        val rh = if (rotation % 180 == 0) ih else iw
                        m.postTranslate((rw - iw) / 2f, (rh - ih) / 2f)
                        m.postScale(w.toFloat() / rw, h.toFloat() / rh)
                        c.drawBitmap(srcBmp!!, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                        draw(c, info.presentationTimeUs)
                        dstBmp!!.getPixels(argb, 0, w, 0, 0, w, h)
                        val e = enc!!
                        var queued = false
                        while (!queued) {
                            val ei = e.dequeueInputBuffer(T)
                            if (ei >= 0) {
                                AndroidMp4.fillYuv(e.getInputImage(ei) ?: error("encoder gave no image"), argb, w, h)
                                e.queueInputBuffer(ei, 0, w * h * 3 / 2, info.presentationTimeUs, 0)
                                queued = true
                            }
                            drainEncoder(false)
                        }
                        lastPts = info.presentationTimeUs
                        if (durationUs > 0) progress((lastPts * 100 / durationUs).toInt().coerceIn(0, 99))
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (eos) break
                }
            }
            enc?.let { e ->
                while (true) {
                    val ei = e.dequeueInputBuffer(T)
                    if (ei >= 0) { e.queueInputBuffer(ei, 0, 0, lastPts + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }
                    drainEncoder(false)
                }
                drainEncoder(true)
            } ?: error("no frames")
        } finally {
            runCatching { dec.stop() }; runCatching { dec.release() }
            enc?.let { runCatching { it.stop() }; runCatching { it.release() } }
            if (outTrack >= 0) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            ex.release()
            srcBmp?.recycle(); dstBmp?.recycle()
        }
    }

    /** A decoded YUV 4:2:0 frame (any strides) as ARGB (BT.601 limited range). */
    fun yuvToArgb(image: Image, out: IntArray, w: Int, h: Int) {
        val y = image.planes[0]; val u = image.planes[1]; val v = image.planes[2]
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        for (row in 0 until h) {
            val yr = row * y.rowStride
            val cr = (row / 2) * u.rowStride
            val vr = (row / 2) * v.rowStride
            for (col in 0 until w) {
                val yy = ((yb.get(yr + col * y.pixelStride).toInt() and 0xff) - 16).coerceAtLeast(0) * 1192
                val cu = (ub.get(cr + (col / 2) * u.pixelStride).toInt() and 0xff) - 128
                val cv = (vb.get(vr + (col / 2) * v.pixelStride).toInt() and 0xff) - 128
                val r = ((yy + 1634 * cv) shr 10).coerceIn(0, 255)
                val g = ((yy - 833 * cv - 400 * cu) shr 10).coerceIn(0, 255)
                val b = ((yy + 2066 * cu) shr 10).coerceIn(0, 255)
                out[row * w + col] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    // ---- Putting tracks together ----

    /** An MP4 of the given tracks, copied sample by sample; [rotation] is kept as the player's hint. */
    fun mux(context: Context, out: File, tracks: List<Pair<Source, Int>>, rotation: Int = 0) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val extractors = tracks.map { (s, i) -> s.open(context).also { it.selectTrack(i) } }
        try {
            if (rotation != 0) muxer.setOrientationHint(rotation)
            val ids = tracks.mapIndexed { k, (_, i) -> muxer.addTrack(extractors[k].getTrackFormat(i)) }
            muxer.start()
            val buf = ByteBuffer.allocateDirect(4 shl 20)
            val info = MediaCodec.BufferInfo()
            val done = BooleanArray(extractors.size)
            // Interleaved by time, the earliest sample first, as players expect.
            while (true) {
                var k = -1
                for (j in extractors.indices) if (!done[j] && (k < 0 || extractors[j].sampleTime < extractors[k].sampleTime)) k = j
                if (k < 0) break
                val ex = extractors[k]
                val n = ex.readSampleData(buf, 0)
                if (n < 0) { done[k] = true; continue }
                info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(ids[k], buf, info)
                if (!ex.advance()) done[k] = true
            }
            muxer.stop()
        } finally {
            runCatching { muxer.release() }
            extractors.forEach { it.release() }
        }
    }

    fun rotationOf(t: TrackInfo?): Int = t?.format?.takeIf { it.containsKey(MediaFormat.KEY_ROTATION) }?.getInteger(MediaFormat.KEY_ROTATION) ?: 0
}
