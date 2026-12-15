package io.github.ahmetdurmus1218.jarvis.android

import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.VoiceCloner
import io.github.ahmetdurmus1218.jarvis.voiceclone.Chatterbox
import io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice
import io.github.ahmetdurmus1218.jarvis.voiceclone.Wav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Voice cloning on the phone (D109): Chatterbox with ONNX Runtime (onnxruntime-android) on the CPU. */
class AndroidVoiceCloner(private val voice: LearnedVoice, private val installed: () -> Boolean) : VoiceCloner {
    override val group: String = LearnedVoice.GROUP

    override fun ready(): Boolean = installed() && voice.ready()

    override fun hasVoice(): Boolean = voice.has()

    override suspend fun learn(wav: ByteArray?, samples16k: FloatArray, progress: (String) -> Unit): Double? = withContext(Dispatchers.Default) {
        val full = wav?.let(Wav::read)?.takeIf { it.rate >= 16_000 && it.samples.isNotEmpty() }
        try {
            if (full != null) voice.learn(full.samples, full.rate) else voice.learn(samples16k, 16_000)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override suspend fun speak(text: String, progress: (String) -> Unit): Recorded? = withContext(Dispatchers.Default) {
        if (!voice.has()) return@withContext null
        val job = coroutineContext[Job]
        val samples = voice.speak(
            io.github.ahmetdurmus1218.jarvis.core.tts.SpokenTurkish.of(text),
            progress = { done, total -> progress("Öğrenilen sesle okunuyor… %${100 * done / maxOf(1, total)}") },
            stop = { job?.isActive == false },
        )
        Recorded(samples, Chatterbox.SAMPLE_RATE, "Öğrenilen ses")
    }

    override fun wav(sound: Recorded): ByteArray = Wav.write(sound.samples, sound.rate)

    override fun forget(): Boolean = voice.forget()
}
