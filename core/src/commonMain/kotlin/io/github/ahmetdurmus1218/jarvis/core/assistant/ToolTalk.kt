package io.github.ahmetdurmus1218.jarvis.core.assistant

import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What small brains do instead of calling a tool (D143, measured with Gemma 4 E4B): they say "Hemen bakıyorum." and stop,
 * or write the call into the text of the answer, where the user saw it as a line of code.
 */
internal object ToolTalk {
    private const val KEY = "arac_cagrilari"

    const val ANSWER_NOW = "Bakacağını söyleme, artık baktın: yukarıdaki araç çıktılarına göre soruyu ŞİMDİ cevapla. " +
        "Çıktılarda cevap yoksa bildiğin kadarını söyle, emin değilsen bunu belirt; hiç bilmiyorsan bilmediğini söyle. Aynı JSON biçiminde yaz."

    /** Calls written inside the answer, e.g. in "detay": `<arac_cagrilari>[{\"ad\":\"wiki_ara\",...}]`. */
    fun embedded(raw: String): List<Pair<String, JsonObject>>? {
        val at = raw.indexOf(KEY).takeIf { it >= 0 } ?: return null
        val open = raw.indexOf('[', at).takeIf { it in at..at + KEY.length + 6 } ?: return null
        val close = generateSequence(raw.indexOf(']', open)) { raw.indexOf(']', it + 1) }.takeWhile { it >= 0 }.take(20)
        for (end in close) {
            val piece = raw.substring(open, end + 1)
            for (text in listOf(piece, piece.replace("\\\"", "\""))) {
                val calls = runCatching { SceneJson.parseToJsonElement(text) as? JsonArray }.getOrNull()?.mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    val name = runCatching { o["ad"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return@mapNotNull null
                    name to ((o["girdi"] as? JsonObject) ?: JsonObject(emptyMap()))
                }
                if (!calls.isNullOrEmpty()) return calls
            }
        }
        return null
    }

    /** [detail] without a call written into it; null when nothing else is left. */
    fun withoutCalls(detail: String?): String? =
        if (detail == null || KEY !in detail) detail else detail.substring(0, detail.indexOf(KEY)).trimEnd('<', '{', '"', '`', ' ', '\n').ifBlank { null }

    /** "Bakıyorum", "araştırayım", "bir arama yapmam gerekiyor": what will be done, on a normalized sentence. */
    private val PROMISE = Regex(
        "\\b(?:bakiyorum|bakayim|bakacagim|bakalim|kontrol (?:ediyorum|edeyim|edecegim)|arastiriyorum|arastirayim|arastiracagim|ariyorum|arayayim|arayacagim|" +
            "hesapliyorum|hesaplayayim|hesaplayalim|sorguluyorum|sorgulayayim|sorgulayacagim|(?:arama|arastirma|sorgu|sorgulama) (?:yapiyorum|yapayim|yapacagim|yapiliyor|yapmam (?:gerek|lazim)\\w*))\\b",
    )

    /** "Bir tane anlatayım. Dinle bakalım.": said instead of the joke itself; only in a short sentence, a tale may begin with "dinle". */
    private val WILL_MAKE = Regex(
        "\\b(?:anlatayim|anlatiyorum|anlatacagim|dinle|yazayim|yaziyorum|yazacagim|hazirlayayim|hazirliyorum|hazirlayalim|hazirlayacagim|yapalim|yapayim|baslayalim|basliyorum|vereyim|" +
            "siralayayim|sorayim|hazirladim|yazdim|iste sana|iste bir|asagida|kulaklarini ac|(?:kisa|uzun) (?:tutarim|tutayim|yazarim|yazayim))\\b",
    )

    private val FILLER = Regex("(?:tamam|tamamdir|peki|olur|tabii|tabii ki|elbette|hadi bakalim|harika)[ .!,…]*")

    /** "Bir masal anlatayım, hazır mısın?" is no real question. */
    private val READY = Regex("\\b(?:hazir misin|dinliyor musun|baslayalim mi|basliyorum, tamam mi)\\b")

    const val MAKE_NOW = "Yapacağını söyleme: istenenin kendisini ŞİMDİ, tam olarak yaz. Aynı JSON biçiminde."

    private fun promises(sentence: String): Boolean {
        val n = Turkish.normalize(sentence)
        return PROMISE.containsMatchIn(n) || sentence.length <= 90 && WILL_MAKE.containsMatchIn(n)
    }

    /** "Elimdeki kaynaklarda bu bilgi yok", "bulamadım": what was looked up does not answer it. */
    private val NOT_THERE = Regex(
        "\\b(?:bulamadim|bulamiyorum|rastlamadim|rastlayamadim|ulasamadim|ulasamiyorum|bilgi(?:m|si|ye|ler)?(?: \\S+){0,3} (?:yok|mevcut degil|bulunmuyor|bulunamadi|yer almiyor|gecmiyor|icermiyor|sahip degilim)|" +
            "(?:kaynak|belge|cikti|sonuc|arac|kutuphane)\\w*(?: \\S+){0,6} (?:yok|yokmus|yer almiyor|gecmiyor|bulunmuyor|bulunamadi|icermiyor|belirtilmemis|belirtilmiyor)|" +
            // "Buldum, ama doğrudan bir simge belirtmiyor", "köprülerle ilgiliymiş", "daha özel bir arama yapayım mı?"
            "(?:dogrudan|net|kesin|acik|spesifik)(?: \\S+){0,4} (?:belirtmiyor|belirtilmiyor|vermiyor|soylemiyor|yazmiyor|gecmiyor)|yerine \\S+ ilgili(?:ymis|ler)?|arama yapayim mi|arastirayim mi)\\b",
    )

    /** True when a scene says that the sources do not have the answer (D143). */
    fun saysNotThere(scene: Sahne): Boolean = NOT_THERE.containsMatchIn(Turkish.normalize(scene.ses))

    /** True when the promise is to look something up, not to make something. */
    fun promisesToLook(scenes: List<Sahne>): Boolean = scenes.any { PROMISE.containsMatchIn(Turkish.normalize(it.ses)) }

    /** True when an answer only says that Rick will look: every sentence is such a promise or a question back. */
    fun onlyPromises(scenes: List<Sahne>, detail: String?): Boolean {
        if (scenes.isEmpty() || !withoutCalls(detail).isNullOrBlank()) return false
        if (scenes.any { s -> s.gorsel?.let { it.tip != GorselTip.YOK && it.tip != GorselTip.BASLIK } == true }) return false
        val sentences = scenes.flatMap { it.ses.split(Regex("(?<=[.!?…])\\s+")) }.filter { it.isNotBlank() }
        val promised = sentences.count { promises(it) }
        // "Bakayım mı?" asks for leave: the user answers that.
        if (sentences.lastOrNull()?.trimEnd()?.let { it.endsWith("?") && !READY.containsMatchIn(Turkish.normalize(it)) } == true) return false
        return promised > 0 && sentences.all { promises(it) || FILLER.matches(Turkish.normalize(it).trim()) || it.trimEnd().endsWith("?") }
    }
}
