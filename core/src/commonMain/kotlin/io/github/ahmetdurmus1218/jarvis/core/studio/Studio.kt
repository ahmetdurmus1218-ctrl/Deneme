package io.github.ahmetdurmus1218.jarvis.core.studio

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkStripper
import io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Obj
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePrompt
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * The Studio's brain (D61). Fastest path first: a quick edit of what is on the canvas, then a ready
 * template, and only then the language model, which writes a [StudioScene] (data, never code).
 */
class Studio(
    /** The real language model, or null (none installed / the mock). */
    private val model: () -> LlmEngine?,
    /** The model's eyes, when it can see. */
    private val eyes: () -> VisionLlm? = { null },
    private val clock: () -> Long = ::nowMs,
    /** The platform's image decoder (JPEG → small pixel copy), for drawing from a photo without a model (D64). */
    private val decode: (ByteArray) -> ImageTo3D.Pixels? = { null },
    /** The phone's depth model (D65): how far every pixel of the photo is; null when not installed. */
    private val depth: suspend (ByteArray) -> ImageTo3D.DepthMap? = { null },
    /** The picture model (D69): whatever the user says, drawn as a real picture; null when not installed. */
    private val pictures: () -> PictureMaker? = { null },
    /** A new noise seed for every new picture. */
    private val seeds: () -> Long = { kotlin.random.Random.nextLong(1, Long.MAX_VALUE) },
    /** The video model (D76): "koşan bir at videosu"; null when not installed. */
    private val videos: () -> io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoMaker? = { null },
    /** Longest clip this device makes in one go (phone: a few seconds; PC: more). */
    private val maxVideoSeconds: Int = 2,
) {
    /** TRACE: from a photo without any model (the drawing's own lines, or a relief); DEPTH: with the depth model; PICTURE: the picture model. */
    enum class How { EDIT, TEMPLATE, MODEL, TRACE, DEPTH, PICTURE, NONE }

    private val _stage = MutableStateFlow<String?>(null)

    /** What a long drawing is doing right now ("Resmi çiziyorum…"), null when idle. */
    val stage: StateFlow<String?> = _stage.asStateFlow()

    private val _preview = MutableStateFlow<ByteArray?>(null)

    /** A rough look at the picture being drawn (D82), null when there is none. */
    val preview: StateFlow<ByteArray?> = _preview.asStateFlow()

    data class Result(val scene: StudioScene?, val said: String, val how: How, val ms: Long)

    suspend fun draw(request: String, current: StudioScene?): Result {
        val start = clock()
        val norm = Turkish.normalize(request)
        fun done(s: StudioScene?, said: String, how: How) = Result(s, said, how, clock() - start)
        // A video: asked for by name, or "başka bir tane" while a clip is on the canvas.
        if (VideoWordsGate.wants(norm, current)) {
            val vm = videos() ?: return done(null, NO_VIDEO_MODEL, How.NONE)
            val again = current?.mode == StudioScene.MODE_VIDEO && PictureWords.again(norm)
            return video(vm, request, norm, if (again) current?.prompt else null).copy(ms = clock() - start)
        }
        val maker = pictures()
        if (current?.mode == StudioScene.MODE_PICTURE) pictureEdit(current, request, norm, maker)?.let { return it.copy(ms = clock() - start) }
        if (current != null && current.mode != StudioScene.MODE_PICTURE && current.mode != StudioScene.MODE_VIDEO) StudioEdits.apply(current, request)?.let { return done(it.scene, it.said, How.EDIT) }
        val template = StudioTemplates.match(norm, request)
        // With the picture model, anything that is not a lesson (planets, DNA, a chart…) or a plain
        // shape becomes a real picture, unless the user asks for 3D (D69).
        if (maker != null && !PictureWords.asks3d(norm) && (PictureWords.asksPicture(norm) || template == null || template.scene.title in PictureWords.TOY_TEMPLATES)) {
            return picture(maker, request, null, seeds()).copy(ms = clock() - start)
        }
        template?.let { return done(it.scene, it.said, How.TEMPLATE) }
        val llm = model() ?: return done(null, NO_MODEL, How.NONE)
        val made = ask(llm, request, current) ?: return done(null, "Bunu çizemedim efendim. Biraz daha basit anlatır mısınız? Örneğin: \"masanın üstünde kırmızı bir vazo\".", How.NONE)
        return done(made.first, made.second, How.MODEL)
    }

    /**
     * A photo or a drawing on paper → a scene. A photo goes to the depth model first, when the phone
     * has it (D65): the photo itself in real 3D. Otherwise a model that can see names what is in it
     * and draws that; without one (or when the user asks for their own lines or a relief) the picture
     * itself becomes 3D (D64): a drawing's shapes are raised, a photo becomes a relief.
     */
    suspend fun fromImage(jpeg: ByteArray, hint: String, current: StudioScene?): Result {
        val start = clock()
        val norm = Turkish.normalize(hint)
        val pixels = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { decode(jpeg) }.getOrNull() }
        val drawing = pixels != null && ImageTo3D.isDrawing(pixels, hint)
        // A photo with the depth model (D65): the photo itself in real 3D, truer than any guess of its shapes.
        if (pixels != null && !drawing && !ImageTo3D.asksForTracing(norm)) {
            val d = runCatching { depth(jpeg) }.getOrNull()
            val made = d?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { ImageTo3D.make(pixels, hint, it) }.getOrNull() } }
            if (made != null) return Result(made.scene, made.said, How.DEPTH, clock() - start)
        }
        val v = eyes()?.takeIf { it.canSee() }
        if (v != null && !ImageTo3D.asksForTracing(norm)) {
            val messages = listOf(
                ChatMessage(Role.SYSTEM, SYSTEM),
                ChatMessage(Role.USER, "Bu görseldeki şeyi basit bir 3D sahne olarak çiz. Nesneleri tanı, oranlarını görselden al. ${hint.trim()}".trim()),
            )
            val text = runCatching { collect(v.streamWithImage(messages, jpeg, CONFIG)) }.getOrDefault("")
            parse(text, hint)?.let { return Result(it.first, it.second, How.MODEL, clock() - start) }
        }
        val made = pixels?.let { p ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { ImageTo3D.make(p, hint) }.getOrNull() }
        } ?: return Result(null, NO_PICTURE, How.NONE, clock() - start)
        return Result(made.scene, made.said, How.TRACE, clock() - start)
    }

    /** Changes to a picture on the canvas: 3D from it, another one, or the same one changed. */
    private suspend fun pictureEdit(current: StudioScene, request: String, norm: String, maker: PictureMaker?): Result? {
        if (PictureWords.asks3d(norm) && !PictureWords.asksNew(norm)) {
            val jpeg = current.image?.let { runCatching { decode64(it) }.getOrNull() } ?: return null
            return fromImage(jpeg, "", current)
        }
        maker ?: return null
        val prompt = current.prompt ?: return null
        if (PictureWords.again(norm)) return picture(maker, request, null, seeds(), english = prompt)
        // "kediyi siyah yap", "arkaya dağ ekle": the same picture changed, same seed for the same layout.
        if (!PictureWords.asksNew(norm)) return picture(maker, request, prompt, current.seed)
        return null
    }

    private suspend fun picture(maker: PictureMaker, request: String, previous: String?, seed: Long, english: String? = null): Result {
        try {
            _stage.value = "İsteğinizi anlıyorum…"
            val prompt = english ?: PicturePrompt.make(request, model(), previous).english
            val jpeg = try {
                maker.make(prompt, seed) { p ->
                    _stage.value = p.text()
                    p.preview?.let { _preview.value = it }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // "Durdur": the engine was told to stop; nothing to say here
            } catch (e: Exception) {
                null
            } ?: return Result(null, "Resmi çizemedim efendim. Resim modeli yüklenemedi ya da bellek yetmedi; uygulamayı kapatıp tekrar deneyebilir misiniz?", How.NONE, 0)
            val scene = StudioScene(title = title(request), mode = StudioScene.MODE_PICTURE, image = encode64(jpeg), prompt = prompt, seed = seed, labels = false)
            val said = if (previous == null) "Çizdim efendim. \"Başka bir tane\", \"daha karanlık olsun\" ya da \"3D yap\" diyebilirsiniz." else "Değiştirdim efendim."
            return Result(scene, said, How.PICTURE, 0)
        } finally {
            _stage.value = null
            _preview.value = null
        }
    }

    private suspend fun video(maker: io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoMaker, request: String, norm: String, english: String?): Result {
        try {
            _stage.value = "İsteğinizi anlıyorum…"
            val subject = io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoWords.subject(request)
            val prompt = english ?: PicturePrompt.make(subject, model(), null).english
            val asked = io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoWords.seconds(norm)
            val seconds = (asked ?: DEFAULT_VIDEO_SECONDS).coerceIn(1, maxVideoSeconds)
            val seed = seeds()
            val clip = try {
                maker.make(io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoRequest(prompt, seed, seconds)) { st ->
                    _stage.value = when (st) {
                        io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoStage.READING -> "İsteğinizi okuyorum…"
                        io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoStage.DRAWING -> "Videoyu çiziyorum… (birkaç dakika sürebilir)"
                        io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoStage.FINISHING -> "Kareleri birleştiriyorum…"
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // "Durdur"
            } catch (e: Exception) {
                null
            }?.takeIf { it.frames.isNotEmpty() }
                ?: return Result(null, "Videoyu yapamadım efendim. Video modeli yüklenemedi ya da bellek yetmedi; diğer uygulamaları kapatıp tekrar deneyebilir misiniz?", How.NONE, 0)
            val scene = StudioScene(
                title = title(subject), mode = StudioScene.MODE_VIDEO, image = encode64(clip.frames.first()),
                frames = clip.frames.map(::encode64), fps = clip.fps, prompt = prompt, seed = seed, labels = false,
            )
            val cut = if (asked != null && asked > seconds) " Bu cihazda en fazla $maxVideoSeconds saniye yapabiliyorum." else ""
            return Result(scene, "Videonuz hazır efendim (${clip.frames.size} kare, ${clip.fps} kare/sn).$cut \"Başka bir tane\" diyebilir ya da kaydedebilirsiniz.", How.PICTURE, 0)
        } finally {
            _stage.value = null
        }
    }

    private fun title(request: String): String = request.trim().replaceFirstChar { it.uppercase() }.take(60)

    @OptIn(ExperimentalEncodingApi::class)
    private fun encode64(b: ByteArray): String = Base64.encode(b)

    @OptIn(ExperimentalEncodingApi::class)
    private fun decode64(s: String): ByteArray = Base64.decode(s)

    private suspend fun ask(llm: LlmEngine, request: String, current: StudioScene?): Pair<StudioScene, String>? {
        val user = if (current == null) request else "Şu anki sahne:\n${current.toJson().take(6000)}\n\nİstek: $request\nSahnenin tamamını yeni haliyle ver."
        val messages = mutableListOf(ChatMessage(Role.SYSTEM, SYSTEM), ChatMessage(Role.USER, user))
        val first = collect(llm.stream(messages, CONFIG))
        parse(first, request)?.let { return it }
        // One repair attempt (section 5.3): the same request, asking for valid JSON only.
        messages += ChatMessage(Role.ASSISTANT, first.take(4000))
        messages += ChatMessage(Role.USER, "Bu geçerli bir JSON değil. Yalnızca şemaya uyan tek bir JSON nesnesi ver.")
        return parse(collect(llm.stream(messages, CONFIG)), request)
    }

    private suspend fun collect(flow: kotlinx.coroutines.flow.Flow<String>): String {
        val stripper = ThinkStripper()
        val sb = StringBuilder()
        flow.collect { sb.append(stripper.feed(it)) }
        return sb.toString()
    }

    companion object {
        const val NO_MODEL = "Hazır çizimlerimde bu yok; yenisini çizmek için dil modeli gerekiyor (Sistem → Modeller). Hazır olanlar: güneş sistemi, DNA, atom, molekül, ev, ağaç, küp, küre, şema ve grafik."
        const val NO_VIDEO_MODEL = "Video yapmak için video modeli gerekiyor efendim: Stüdyo → Resim bölümündeki \"Video modelini indir\" düğmesine basın (yaklaşık 4,6 GB). İndirildikten sonra \"koşan bir at videosu yap\" demeniz yeter."
        const val DEFAULT_VIDEO_SECONDS = 2
        const val NO_PICTURE = "Bu görseli açamadım ya da içinde 3D'ye çevrilecek bir şey bulamadım. Beyaz kâğıda koyu kalemle çizip, gölgesiz ve yukarıdan çekilmiş bir fotoğraf deneyebilir misiniz?"
        private val CONFIG = GenerationConfig(maxTokens = 1800, temperature = 0.4f)
        private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

        @OptIn(ExperimentalTime::class)
        private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        /** The model's answer → a safe scene and the sentence it said; null when there is no usable JSON. */
        fun parse(text: String, request: String): Pair<StudioScene, String>? {
            val a = text.indexOf('{')
            val b = text.lastIndexOf('}')
            if (a < 0 || b <= a) return null
            val body = text.substring(a, b + 1)
            val obj = runCatching { lenient.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
            val said = obj["say"]?.jsonPrimitive?.contentOrNull?.take(200)
            var scene = StudioScene.fromJson(body) ?: return null
            if (scene.objects.isEmpty() && scene.nodes.isEmpty() && scene.bars.isEmpty()) return null
            // Numbers in a chart must come from the request (section 5.4); others are marked.
            if (scene.bars.isNotEmpty()) {
                val bars = scene.bars.map { bar -> bar.copy(verified = numberIn(request, bar)) }
                scene = scene.copy(bars = bars, source = if (bars.all { it.verified }) "sizin sayılarınız" else "kaynak yok · doğrulanmadı")
            }
            return scene to (said ?: "Çizdim efendim.")
        }

        private fun numberIn(request: String, bar: StudioScene.Bar): Boolean {
            val t = bar.text?.trim()
            if (!t.isNullOrEmpty() && request.contains(t)) return true
            val v = bar.value
            val plain = if (v == kotlin.math.floor(v)) v.toLong().toString() else v.toString()
            return Regex("(?<![\\d.,])" + Regex.escape(plain) + "(?![\\d])").containsMatchIn(request) ||
                Regex("(?<![\\d.,])" + Regex.escape(plain.replace('.', ',')) + "(?![\\d])").containsMatchIn(request)
        }

        val SYSTEM = """
Sen Rick'in Stüdyo'susun: istenen şeyi çizilecek bir sahne olarak tarif edersin. Kod YAZMA. Yalnızca TEK bir JSON nesnesi ver, başka hiçbir şey yazma.
Şema:
{"say":"Türkçe tek kısa cümle","title":"...","mode":"3d|diagram|chart","light":"space|studio|day","camera":[x,y,z],
 "objects":[{"id":"...","shape":"...","pos":[x,y,z],"size":[...],"rot":[derece,derece,derece],"color":"#RRGGBB","glow":0-1,"label":"...","group":"Katman adı","orbit":derece/sn,"turn":derece/sn,"to":[x,y,z],"flat":true|false}],
 "nodes":[{"id":"...","text":"...","x":0-100,"y":0-100}],"edges":[{"from":"id","to":"id","text":"..."}],
 "bars":[{"label":"...","value":sayı,"text":"sayının yazılışı"}],"unit":"..."}
Şekiller ve size: sphere [yarıçap], box [en,boy,derinlik], cylinder/cone/pyramid/capsule [yarıçap,yükseklik], torus [yarıçap,kalınlık], ring [dış,iç], tube [yarıçap] (pos'tan to'ya), line (pos'tan to'ya), circle [yarıçap] (yatay çember), text [yükseklik] (label yazısı), plane [kenar], gem [yarıçap], stars [adet,yayılım].
Kurallar: 1 birim yaklaşık 1 metre; zemin y=0; her şey -10..10 arasında. En fazla 150 nesne. Etiketler ve katman adları Türkçe. Gerçekçi renkler kullan. Bilmediğin sayı UYDURMA: grafikte yalnızca kullanıcının verdiği sayılar olur. Şema için mode "diagram", grafik için "chart".
Örnek (masa): {"say":"Ahşap bir masa çizdim.","title":"Masa","light":"studio","objects":[{"id":"ust","shape":"box","pos":[0,0.75,0],"size":[1.6,0.06,0.9],"color":"#8B5A3C","group":"Masa"},{"id":"ayak1","shape":"box","pos":[0.72,0.36,0.38],"size":[0.06,0.72,0.06],"color":"#6B4A2F","group":"Masa"},{"id":"ayak2","shape":"box","pos":[-0.72,0.36,0.38],"size":[0.06,0.72,0.06],"color":"#6B4A2F","group":"Masa"},{"id":"ayak3","shape":"box","pos":[0.72,0.36,-0.38],"size":[0.06,0.72,0.06],"color":"#6B4A2F","group":"Masa"},{"id":"ayak4","shape":"box","pos":[-0.72,0.36,-0.38],"size":[0.06,0.72,0.06],"color":"#6B4A2F","group":"Masa"}]}
""".trim()
    }
}

/** Whether a request is for a video (D76): named as one, or "başka bir tane" with a clip on the canvas. */
internal object VideoWordsGate {
    fun wants(norm: String, current: StudioScene?): Boolean =
        io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoWords.asksVideo(norm) ||
            (current?.mode == StudioScene.MODE_VIDEO && PictureWords.again(norm))
}

/** Which way a request goes when the picture model is installed (D69). */
object PictureWords {
    /** Ready drawings that look like toys next to a real picture: the picture model draws these instead. */
    val TOY_TEMPLATES = setOf("Ev", "Ağaç")

    fun asks3d(norm: String): Boolean {
        val n = " $norm "
        return listOf(" 3d", " 3 d ", "uc boyut", "3 boyut", " modelini", " maket", " dondur", " sahne").any { n.contains(it) }
    }

    fun asksPicture(norm: String): Boolean {
        val n = " $norm "
        return listOf(" resim", " resmi", " gorsel", " fotograf", " tablo", " yagli boya", "suluboya", "karakalem", " portre", " manzara", " poster", " illustrasyon").any { n.contains(it) }
    }

    /** "başka bir tane", "yeniden çiz": the same request, new noise; "başka bir köpek çiz" is a new request. */
    fun again(norm: String): Boolean {
        val words = norm.split(' ').filter { it.isNotBlank() }
        if (words.none { it in AGAIN }) return false
        return words.all { it in AGAIN || it in FILLER || it.startsWith("ciz") || it.startsWith("yap") }
    }

    private val AGAIN = setOf("baska", "yeniden", "tekrar", "farkli", "degisik", "yenisini", "yenisi")
    private val FILLER = setOf("bir", "tane", "daha", "olsun", "lutfen", "bana", "sunu", "bunu", "onu", "simdi", "hadi", "efendim", "rick")

    /** A fresh request ("bir kedi çiz") rather than a change of the picture on the canvas. */
    fun asksNew(norm: String): Boolean {
        val n = " $norm "
        return listOf(" ciz", " olustur", " uret").any { n.contains(it) } && !n.contains(" yeniden ciz") && !n.contains(" tekrar ciz")
    }
}

/** Quick changes to what is on the canvas, understood without the language model (D61). */
object StudioEdits {
    data class Edited(val scene: StudioScene, val said: String)

    private val allWords = setOf("hepsi", "hepsini", "tumu", "tumunu", "hersey", "herseyi", "tamamini")
    private val verbs = setOf("yap", "olsun", "boya", "ekle", "koy", "sil", "kaldir", "cikar", "buyut", "kucult", "dondur", "durdur", "cevir", "goster", "gizle", "rengini", "renkli", "rengi", "bir", "biraz", "daha", "ve", "de", "da", "tane", "olarak", "lutfen", "simdi")

    fun apply(s: StudioScene, request: String): Edited? {
        val n = " ${Turkish.normalize(request)} "
        fun has(vararg k: String) = k.any { n.contains(it) }
        if (s.title == "Güneş sistemi" && has("olcekli")) return StudioTemplates.solar(scaled = !has("olceksiz", "olcekli olmasin")).let { Edited(it.scene, it.said) }
        // Labels.
        if (has("etiket", "isim", "yazi")) {
            if (has("gizle", "kaldir", "kapat", "sil")) return Edited(s.copy(labels = false), "Etiketleri gizledim.")
            if (has("goster", " ac", "ekle")) return Edited(s.copy(labels = true), "Etiketleri gösteriyorum.")
        }
        // An explicit period takes priority over the normal "döndür" speed.
        if (s.mode == StudioScene.MODE_3D && has(" dondur", " tur at")) {
            val period = Regex("""(?:^| )(\d{1,4}) (?:sn|saniye|saniyede|saniyelik|saniyede bir)(?: |$)""").find(n)
            if (period != null) {
                val seconds = period.groupValues[1].toInt()
                if (seconds !in 6..120) return Edited(s, "Bir tur için 6 ile 120 saniye arasında süre verin.")
                return Edited(s.copy(animate = true, spin = 60.0 / seconds), "Bir tur $seconds saniye.")
            }
        }
        // Motion.
        if (has(" durdur", " dur ", "sabitle", "hareketi kes")) return Edited(s.copy(animate = false, spin = if (s.packagePrint == null) 0.0 else s.spin), "Durdurdum.")
        if (has("canlandir", "hareket ettir", "oynat")) return Edited(s.copy(animate = true), "Hareketlendirdim.")
        if (has(" dondur", "etrafinda don", "yavasca don") && Colors.find(n.trim()) == null) return Edited(s.copy(animate = true, spin = if (has("hizli")) 8.0 else 3.0), "Döndürüyorum.")
        // Light.
        if (has("gece yap", "karanlik yap")) return Edited(s.copy(light = if (s.light == "space") "space" else "night", bg = null), "Geceye çevirdim.")
        if (has("gunduz yap", "aydinlik yap")) return Edited(s.copy(light = "day", bg = null), "Gündüze çevirdim.")
        if (has("arka plan", "arkaplan")) Colors.find(n.trim())?.let { c -> return Edited(s.copy(bg = c), "Arka planı değiştirdim.") }

        val targets = targets(s, n)
        val everything = allWords.any { n.contains(" $it ") }
        val chosen = when {
            everything -> s.objects.filter { it.group != "Zemin" && it.shape !in setOf("stars", "circle", "plane", "text") }
            targets.isNotEmpty() -> targets
            else -> emptyList()
        }
        // Remove.
        if (has(" sil", "kaldir", " cikar", "yok et") && chosen.isNotEmpty()) {
            val ids = chosen.map { it.id }.toSet()
            return Edited(s.copy(objects = s.objects.filterNot { it.id in ids }), "Kaldırdım: ${what(chosen)}.")
        }
        // Add.
        if (has(" ekle", " koy", "olsun")) add(s, n)?.let { return it }
        // Colour.
        val color = Colors.find(n.trim())
        if (color != null && chosen.isNotEmpty() && has(" yap", "olsun", "boya", "renk", "cevir")) {
            val ids = chosen.map { it.id }.toSet()
            return Edited(s.copy(objects = s.objects.map { if (it.id in ids) it.copy(color = color) else it }), "Boyadım: ${what(chosen)}.")
        }
        // Size.
        val grow = has("buyut", "buyuk yap", "buyusun", "daha buyuk")
        val shrink = has("kucult", "kucuk yap", "daha kucuk")
        if ((grow || shrink) && chosen.isNotEmpty()) {
            val f = if (grow) 1.5 else 1 / 1.5
            val ids = chosen.map { it.id }.toSet()
            return Edited(s.copy(objects = s.objects.map { if (it.id in ids) it.copy(size = it.size.map { v -> v * f }) else it }), if (grow) "Büyüttüm: ${what(chosen)}." else "Küçülttüm: ${what(chosen)}.")
        }
        return null
    }

    /** "Mars", "Mars, Venüs" or "12 nesne": what an edit touched, for "Boyadım: …". */
    private fun what(objs: List<Obj>): String {
        val names = objs.map { it.label ?: it.group ?: it.id }.distinct()
        return if (names.size <= 3) names.joinToString(", ") else "${objs.size} nesne"
    }

    /** The objects the request names ("Mars'ı", "çatıyı", "pencereleri", "küpü"). */
    internal fun targets(s: StudioScene, n: String): List<Obj> {
        val words = n.trim().split(' ').filter { it.length >= 3 && it !in verbs && Colors.find(it) == null }
        if (words.isEmpty()) return emptyList()
        val found = LinkedHashSet<Obj>()
        for (w in words) {
            val shape = StudioTemplates.shapeIn(w)
            for (o in s.objects) {
                val names = listOfNotNull(o.label, o.id, o.group).flatMap { Turkish.normalize(it).split(' ', '-') }.filter { it.length >= 3 }
                if (names.any { close(w, it) } || (shape != null && o.shape == shape && o.group != "Zemin")) found += o
            }
        }
        // A named object wins over its whole layer: "Mars'ı" is the planet, not every planet.
        val exact = found.filter { o -> listOfNotNull(o.label, o.id).flatMap { Turkish.normalize(it).split(' ', '-') }.any { nm -> words.any { close(it, nm) } } }
        return if (exact.isNotEmpty()) exact else found.toList()
    }

    /** "marsi" ~ "mars", "catiyi" ~ "cati", "pencereleri" ~ "pencere1". */
    private fun close(word: String, name: String): Boolean {
        val bare = name.trimEnd { it.isDigit() }
        if (bare.length < 3) return false
        var i = 0
        while (i < word.length && i < bare.length && word[i] == bare[i]) i++
        return i >= maxOf(3, bare.length - 1) && word.length - i <= 5
    }

    private fun add(s: StudioScene, n: String): Edited? {
        val maxX = s.objects.filter { it.shape !in setOf("stars", "circle", "plane", "text") }.maxOfOrNull { it.pos[0] + (it.size.firstOrNull() ?: 1.0) } ?: 0.0
        val color = Colors.find(n.trim())
        if (n.contains("havuz")) {
            val pool = Obj("havuz", "box", listOf(-2.8, 0.03, 2.6), listOf(2.0, 0.08, 1.4), color = color ?: "#38B6FF", glow = 0.25, group = "Bahçe", label = null)
            return Edited(s.copy(objects = s.objects + pool), "Bahçeye bir havuz ekledim.")
        }
        if (n.contains(" agac")) {
            val trees = StudioTemplates.tree().scene.objects.filter { it.group == "Ağaçlar" }.map { it.copy(id = "yeni-" + it.id, pos = listOf(it.pos[0] + maxX + 1.5, it.pos[1] * 0.7, it.pos[2]), size = it.size.map { v -> v * 0.7 }) }
            return Edited(s.copy(objects = s.objects + trees), "Bir ağaç ekledim.")
        }
        val shape = StudioTemplates.shapeIn(n) ?: return null
        val count = Regex(" (\\d{1,2}) ").find(n)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
        val y = if (s.light == "space") 0.0 else 0.9 // night scenes stand on their ground too
        val added = (0 until count).map { i -> Obj("yeni-$shape-${s.objects.size + i}", shape, listOf(maxX + 1.6 + i * 2.0, y, 0.0), StudioTemplates.sizeOf(shape), color = color ?: "#38D6FF", group = "Eklenenler", metal = 0.2) }
        return Edited(s.copy(objects = s.objects + added), if (count > 1) "$count nesne ekledim." else "Ekledim.")
    }
}
