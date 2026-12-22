package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineNews
import io.github.ahmetdurmus1218.jarvis.core.assistant.Translate
import io.github.ahmetdurmus1218.jarvis.core.briefing.Briefing
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask.Draft
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainCommand
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainCommands
import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Commands as they are typed (1.26.11): with "Rick," before, "lütfen" after, and one slip of the finger. */
class TypedCommandTest {
    private fun route(t: String) = QuickCommandRouter.route(t)

    @Test
    fun nameAndPolitenessDoNotChangeTheCommand() {
        val commands = listOf(
            "saat kaç", "12 çarpı 7", "5 km kaç metre", "100 bölü 4 kaç eder", "feneri aç", "salon ışığını aç", "spotify aç",
            "5 dakikalık zamanlayıcı kur", "sabah 7'ye alarm kur", "müziği durdur", "Bugün günlerden ne", "Ahmet'i ara",
        )
        for (c in commands) {
            val plain = assertNotNull(route(c), c)
            for (f in listOf("$c lütfen", "$c, lütfen", "Rick, $c", "Rick $c", "hey Rick $c", "lütfen $c", "Rick, lütfen $c", "Rick, $c lütfen!", "$c Rick")) {
                assertEquals(plain.toString().lowercase(), route(f).toString().lowercase(), f)
            }
        }
    }

    @Test
    fun aMessageDoesNotSwallowThePoliteness() {
        val geliyorum = Draft(false, "Ahmet'e", "geliyorum")
        for (t in listOf("Ahmet'e geliyorum diye mesaj at", "Ahmet'e geliyorum diye mesaj at lütfen", "Rick, Ahmet'e geliyorum diye mesaj at", "Rick, Ahmet'e geliyorum diye mesaj at lütfen.")) {
            assertEquals(geliyorum, PhoneTask.parse(t), t)
        }
        assertEquals(Draft(false, "Ahmet'e", "çabuk gel lütfen"), PhoneTask.parse("Ahmet'e mesaj at: çabuk gel lütfen"), "his own words stay")
        assertEquals(Draft(false, "Ahmet'e", "beni ara lütfen"), PhoneTask.parse("Ahmet'e beni ara lütfen diye mesaj at"))
    }

    @Test
    fun whatsAppWithoutDiyeKeepsItsWords() {
        val want = Draft(false, "Ahmet'e", "geliyorum", whatsApp = true)
        for (t in listOf("WhatsApp'tan Ahmet'e geliyorum yaz", "Rick, WhatsApp'tan Ahmet'e geliyorum yaz", "WhatsApp'tan Ahmet'e geliyorum yaz lütfen", "whatsapptan Ahmet'e geliyorum gönder")) {
            assertEquals(want, PhoneTask.parse(t), t)
        }
        assertEquals(Draft(false, "Ali Kaya'ya", "yarın saat üçte buluşalım", whatsApp = true), PhoneTask.parse("WhatsApp'tan Ali Kaya'ya yarın saat üçte buluşalım yaz"))
        assertEquals(Draft(false, "anneme", "geç kalacağım", whatsApp = true), PhoneTask.parse("whatsapptan anneme geç kalacağım yaz"))
        // Nothing to write was said: the phone asks for it.
        for (t in listOf("WhatsApp'tan Ahmet'e yaz", "WhatsApp'tan Ahmet'e mesaj yaz", "WhatsApp'tan Ahmet'e bir mesaj yaz")) {
            assertEquals("", assertIs<Draft>(PhoneTask.parse(t), t).body, t)
        }
        assertNull(assertIs<Draft>(PhoneTask.parse("WhatsApp'tan akşama geliyorum yaz")).target, "a time is nobody's name")
    }

    @Test
    fun oneSlipIsUnderstood() {
        for (t in listOf("sat kaç", "saaat kaç", "saatkaç", "saat kç", "Sat kaç?", "sata kaç", "Rick, sat kaç")) assertEquals(QuickCommand.TimeNow, route(t), t)
        assertEquals(QuickCommand.Device(DeviceAction.Torch(true)), route("fenri aç"))
        assertEquals(QuickCommand.Device(DeviceAction.Torch(false)), route("fenei kapat"))
        assertEquals(QuickCommand.DateToday, route("bugün günlrden ne"))
    }

    @Test
    fun aSlipNeverTurnsIntoAnotherCommand() {
        for (t in listOf("hat kaç", "saat kaçta kalkar", "kat kaç", "kaç saat", "satın alınan kaç")) assertFalse(route(t) == QuickCommand.TimeNow, t)
        assertTrue(Addressed.oneSlip("sat", "saat") && Addressed.oneSlip("asat", "saat") && Addressed.oneSlip("sast", "saat"))
        assertFalse(Addressed.oneSlip("saat", "saat") || Addressed.oneSlip("st", "saat") || Addressed.oneSlip("kart", "saat"))
        assertEquals(QuickCommand.OpenApp("spotify"), route("spotify aç"))
    }

