package io.github.ahmetdurmus1218.jarvis.core.studio.picture

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * A Turkish request ("gün batımında sahilde koşan bir at çiz") → the English prompt the picture
 * model reads (D69). The language model translates and adds detail when it is installed; without it
 * a small dictionary keeps the main words. A style word ("yağlı boya", "çizgi film") picks the look;
 * otherwise a realistic photo.
 */
object PicturePrompt {
    data class Prompt(val english: String, val style: Style)

    enum class Style(val words: String) {
        PHOTO("professional photograph, realistic, natural light, sharp focus, highly detailed"),
        OIL("oil painting, visible brush strokes, rich colors, masterpiece"),
        WATERCOLOR("watercolor painting, soft colors, paper texture"),
        PENCIL("pencil sketch, graphite drawing, detailed shading, white paper"),
        CARTOON("cartoon illustration, clean lines, vibrant colors"),
        ANIME("anime style illustration, detailed, vibrant colors"),
        RENDER("3d render, octane render, studio lighting, highly detailed"),
        PIXEL("pixel art, 16-bit, crisp pixels"),
    }

    /** Words that only say "draw it": left out of the picture. */
    private val commandWords = setOf(
        "ciz", "cizer", "cizin", "cizsene", "cizermisin", "ciziver", "yap", "yapar", "yapsana", "olustur", "uret", "goster",
        "bana", "benim", "icin", "lutfen", "resmini", "resmi", "resim", "gorsel", "gorseli", "fotografini", "fotografi",
        "fotograf", "bir", "tane", "misin", "musun", "mi", "mu", "sen", "simdi", "hemen", "seklinde", "tarzinda", "olarak",
        "gercekci", "yagli", "boya", "suluboya", "karakalem", "cizgi", "film", "anime", "pixel", "piksel",
    )

    fun style(norm: String): Style = asked(norm) ?: Style.PHOTO

    /** The style the request names, or null. */
    fun asked(norm: String): Style? {
        val n = " $norm "
        return when {
            n.contains("yagli boya") || n.contains("tablo") -> Style.OIL
            n.contains("suluboya") || n.contains("sulu boya") -> Style.WATERCOLOR
            n.contains("karakalem") || n.contains("kara kalem") || n.contains("kursun kalem") || n.contains(" eskiz") -> Style.PENCIL
            n.contains("cizgi film") || n.contains("karikatur") || n.contains(" cocuk kitabi") -> Style.CARTOON
            n.contains(" anime") || n.contains(" manga") -> Style.ANIME
            n.contains("piksel") || n.contains(" pixel") -> Style.PIXEL
            n.contains(" render") -> Style.RENDER
            n.contains("gercekci") || n.contains(" fotograf") -> Style.PHOTO
            else -> null
        }
    }

    /** [request] → the model's prompt; [previous] is the last picture's prompt when the request changes it. */
    suspend fun make(request: String, llm: LlmEngine?, previous: String? = null): Prompt {
        val norm = Turkish.normalize(request)
        // A change keeps the last picture's style unless it names a new one ("yağlı boya yap").
        val before = previous?.let { p -> Style.entries.firstOrNull { p.endsWith(", " + it.words) } }
        val subject = previous?.let { p -> before?.let { p.removeSuffix(", " + it.words) } ?: p }
        val style = asked(norm) ?: before ?: Style.PHOTO
        val styleOnly = subject != null && norm.split(' ').all { it in commandWords || it in STYLE_WORDS || it.isBlank() }
        val translated = when {
            styleOnly -> subject!!
            else -> llm?.let { runCatching { ask(it, request, subject) }.getOrNull() }?.takeIf { it.isNotBlank() } ?: dictionary(norm, subject)
        }
        return Prompt(clean("$translated, ${style.words}"), style)
    }

    private val STYLE_WORDS = setOf("yagli", "boya", "boyali", "tablo", "suluboya", "sulu", "karakalem", "kara", "kalem", "kursun", "eskiz", "cizgi", "film", "karikatur", "anime", "manga", "piksel", "pixel", "render", "gercekci", "fotograf", "tarzi", "tarzinda", "gibi")

