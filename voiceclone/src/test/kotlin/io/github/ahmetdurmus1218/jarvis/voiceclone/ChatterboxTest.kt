package io.github.ahmetdurmus1218.jarvis.voiceclone

import java.io.File
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatterboxTest {
    @Test
    fun sentencesAreShortAndKeepEveryWord() {
        val long = "Bu çok uzun bir cümle, " + "kelime ".repeat(80) + "bitti. İkinci cümle! Üçüncü?"
        val parts = Chatterbox.sentences(long)
        assertTrue(parts.all { it.length <= 221 }, parts.toString())
        assertEquals(long.split(Regex("\\s+")).filter { it.isNotBlank() }, parts.flatMap { it.split(' ') }.filter { it.isNotBlank() })
        assertEquals(listOf("Merhaba.", "Nasılsın?"), Chatterbox.sentences(" Merhaba.  Nasılsın? ... "))
    }

    @Test
    fun voiceFileRoundTrip() {
        val v = Chatterbox.Voice(FloatArray(2 * 1024) { it.toFloat() }, 2, longArrayOf(5, 6), FloatArray(192) { -it.toFloat() }, FloatArray(3 * 80) { 0.5f }, 3)
        val back = Chatterbox.Voice.read(v.bytes())
        assertTrue(back.features.contentEquals(v.features) && back.tokens.contentEquals(v.tokens) && back.speaker.contentEquals(v.speaker) && back.melFrames.contentEquals(v.melFrames))
        assertEquals(3, back.melLength)
    }

    @Test
    fun wavRoundTrip() {
        val s = FloatArray(2400) { kotlin.math.sin(it / 10.0).toFloat() * 0.5f }
        val bytes = Wav.write(s, 24_000)
        val back = Wav.read(bytes)!!
        assertEquals(24_000, back.rate)
        assertEquals(s.size, back.samples.size)
        assertTrue(s.indices.all { kotlin.math.abs(s[it] - back.samples[it]) < 1e-3 })
        assertTrue(String(bytes, Charsets.UTF_8).contains("Rick"))
    }

    /** The real model, only when its folder is given: RICK_CHATTERBOX=<dir with the ONNX files and default_voice.wav>. */
    @Test
    fun realModelSpeaksTurkish() {
        val dir = System.getProperty("rick.chatterbox")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val reference = Wav.read(File(dir.parentFile, "default_voice.wav").readBytes())!!
        val engine = Chatterbox(dir, log = ::println)
        var t = System.currentTimeMillis()
        val voice = Chatterbox.Voice.read(engine.learn(Wav.resample(reference.samples, reference.rate, 24_000)).bytes())
        println("learn ${System.currentTimeMillis() - t} ms, voice ${voice.bytes().size} bytes, tokens ${voice.tokens.size}")
        val text = ChatterboxText(File(dir, Chatterbox.TOKENIZER).readText())
        t = System.currentTimeMillis()
        val said = "Merhaba efendim, Rick hazır. Bugün hava çok güzel, dışarı çıkalım mı?"
        val sound = engine.speak(text, said, voice, progress = { a, b -> println("step $a/$b at ${System.currentTimeMillis() - t} ms") })
        val seconds = sound.size / 24_000.0
        println("speak ${System.currentTimeMillis() - t} ms for %.1f s".format(seconds))
        File(System.getProperty("java.io.tmpdir"), "rick-clone.wav").writeBytes(Wav.write(sound, 24_000))
        val rms = sqrt(sound.map { it * it }.average())
        assertTrue(seconds in 2.5..15.0, "length $seconds s")
        assertTrue(rms > 0.01, "rms $rms")
    }
}