    @Test
    fun aReminderKeepsWhatItIsAbout() {
        fun timer(t: String) = assertIs<QuickCommand.StartTimer>(route(t), t)
        assertEquals(QuickCommand.StartTimer(600, "çayı kapat"), timer("10 dk sonra hatırlat çayı kapat"))
        assertEquals(QuickCommand.StartTimer(600, "çayı kapatmayı"), timer("10 dakika sonra bana çayı kapatmayı hatırlat"))
        assertEquals(QuickCommand.StartTimer(4200, "5 ekmek almayı"), timer("Rick, 1 saat 10 dakika sonra 5 ekmek almayı hatırlat lütfen"))
        assertEquals(QuickCommand.StartTimer(600, "çamaşırları"), timer("çamaşırları on dakika sonra hatırlat"))
        for (t in listOf("1 saat 10 dakika sonra hatırlat", "10 dakika sonra bana hatırlat", "5 dakikalık zamanlayıcı kur", "20 dakika sonra haber ver")) assertNull(timer(t).label, t)
        assertEquals(PhoneTask.Timer(600, "çayı kapat"), PhoneTask.parse("10 dk sonra hatırlat çayı kapat"))
    }

    @Test
    fun theOtherCommandsTakeNameAndPolitenessToo() {
        fun forms(c: String) = listOf(c, "$c lütfen", "Rick, $c", "Rick $c", "hey Rick, $c lütfen", "$c.")
        for (f in forms("en güçlü beyne geç")) assertEquals<Any?>(BrainCommand.Top, BrainCommands.parse(f), f)
        for (f in forms("kendini zorla")) assertEquals<Any?>(BrainCommand.Retry, BrainCommands.parse(f), f)
        for (f in forms("PC ile eşitle")) assertEquals<Any?>(LinkCommand.Sync, LinkCommand.parse(f), f)
        for (f in forms("brifing ver")) assertTrue(Briefing.matches(f), f)
        for (f in forms("neler oluyor")) assertTrue(OnlineNews.matches(f), f)
        assertEquals<Any?>(LinkCommand.Ask("Ankara nedir"), LinkCommand.parse("Rick, PC'ye sor: Ankara nedir"))
    }

    @Test
    fun translationsAsTyped() {
        val german = Translate.Ask("iyi geceler", "Almanca")
        for (t in listOf("Almancaya çevir: iyi geceler", "almancaya cevir: iyi geceler", "Rick, Almancaya çevir: iyi geceler", "iyi geceler almancaya çevir lütfen", "iyi geceler almancaya cevir")) {
            assertEquals(german, Translate.parse(t), t)
        }
        for (t in listOf("Fransızcaya çevir", "fransizcaya cevir", "Fransızcaya çevir.", "Fransızcaya çevir lütfen", "Rick, bunu Fransızcaya çevir", "bunu fransizcaya cevir lutfen")) {
            assertEquals(Translate.Ask(null, "Fransızca"), Translate.parse(t), t)
        }
        assertEquals(Translate.Ask("gel lütfen", "İngilizce"), Translate.parse("İngilizceye çevir: gel lütfen"))
        assertEquals(Translate.Ask("Şimdi Çıkıyorum", "İngilizce"), Translate.parse("Şimdi Çıkıyorum ingilizceye cevir"), "the text keeps its own letters")
    }

    @Test
    fun theDotAfterTheVerbDoesNotLoseTheName() {
        assertEquals(Draft(false, "Annem'e", "", whatsApp = true), PhoneTask.parse("Annem'e WhatsApp mesajı at."))
        assertEquals("Ayşe'ye", assertIs<Draft>(PhoneTask.parse("Gmail'den Ayşe'ye mail gönder!")).target)
        assertEquals(route("annemin numarası ne").toString().lowercase(), route("ANNEMİN NUMARASI NE").toString().replace("ANNEM", "annem").replace("İN", "in").lowercase())
    }

    @Test
    fun theLinesOfATextStayLines() {
        val two = "birinci satır\nikinci satır lütfen"
        assertEquals(two, Addressed.withoutCall("Rick, $two"))
        assertEquals("birinci satır\nikinci satır", Addressed.command(two))
        for (t in listOf("Ahmet'e mesaj at: $two", "WhatsApp'tan Ahmet'e mesaj gönder: $two", "mail yaz: $two", "Almancaya çevir: $two", "çevir: $two", "not al: $two")) {
            val said = listOf(route(t), PhoneTask.parse(t), Translate.parse(t)).joinToString()
            assertTrue("satır ikinci" !in said, "the line break is lost: $said")
        }
    }
}
