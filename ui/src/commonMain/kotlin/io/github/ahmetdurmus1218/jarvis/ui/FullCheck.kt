package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.*
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import kotlinx.coroutines.*
import kotlin.time.TimeSource

/** One foreground run. Only fixed, isolated test conversations ever reach the engines. */
internal class FullCheck(private val g: AppGraph, private val c: JarvisController, private val progress: (String) -> Unit) {
    companion object {
        const val FILE = "rick-full-v1.txt"
        const val EXPORT = "Rick-tam-rapor.txt"
        fun limit(load: DeviceLoad, battery: Int?): String? = when {
            load.pressure -> "RAM baskısı"
            (load.heat ?: 0) >= 3 -> "Android ısı uyarısı"
            (load.batteryC ?: 0.0) >= 40.0 -> "pil sıcaklığı 40 °C veya üstü"
            !load.charging && battery != null && battery <= 15 -> "pil %15 veya altında"
            else -> null
        }
        fun p95(gaps: List<Long>) = gaps.sorted().getOrNull((gaps.size * 95 + 99) / 100 - 1)
        fun rate(chars: Int, ms: Long): String =
            if (ms <= 0 || chars <= 0) "?" else ((chars * 10000L / ms) / 10.0).toString()
    }

    private class Stop(val why: String) : Exception()
    private data class Trial(val threads: Int, val ahead: Boolean = true, val mib: Int = 0)
    private val phone = g.bridge
    private val b = g.brains
    private val start = TimeSource.Monotonic.markNow()
    private val log = StringBuilder()
    private val missed = mutableSetOf<String>()
    private var step = "hazırlık"
    private var selected: String? = null
    private var seq = 0
    private var completed = 0
    private var errors = 0
    private var minFree = Long.MAX_VALUE
    private var maxHeat = -1
    private var maxC = -1.0
    private var peakHeap = -1L
    private var lastSave = 0L
    private fun elapsed() = start.elapsedNow().inWholeMilliseconds
    private fun save(state: String = "YARIM · son adım $step") {
        val result = "\nSON durum=$state süreMs=${elapsed()} başlatılan=$seq tamamlanan=$completed hata=$errors" +
            " minRAM_MiB=${minFree.takeUnless { it == Long.MAX_VALUE } ?: "?"} maxIsı=${maxHeat.takeIf { it >= 0 } ?: "?"}" +
            " maxPilC=${maxC.takeIf { it >= 0 } ?: "?"} maxUygulamaHeapMiB=${peakHeap.takeIf { it >= 0 } ?: "?"}\n"
        g.files.write(FILE, log.toString() + result)
        lastSave = elapsed()
    }

    private fun sample(tag: String, check: Boolean = true) {
        val d = phone.deviceLoad()
        val bat = phone.batteryPercent()
        val heap = phone.memoryUsedMb()
        d.freeMb?.let { minFree = minOf(minFree, it) }
        d.heat?.let { maxHeat = maxOf(maxHeat, it) }
        d.batteryC?.let { maxC = maxOf(maxC, it) }
        heap?.let { peakHeap = maxOf(peakHeap, it) }
        log.appendLine("S ${elapsed()} $tag ramMiB=${d.freeMb ?: "?"} heapMiB=${heap ?: "?"} basınç=${d.pressure} " +
            "ısı=${d.heat ?: "?"} pilC=${d.batteryC ?: "?"} pil%=${bat ?: "?"} şarj=${d.charging} µAh=${phone.chargeMicroAh() ?: "?"}")
        if (!check) return
        limit(d, bat)?.let { throw Stop(it) }
        if (c.mode.value != CoreMode.IDLE || c.studio?.busy?.value == true || c.workshop?.busy?.value == true ||
            b.forced != selected) throw Stop("Rick başka işe geçti")
        if (elapsed() - lastSave >= 10000) save()
    }

