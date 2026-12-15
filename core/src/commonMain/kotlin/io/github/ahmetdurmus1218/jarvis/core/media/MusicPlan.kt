package io.github.ahmetdurmus1218.jarvis.core.media

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * A song from a sentence (D111): "bana yaz tatili hakkında neşeli bir şarkı yap", "30 saniyelik sakin bir fon müziği".
 * Rick's own model writes the Turkish lyrics and an English style line (the music model learned its styles in
 * English); ACE-Step composes and sings it on the PC. This file only plans; it runs nothing.
 */
object MusicPlan {
    /** What the user asked: their words, whether without singing, and the length. */
    data class Ask(val words: String, val instrumental: Boolean, val seconds: Int)

    /** What the music model gets. [lyrics] has section tags ([Verse], [Chorus]) or is "[Instrumental]". */
    data class Song(val title: String, val caption: String, val lyrics: String, val bpm: Int?, val seconds: Int) {
        val instrumental get() = lyrics == INSTRUMENTAL
    }

    const val INSTRUMENTAL = "[Instrumental]"
    const val DEFAULT_SECONDS = 60
    const val MIN_SECONDS = 10
    const val MAX_SECONDS = 240

    /** The request in [text], or null when it does not ask for music to be made. */
    fun parse(text: String): Ask? {
        val t = " " + Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        fun has(vararg w: String) = w.any { t.contains(it) }
        // "Tarkan'ın şarkısını çal" plays music; it does not make it.
        if (has(" cal ", " cal", " ac ", " dinlet", "youtube", "spotify")) return null
        // "Videonun müziğini mp3 yap" is a file job (D100).
        if (has(" mp3", " mp4", " wav", " m4a", "sesini", "muzigini", "videonun", "videodaki")) return null
        val song = has(" sarki", " sarkisi", " sarkiyi", " muzik", " muzigi", " beste", " melodi", " jingle", " ezgi", " fon muzig")
        val make = has(
            " yap", " besteles", " bestele", " uret", " olustur", " soyle", " seslendir", " hazirla",
        )
        if (!song || !make) return null
        val instrumental = has("enstrumantal", "enstruman", "sozsuz", "sozleri olmasin", "vokalsiz", "fon muzig", "arka plan muzig", " jingle")
        val seconds = Regex("(\\d{1,3}) ?(saniye|sn|dakika|dk)").find(t)?.let { m ->
            val n = m.groupValues[1].toInt()
            if (m.groupValues[2].startsWith("d")) n * 60 else n
        } ?: DEFAULT_SECONDS
        return Ask(text.trim(), instrumental, seconds.coerceIn(MIN_SECONDS, MAX_SECONDS))
    }

    /** The instructions for Rick's model; it answers with one JSON object. */
    fun system(ask: Ask): String = buildString {
        append("Sen bir söz yazarı ve müzik yapımcısısın. Kullanıcının isteğine göre bir şarkı planla.\n")
        append("Yalnızca tek bir JSON nesnesi yaz, başka hiçbir şey yazma:\n")
        append("{\"baslik\":\"kısa Türkçe başlık\",\"tarz\":\"English style tags: genre, mood, instruments, vocal type, tempo feel\",")
        append("\"bpm\":sayı,\"sozler\":\"...\"}\n")
        append("Kurallar:\n")
        append("- \"tarz\" İngilizce, virgülle ayrılmış kısa etiketler (ör. \"upbeat turkish pop, acoustic guitar, darbuka, warm female vocals\").\n")
        if (ask.instrumental) {
            append("- Bu şarkı sözsüz (enstrümantal): \"sozler\" tam olarak \"[Instrumental]\" olsun.\n")
        } else {
            append("- \"sozler\" Türkçe, doğal ve kafiyeli; bölümleri köşeli parantezle işaretle: [Verse], [Chorus], [Bridge], [Outro].\n")
            append("- Süre yaklaşık ${ask.seconds} saniye: ")
            append(if (ask.seconds <= 45) "bir kıta ve bir nakarat yeter.\n" else if (ask.seconds <= 120) "iki kıta, nakarat iki kez.\n" else "üç kıta, köprü ve nakaratlar.\n")
            append("- Kimseyi kötüleyen, nefret ya da şiddet içeren söz yazma; gerçek bir şarkının sözlerini kopyalama.\n")
        }
        append("- bpm 60 ile 180 arasında bir tam sayı.")
    }

    /** What the model wrote, as a song; a missing or broken answer gives a plain song from the user's words. */
    fun read(answer: String?, ask: Ask): Song {
        val obj = answer?.let { a ->
            val start = a.indexOf('{')
            val end = a.lastIndexOf('}')
            if (start < 0 || end <= start) null else runCatching { Json.parseToJsonElement(a.substring(start, end + 1)).jsonObject }.getOrNull()
        }
        fun text(key: String) = (obj?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val title = text("baslik").ifEmpty { titleOf(ask.words) }.take(60)
        val caption = text("tarz").ifEmpty { if (ask.instrumental) "calm instrumental background music, soft piano, warm pads" else "turkish pop song, warm vocals, acoustic guitar, light drums" }
            .replace('\n', ' ').take(400)
        val written = text("sozler").replace("\r", "")
        val lyrics = when {
            ask.instrumental -> INSTRUMENTAL
            written.isBlank() || written.equals(INSTRUMENTAL, ignoreCase = true) -> "[Verse]\n" + ask.words.take(200)
            else -> written.take(3000)
        }
        val bpm = (obj?.get("bpm") as? JsonPrimitive)?.let { it.intOrNull ?: it.content.filter(Char::isDigit).toIntOrNull() }?.takeIf { it in 40..220 }
        return Song(title, caption, lyrics, bpm, ask.seconds)
    }

    /** The request file for acestep.cpp's `ace-lm` (it adds the audio codes, then `ace-synth` sings it). */
    fun request(song: Song, lmModel: String, synthModel: String): String = buildJsonObject {
        put("lm_model", lmModel)
        put("synth_model", synthModel)
        put("caption", song.caption)
        put("lyrics", song.lyrics)
        put("vocal_language", if (song.instrumental) "unknown" else "tr")
        put("duration", song.seconds)
        song.bpm?.let { put("bpm", it) }
        put("inference_steps", 8)
        put("output_format", "mp3")
        put("mp3_bitrate", 192)
    }.toString()

    /** A file name from the title: letters, digits and spaces only. */
    fun fileName(song: Song): String =
        song.title.replace(Regex("[^\\p{L}\\p{N} -]"), "").trim().replace(Regex("\\s+"), " ").take(50).ifEmpty { "rick-sarki" }

    private fun titleOf(words: String): String {
        val about = Regex("(?i)(.+?) (hakkında|üzerine|ile ilgili)").find(words)?.groupValues?.get(1)?.split(' ')?.takeLast(3)?.joinToString(" ")
        return (about ?: "Rick'in şarkısı").replaceFirstChar { it.uppercase() }
    }
}
