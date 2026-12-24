package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/**
 * "talk": everyday talk with the real brain, answers to be read by a person (the user found them canned).
 * Every list is one conversation; Rick keeps what was said before in it.
 */
class MeasureTalkTest {
    private val talks = listOf(
        listOf("bugün çok yoruldum ya", "iş yerinde müdür bana bağırdı", "sence ne yapmalıyım"),
        listOf("canım sıkılıyor", "film izlesem mi", "bilim kurgu severim"),
        listOf("sence uzaylılar var mı", "peki neden bizimle iletişime geçmediler"),
        listOf("evden çalışmak mı ofiste çalışmak mı daha iyi", "ben evden çalışıyorum ama odaklanamıyorum"),
        listOf("araba almak istiyorum 800 bin liram var", "ikinci el mi sıfır mı"),
        listOf("kız arkadaşım bana küstü", "doğum gününü unuttum", "ona ne yazayım"),
        listOf("bana kendinden bahset", "neler yapabiliyorsun", "peki sen insan mısın"),
        listOf("telefonum çok ısınıyor", "oyun oynarken oluyor"),
        listOf("yarın iş görüşmem var çok heyecanlıyım", "kendimden bahsedin derlerse ne diyeyim"),
        listOf("İngilizce öğrenmek istiyorum nereden başlayayım", "günde yarım saatim var"),
        listOf("tavuklu bir şey yapacağım evde pirinç ve domates var", "fırınım yok"),
        listOf("hayatın anlamı ne", "çok klasik cevap verdin"),
        listOf("yazılım öğrenmeye değer mi yapay zeka varken"),
        listOf("bitcoin alayım mı"),
        listOf("Galatasaray mı Fenerbahçe mi"),
        listOf("spora başlamak istiyorum ama üşeniyorum"),
    )

    @Test
    fun talk() = runBlocking {
        assumeTrue(Measuring.wants("talk"))
        val engine = Measuring.engine()
        try {
            for (t in Measuring.share(talks)) {
                val memory = InMemoryMemoryStore(System::currentTimeMillis)
                val rick = Assistant(engine, DefaultTools.create(memory), memory, browserOffer = { true }, generalKnowledge = { true }, kompi = Measuring.env("RICK_KOMPI")?.let { RickKompi() })
                val past = ArrayList<Assistant.PastTurn>()
                Measuring.note("=".repeat(20))
                for (q in t) {
                    var said = emptyList<String>(); var detail: String? = null; var kind = "timeout"
                    val t0 = System.currentTimeMillis()
                    withTimeoutOrNull(5 * 60_000L) {
                        rick.ask(q, rick.historyOf(past)).collect { e ->
                            when (e) {
                                is AssistantEvent.Completed -> { kind = "answer"; said = e.reply.scenes.map { s -> s.sahne.ses + (s.sahne.gorsel?.let { g -> " [" + listOfNotNull(g.tip, g.baslik, g.deger, g.ogeler?.joinToString("|")).joinToString(" ") + "]" } ?: "") + if (s.kaynakYok) " (kaynaksız)" else "" }; detail = e.reply.detay; past += Assistant.PastTurn(q, e.reply.scenes.map { it.sahne.ses }, e.reply.detay) }
                                is AssistantEvent.Quick -> { kind = "quick"; said = listOf(e.scene.sahne.ses) }
                                is AssistantEvent.Offered -> { kind = "offer"; said = listOf(e.scene.sahne.ses) }
                                is AssistantEvent.Failed -> { kind = "failed"; said = listOf(e.message) }
                                else -> Unit
                            }
                        }
                    }
                    Measuring.note("SORU: $q\n  [$kind ${(System.currentTimeMillis() - t0) / 1000} sn]" + said.joinToString("") { "\n  > $it" } + (detail?.let { "\n  DETAY: $it" } ?: ""))
                }
            }
        } finally {
            engine.close()
        }
    }
}