    private suspend fun ask(m: LockedItem, name: String, q: String, cap: Int = 32, expect: String? = null,
                            past: List<ChatMessage> = emptyList(), trial: Trial? = null): String? {
        if (m.id in missed) return null
        sample("önce")
        val change = selected != m.id
        step = "${BrainLadder.shortName(m)} · $name"
        progress("$step · ${elapsed() / 60000} dk")
        log.appendLine("TEST ${++seq} t=${elapsed()} id=${m.id} ad=$name geçiş=$change sınır=$cap geçmiş=${past.size} hedef=${expect ?: "-"} ayar=${trial ?: "normal"}")
        log.appendLine("Soru " + q.replace("\n", "\\n"))
        save()
        selected = m.id
        b.forced = m.id
        val startMs = elapsed()
        var first: Long? = null
        var firstChars = 0
        var last = 0L
        val gaps = mutableListOf<Long>()
        val answer = StringBuilder()
        var e: LlmEngine? = null
        try {
            val engine = withContext(Dispatchers.Default) { g.engine.current }
            e = engine
            val pick = elapsed() - startMs
            if (engine.brainId != m.id) return fail(m, "açılamadı seçilen=${engine.brainId}")
            val ok = withTimeoutOrNull(180000L) {
                if (trial != null && !engine.probeExpert(trial.threads, trial.ahead, trial.mib)) return@withTimeoutOrNull false
                val messages = past + ChatMessage(Role.USER, q)
                engine.stream(messages, GenerationConfig(maxTokens = cap, temperature = 0f, thinkBudget = 0)).collect { delta ->
                    if (delta.isNotEmpty()) {
                        val t = elapsed() - startMs
                        if (first != null) gaps += t - last
                        else if (delta.isNotBlank()) { first = t; firstChars = answer.length + delta.length }
                        last = t
                        answer.append(delta)
                    }
                }
                true
            }
            val total = elapsed() - startMs
            val used = engine.brainId
            val backend = engine.backend
            if (ok != true || used != m.id || backend == "yedek model" ||
                m.kind == FileBundle.CHIP_BRAIN && backend != "yapay zekâ çipi" || first == null)
                return fail(m, "süre veya motor ok=$ok gerçek=$used backend=$backend ms=$total karakter=${answer.length}")
            val a = answer.toString()
            val s = engine.stats
            val mark = expect?.let { if (ModelCheck.accepts(a, it)) "DOĞRU" else "YANLIŞ" } ?: "İNCELE"
            val cps = rate(a.length - firstChars, last - (first ?: last))
            log.appendLine("SONUÇ $mark gerçek=$used backend=$backend hızlandırıcı=${engine.speedVariant ?: "-"} geriDönüş=${engine.fallbackReason != null} " +
                "seçimMs=$pick yüklemeMs=${s?.loadMs ?: "?"} ilkMs=$first sonParçaMs=$last toplamMs=$total " +
                "karakter=${a.length} karakterSn=$cps boşlukP95Ms=${p95(gaps) ?: "?"} boşlukMaxMs=${gaps.maxOrNull() ?: "?"} " +
                "tokenSn=${s?.tokensPerSec ?: "?"} çıktıToken=${s?.outputTokens ?: "?"} okunanToken=${s?.inputTokens ?: "?"} " +
                "okumaSn=${s?.readSeconds ?: "?"} bağlam=${s?.reused ?: "?"} korunanToken=${s?.reusedTokens ?: "?"} ${s?.probe.orEmpty()}")
            log.appendLine("Yanıt " + a.take(3000).replace("\r", "").replace("\n", "\\n") + if (a.length > 3000) " [kesildi]" else "")
            completed++
            return a
        } catch (ex: CancellationException) { throw ex }
        catch (ex: Stop) { throw ex }
        catch (ex: Exception) {
            return fail(m, "istisna=${ex::class.simpleName} süreMs=${elapsed() - startMs} ilkMs=$first karakter=${answer.length}")
        } finally {
            if (trial != null) withContext(NonCancellable + Dispatchers.Default) { e?.release() }
            sample("sonra", false)
            save()
        }
    }

