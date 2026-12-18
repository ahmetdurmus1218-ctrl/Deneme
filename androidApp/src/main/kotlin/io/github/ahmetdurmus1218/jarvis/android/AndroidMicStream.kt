package io.github.ahmetdurmus1218.jarvis.android

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.ahmetdurmus1218.jarvis.ui.MicStream
import kotlin.concurrent.thread

/** The phone microphone as a 16 kHz stream: claps, and hands-free standby while Rick is shown. */
class AndroidMicStream(
    private val granted: () -> Boolean,
    private val ensurePermission: suspend () -> Boolean,
    private val context: android.content.Context? = null,
) : MicStream {
    override val permitted: Boolean get() = granted()

    override suspend fun requestPermission(): Boolean = ensurePermission()

    @Volatile private var running = false
    private var worker: Thread? = null

    override suspend fun start(onSamples: (FloatArray, Int) -> Unit): Boolean =
        open(listOf(MediaRecorder.AudioSource.MIC), onSamples)

    /**
     * The link's tones (D93): UNPROCESSED where the phone offers it, else VOICE_RECOGNITION (no noise
     * suppression or automatic gain by Android's rules), else the plain microphone. Some phones' plain
     * microphone suppresses steady tones as noise: the PC beeped and the phone heard nothing.
     */
    override suspend fun startForTones(onSamples: (FloatArray, Int) -> Unit): Boolean {
        val unprocessed = runCatching {
            context?.getSystemService(android.media.AudioManager::class.java)
                ?.getProperty(android.media.AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        }.getOrDefault(false)
        val sources = listOfNotNull(
            MediaRecorder.AudioSource.UNPROCESSED.takeIf { unprocessed },
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        return open(sources, onSamples)
    }

    /**
     * While Rick speaks (talking over him): the voice-call source, which phones route through their echo
     * canceller, and Android's own echo canceller and noise suppressor on top where the phone has them.
     */
    override suspend fun startWhileSpeaking(onSamples: (FloatArray, Int) -> Unit): Boolean =
        open(listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC), onSamples, cancelEcho = true)

    @SuppressLint("MissingPermission") // ensurePermission() is checked first
    private suspend fun open(sources: List<Int>, onSamples: (FloatArray, Int) -> Unit, cancelEcho: Boolean = false): Boolean {
        stop()
        if (!ensurePermission()) return false
        val rate = 16_000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        var opened: AudioRecord? = null
        for (source in sources) {
            val r = try {
                AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate / 5 * 2))
            } catch (_: Exception) {
                null
            } ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) { opened = r; break }
            r.release()
        }
        val rec = opened ?: return false
        val effects = if (cancelEcho) listOfNotNull(
            runCatching { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.setEnabled(true) } else null }.getOrNull(),
            runCatching { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(rec.audioSessionId)?.also { it.setEnabled(true) } else null }.getOrNull(),
        ) else emptyList()
        running = true
        worker = thread(name = "jarvis-clap-mic", isDaemon = true) {
            val buf = ShortArray(rate / 20)
            val f = FloatArray(buf.size)
            try {
                rec.startRecording()
                var idle = 0
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) {
                        // Nothing delivered (another app has the microphone, or an error): never spin a
                        // processor core on it, and give up after a few seconds.
                        if (++idle > 300) break
                        Thread.sleep(10)
                        continue
                    }
                    idle = 0
                    for (i in 0 until n) f[i] = buf[i] / 32768f
                    onSamples(f, n)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { rec.stop() }
                effects.forEach { runCatching { it.release() } }
                rec.release()
            }
        }
        return true
    }

    override fun stop() {
        running = false
        worker?.join(500)
        worker = null
    }
}
