package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import io.github.ahmetdurmus1218.jarvis.ui.LinkSpeaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Plays the link's tones (D58) through the phone's loudspeaker: plain media audio, nothing recorded. */
class AndroidLinkSpeaker : LinkSpeaker {
    override val rate: Int = 48_000

    override suspend fun play(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        val track = withContext(Dispatchers.IO) {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        }
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            // Static mode: wait for the burst to finish (plus a short gap so frames never overlap).
            delay(pcm.size * 1000L / rate + GAP_MS)
        } catch (e: Exception) {
            Log.w(TAG, "link tone failed", e)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    private companion object {
        const val GAP_MS = 120L
        const val TAG = "RickLink"
    }
}

internal fun deviceLabel(context: Context): String =
    android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: context.packageManager.getApplicationLabel(context.applicationInfo).toString()