    private fun fail(m: LockedItem, reason: String): String? {
        log.appendLine("HATA $reason · bu modelin kalan işlemleri atlandı")
        missed += m.id
        errors++
        return null
    }

    private val longQ = "Bir semt kütüphanesinde kitapların ödünç alınıp iade edilmesini, gecikmeyi ve kayıp kitabı anlat. Türkçe, 100 kelimelik tek bir örnek hikâye yaz."
    private val held = listOf("Televizyonun sesini biraz azalt." to "ses", "Salı sabahı yedide beni uyandır." to "alarm",
        "Ablama gecikeceğimi bildir." to "mesaj", "Babamın numarasını çevir." to "ara")
    private val instruction = "İsteği sınıflandır. Yalnız ses, alarm, mesaj veya ara yaz. "
    private suspend fun suite(m: LockedItem) {
        var correct = 0
        var answered = 0
        for ((i, item) in ModelCheck.quiz.withIndex()) {
            val result = ask(m, "kısa-${i+1}-${item.area}", item.ask + " Yalnız tek kelime veya sayı yaz.", expect = item.expected) ?: break
            if (ModelCheck.accepts(result, item.expected)) correct++
            answered++
        }
        log.appendLine("KISA ${m.id} doğru=$correct yanıt=$answered plan=${ModelCheck.quiz.size}")
        ask(m, "uzun-Türkçe", longQ, 192)
        ask(m, "hesap", "800 liralık ürüne önce yüzde 25 indirim, ardından indirimli fiyata yüzde 10 zam uygulanıyor. Yalnız son fiyatı sayı olarak yaz.", expect = "660")
        ask(m, "mantık", "Üç kişiden Defne sonuncu değil. Bora, Defne'den sonra ve Ece'den önce bitirdi. İkinci kim? Sadece isim.", expect = "bora")
        ask(m, "kod-izleme", "Python çıktısını tek sayı olarak yaz. print(sum(n*n for n in range(6) if n%2))", expect = "35")
        ask(m, "kod-inceleme", "Python'da sırasını bozmadan tekrar eden tam sayıları ayıklayan tek bir fonksiyon ve iki assert yaz. Yalnız kod.", 160)
        val q = "Deneme bileti K739, yolcu Deniz, tarih 17 Mayıs. Bunları aklında tut. Yalnız tamam yaz."
        val a = ask(m, "hafıza-1", q) ?: return
        val h = listOf(ChatMessage(Role.USER, q), ChatMessage(Role.ASSISTANT, a))
        val q2 = "Yalnız yolcu adını yaz."
        val a2 = ask(m, "hafıza-2", q2, expect = "deniz", past = h) ?: return
        ask(m, "hafıza-3", "Yalnız bilet kodunu yaz.", expect = "k739",
            past = h + ChatMessage(Role.USER, q2) + ChatMessage(Role.ASSISTANT, a2))
    }

    private suspend fun pair(small: LockedItem, expert: LockedItem) {
        val query = "14 çarpı 9 kaç? Yalnız sayıyı yaz."
        for (m in listOf(small, expert, small, expert, small)) ask(m, "geçiş", query, expect = "126")
        if (small.id in missed || expert.id in missed) return
        for ((q, label) in held) ask(small, "örneksiz", instruction + q, expect = label)
        val demos = StringBuilder()
        for ((q, label) in listOf("Sesi kıs" to "ses", "Yarın altıda kaldır" to "alarm",
            "Can'a merhaba yaz" to "mesaj", "Ayşe'yi telefonla ara" to "ara")) {
            val a = ask(expert, "öğretmen", instruction + q, expect = label) ?: return
            if (ModelCheck.accepts(a, label)) demos.append("$q -> $label. ")
        }
        if (demos.isNotEmpty()) for ((q, label) in held) ask(small, "doğrulanmış-örnekle", instruction + demos + q, expect = label)
    }