    private suspend fun ask(llm: LlmEngine, request: String, previous: String?): String {
        val user = if (previous == null) request else "Önceki resim: $previous\nDeğişiklik: $request"
        val stripper = ThinkStripper()
        val sb = StringBuilder()
        llm.stream(listOf(ChatMessage(Role.SYSTEM, SYSTEM), ChatMessage(Role.USER, user)), CONFIG).collect { sb.append(stripper.feed(it)) }
        return firstLine(sb.toString())
    }

    private fun firstLine(text: String): String {
        val line = text.lineSequence().map { it.trim().trim('"', '`', '*') }.firstOrNull { it.isNotEmpty() } ?: return ""
        val t = line.removePrefix("Prompt:").removePrefix("prompt:").removePrefix("English:").trim()
        // Only plain English words may reach the model: anything else means the answer went wrong.
        return if (t.length in 3..400 && t.all { it.code < 128 }) t else ""
    }

    private fun clean(p: String): String =
        p.replace(Regex("\\s+"), " ").replace(Regex("(,\\s*)+"), ", ").trim(' ', ',').take(380)

    /** Without the language model: the request's known words, in English, in their order. */
    internal fun dictionary(norm: String, previous: String?): String {
        val words = norm.split(' ').filter { it.isNotBlank() && it !in commandWords }
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val two = if (i + 1 < words.size) "${words[i]} ${words[i + 1]}" else null
            val hit2 = two?.let { PHRASES[it] }
            if (hit2 != null) { out += hit2; i += 2; continue }
            lookup(words[i])?.let { out += it }
            i++
        }
        val base = out.distinct().joinToString(" ")
        return when {
            previous != null && base.isNotBlank() -> "$previous, $base"
            previous != null -> previous
            base.isNotBlank() -> base
            else -> "a beautiful scene"
        }
    }

    /** A word with Turkish endings ("kediyi", "denizde", "kırmızı") → its English, when known. */
    private fun lookup(w: String): String? {
        WORDS[w]?.let { return it }
        for (cut in 1..5) {
            if (w.length - cut < 3) break
            WORDS[w.dropLast(cut)]?.let { return it }
        }
        return null
    }

    private val CONFIG = GenerationConfig(maxTokens = 120, temperature = 0.3f)

    private val SYSTEM = """
You write prompts for an image generator. Turn the user's Turkish request into ONE line of English: the subject first, then details (appearance, setting, light, colors, camera angle), comma-separated, at most 40 words.
Do not add a style unless asked. No quotes, no explanation, only the line.
If a previous picture is given, keep it and apply the change.
""".trim()

    private val PHRASES = mapOf(
        "gun batimi" to "sunset", "gun batiminda" to "at sunset", "gun dogumu" to "sunrise", "uzay gemisi" to "spaceship",
        "kuzey isiklari" to "northern lights", "kar tanesi" to "snowflake", "deniz feneri" to "lighthouse", "galata kulesi" to "Galata Tower, Istanbul",
        "kiz kulesi" to "Maiden's Tower, Istanbul", "ayasofya" to "Hagia Sophia", "kapadokya" to "Cappadocia hot air balloons",
        "yapay zeka" to "artificial intelligence", "su alti" to "underwater", "yagmurlu gece" to "rainy night",
    )

    private val WORDS = mapOf(
        // Animals.
        "kedi" to "cat", "kopek" to "dog", "kus" to "bird", "at" to "horse", "aslan" to "lion", "kaplan" to "tiger", "kurt" to "wolf",
        "ayi" to "bear", "tilki" to "fox", "tavsan" to "rabbit", "fil" to "elephant", "zurafa" to "giraffe", "balik" to "fish",
        "yunus" to "dolphin", "balina" to "whale", "kartal" to "eagle", "baykus" to "owl", "kelebek" to "butterfly", "ari" to "bee",
        "inek" to "cow", "koyun" to "sheep", "tavuk" to "chicken", "ejderha" to "dragon", "dinozor" to "dinosaur", "penguen" to "penguin",
        "maymun" to "monkey", "yilan" to "snake", "kopekbaligi" to "shark", "papagan" to "parrot", "kugu" to "swan",
        // People.
        "adam" to "man", "kadin" to "woman", "cocuk" to "child", "bebek" to "baby", "kiz" to "girl", "oglan" to "boy", "yasli" to "old",
        "asker" to "soldier", "sovalye" to "knight", "robot" to "robot", "astronot" to "astronaut", "prenses" to "princess", "kral" to "king",
        "doktor" to "doctor", "ogretmen" to "teacher", "insan" to "person", "insanlar" to "people", "aile" to "family",
        // Places and nature.
        "ev" to "house", "sehir" to "city", "koy" to "village", "kale" to "castle", "sato" to "castle", "kopru" to "bridge", "yol" to "road",
        "sokak" to "street", "orman" to "forest", "agac" to "tree", "cicek" to "flower", "gul" to "rose", "lale" to "tulip", "dag" to "mountain",
        "deniz" to "sea", "okyanus" to "ocean", "gol" to "lake", "nehir" to "river", "selale" to "waterfall", "sahil" to "beach", "plaj" to "beach",
        "ada" to "island", "col" to "desert", "kar" to "snow", "yagmur" to "rain", "bulut" to "clouds", "gokyuzu" to "sky", "gunes" to "sun",
        "ay" to "moon", "yildiz" to "stars", "yildizlar" to "stars", "uzay" to "outer space", "gezegen" to "planet", "dunya" to "planet Earth",
        "bahce" to "garden", "park" to "park", "tarla" to "field", "cami" to "mosque", "kule" to "tower", "oda" to "room", "mutfak" to "kitchen",
        "istanbul" to "Istanbul", "bogaz" to "Bosphorus", "gece" to "night", "sabah" to "morning", "aksam" to "evening", "kis" to "winter",
        "yaz" to "summer", "ilkbahar" to "spring", "sonbahar" to "autumn", "sis" to "fog", "firtina" to "storm", "volkan" to "volcano",
        // Things.
        "araba" to "car", "ucak" to "airplane", "gemi" to "ship", "tekne" to "boat", "tren" to "train", "bisiklet" to "bicycle",
        "motosiklet" to "motorcycle", "roket" to "rocket", "masa" to "table", "sandalye" to "chair", "kitap" to "book", "bilgisayar" to "computer",
        "telefon" to "phone", "saat" to "clock", "lamba" to "lamp", "kilic" to "sword", "tac" to "crown", "elma" to "apple", "pasta" to "cake",
        "kahve" to "coffee", "cay" to "tea", "pizza" to "pizza", "yemek" to "food", "gitar" to "guitar", "piyano" to "piano", "top" to "ball",
        // Colours and looks.
        "kirmizi" to "red", "mavi" to "blue", "yesil" to "green", "sari" to "yellow", "turuncu" to "orange", "mor" to "purple", "pembe" to "pink",
        "beyaz" to "white", "siyah" to "black", "gri" to "gray", "kahverengi" to "brown", "altin" to "golden", "gumus" to "silver",
        "buyuk" to "big", "kucuk" to "small", "guzel" to "beautiful", "eski" to "old", "yeni" to "new", "modern" to "modern", "uzun" to "tall",
        "sevimli" to "cute", "korkunc" to "scary", "mutlu" to "happy", "uzgun" to "sad", "parlak" to "bright", "karanlik" to "dark",
        "sisli" to "foggy", "karli" to "snowy", "yagmurlu" to "rainy", "futuristik" to "futuristic", "fantastik" to "fantasy",
        // Actions and places in a sentence.
        "kosan" to "running", "ucan" to "flying", "yuzen" to "swimming", "oturan" to "sitting", "uyuyan" to "sleeping", "oynayan" to "playing",
        "ustunde" to "on", "icinde" to "in", "yaninda" to "next to", "altinda" to "under", "ile" to "with", "ve" to "and",
    )
}