    private suspend fun probes(expert: LockedItem) {
        val fixed = "Bir çay bitkisinin tarladan fincana ulaşmasının tüm aşamalarını sırayla ayrıntılı açıkla."
        for (p in listOf(Trial(4), Trial(2), Trial(3), Trial(6), Trial(4, false),
            Trial(4, mib = 1024), Trial(4, mib = 2048), Trial(4, mib = 4096), Trial(4))) {
            ask(expert, "26B-karşılaştırma", fixed, 96, trial = p)
        }
    }

    private suspend fun exercise(models: List<LockedItem>) {
        val small = models.find { it.group == "llm-android-e4b" }
        val expert = models.find { it.kind == FileBundle.STORAGE_BRAIN }
        val order = (listOfNotNull(small, expert) + models).distinctBy { it.id }
        for (m in order) suite(m)
        if (small != null && expert != null) pair(small, expert) else log.appendLine("ATLA E4B/26B ikilisi yok")
        if (expert != null) probes(expert) else log.appendLine("ATLA 26B yok")
        val m = listOfNotNull(expert, small).firstOrNull { it.id !in missed } ?: return
        val begin = elapsed()
        var n = 0
        while (elapsed() - begin < 600000 && m.id !in missed) {
            ask(m, "dayanıklılık-${++n}", longQ, 192)
            delay(1500)
        }
        log.appendLine("DAYANIKLILIK id=${m.id} süreMs=${elapsed()-begin} tur=$n")
    }

    suspend fun run(): String {
        val models = b.allBrains().filter(b::isInstalled)
        if (models.isEmpty()) return "Kurulu uyumlu model bulunamadı."
        if (b.forced != null || c.mode.value != CoreMode.IDLE) return "Rick meşgul."
        val settings = g.settings.state.value
        log.appendLine("Rick ${phone.appVersion} · TAM TEST 1 · ${phone.diagnosticDevice()}")
        log.appendLine("Sadece test soruları ve çıktıları. Kod çalıştırılmaz. ? = ölçülemedi. S = başlangıçtan itibaren ms. RAM = kullanılabilir, heap = ana uygulama, ısı = Android 0–6, pilC = batarya. µAh cihaz sayacı.")
        log.appendLine("Süreler iç içedir. İlk ve toplam seçim dahil. Token bilgisi motordan. Denemelerde 8 uzman sabit, hintMiB = yinelenen ön okuma isteklerini azaltan pencere, RAM rezervasyonu yok. İNCELE otomatik puanlanmaz.")
        log.appendLine("otomatik=${b.auto} seçilen=${b.userChoice()} düzey=${b.level} günlük=${settings.dailyPair} otomatik26=${settings.autoExpert} uyarlama=${settings.adaptiveIdle} şarjAyarı=${settings.tuneOnCharge} geniş=${settings.wideContext}")
        log.appendLine("Profil " + (DeviceProfile.decode(g.files.read(DeviceProfile.FILE))?.describe() ?: "yok"))
        log.appendLine("Önceki gerçek sohbetlerin zamanları (metin yok)\n" + g.assistant.speed.summary().ifEmpty { "ölçüm yok" })
        g.assistant.speed.recent().forEach { log.appendLine(it.copy(fallback = null).line()) }
        b.allBrains().forEach { log.appendLine("MODEL ${it.id} boyut=${it.size} kurulu=${it in models}") }
        var end = "KESİLDİ · $step"
        try {
            phone.keepScreenOn(true)
            save()
            coroutineScope {
                val watch = launch { while (true) { delay(2000); sample("ara") } }
                try { exercise(models) } finally { watch.cancel() }
            }
            end = if (errors == 0) "TAMAM" else "EKSİK · $errors model hatası"
        } catch (s: Stop) { end = "DURDU · ${s.why}" }
        catch (ex: CancellationException) { end = "İPTAL · $step"; throw ex }
        catch (ex: Exception) { end = "KESİLDİ · $step · ${ex::class.simpleName}" }
        finally {
            if (selected != null && b.forced == selected) {
                b.forced = null
                c.switchBrainNow()
            }
            phone.keepScreenOn(false)
            sample("bitiş", false)
            save(end)
        }
        return end
    }
}
