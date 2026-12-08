package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.kompi.Anla
import io.github.ahmetdurmus1218.jarvis.core.kompi.Dogaclama
import io.github.ahmetdurmus1218.jarvis.core.kompi.HoloMemory
import io.github.ahmetdurmus1218.jarvis.core.kompi.Intent
import io.github.ahmetdurmus1218.jarvis.core.kompi.Kompi
import io.github.ahmetdurmus1218.jarvis.core.kompi.Mood
import io.github.ahmetdurmus1218.jarvis.core.kompi.ReplyKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The fixed-size holographic memory: the "non-growing database" of docs/research/COMPISHCO.md. */
class HoloMemoryTest {
    private val people = (0 until 40).map { "kisi$it" }
    private val things = (0 until 40).map { "sey$it" }

    @Test
    fun recallsWhatWasStored() {
        val m = HoloMemory()
        m.store("anne", "sever", "cay")
        m.store("baba", "yasa", "istanbul")
        val cands = listOf("cay", "kahve", "istanbul", "ankara")
        assertEquals("cay", m.recallObject("anne", "sever", cands)?.word)
        assertEquals("istanbul", m.recallObject("baba", "yasa", cands)?.word)
        // Reverse question: "who likes tea?"
        assertEquals("anne", m.recallSubject("sever", "cay", listOf("anne", "baba"))?.word)
    }

    @Test
    fun doesNotInventFacts() {
        val m = HoloMemory()
        for (i in 0 until 40) m.store(people[i], "sever", things[i])
        assertNull(m.recallObject("yabanci", "sever", things))
        assertNull(m.recallObject("kisi1", "yasa", things))
    }

    @Test
    fun sizeNeverGrows() {
        val m = HoloMemory()
        val empty = m.snapshot().size
        for (i in 0 until 300) m.store("s$i", "r${i % 5}", "o$i")
        assertEquals(empty, m.snapshot().size)
        assertEquals(m.sizeBytes, empty)
        assertTrue(empty < 300 * 1024, "the whole memory stays under 300 KB")
    }

    @Test
    fun snapshotRoundTrips() {
        val m = HoloMemory()
        m.store("anne", "sever", "cay")
        val copy = HoloMemory()
        copy.restore(m.snapshot())
        assertEquals("cay", copy.recallObject("anne", "sever", listOf("cay", "kahve"))?.word)
    }

    @Test
    fun telling_again_consolidates_and_survives_crowding() {
        val m = HoloMemory()
        assertFalse(m.store("anne", "sever", "cay"))
        assertTrue(m.store("anne", "sever", "cay"), "told twice → pantry")
        // Crowd the memory: the temporary layer fades, the pantry keeps the fact.
        for (i in 0 until 3000) m.store("x$i", "sever", "y$i")
        assertEquals("cay", m.recallObject("anne", "sever", listOf("cay", "kahve", "su"))?.word)
    }

    @Test
    fun forgetRemovesAFact() {
        val m = HoloMemory()
        m.store("anne", "sever", "cay")
        m.forget("anne", "sever", "cay")
        assertNull(m.recallObject("anne", "sever", listOf("cay", "kahve")))
    }

    @Test
    fun forgettingCanBeTurnedOff() {
        val m = HoloMemory()
        m.forgetting = false
        m.store("anne", "sever", "cay")
        m.idle(1000L * 3_600_000)
        assertEquals("cay", m.recallObject("anne", "sever", listOf("cay", "kahve"))?.word)
        m.forgetting = true
        m.idle(1000L * 3_600_000)
        assertNull(m.recallObject("anne", "sever", listOf("cay", "kahve")), "a thousand idle hours fade the temporary layer")
    }
}

class AnlaTest {
    @Test
    fun parsesNamesAndRelatives() {
        val u = Anla.parse("Kızımın adı Elif")
        assertEquals(Intent.BILGI, u.intent)
        assertEquals("kiz", u.subject)
        assertEquals("ad", u.relation)
        assertEquals("Elif", u.objDisplay)
        val l = Anla.parse("Annem çay sever")
        assertEquals("anne", l.subject)
        assertEquals("cay", l.obj)

        val q = Anla.parse("Annem ne sever?")
        assertEquals(Intent.SORU, q.intent)
        assertEquals("anne", q.subject)
        assertEquals(l.relation, q.relation)
        assertNull(q.obj)
    }

    @Test
    fun parsesWhoQuestions() {
        val q = Anla.parse("Kim çay sever?")
        assertEquals(Intent.SORU, q.intent)
        assertNull(q.subject)
        assertEquals("cay", q.obj)
    }

    @Test
    fun capitalizedFirstWordIsNotAPersonInFirstPerson() {
        val u = Anla.parse("Müzik dinlemeyi seviyorum")
        assertEquals("ben", u.subject)
    }

    @Test
    fun bareObjectsKeepTheirLastVowel() {
        assertEquals("kahve", Anla.parse("Annem kahve sever").objDisplay)
        assertEquals("kahve", Anla.parse("Annem kahveyi sever").objDisplay)
        assertEquals("çay", Anla.parse("Annem çayı sever").objDisplay)
    }

    @Test
    fun correctionWordsAreMarkedAndRemoved() {
        val u = Anla.parse("Hayır, kızımın adı Ece")
        assertTrue(u.correction)
        assertEquals("Ece", u.objDisplay)
        val v = Anla.parse("Annem artık kahve sever")
        assertTrue(v.correction)
        assertEquals("kahve", v.objDisplay)
        assertFalse(Anla.parse("Annem kahve sever").correction)
    }

    @Test
    fun recognizesFeelingsAndManners() {
        assertEquals(Intent.HAKARET, Anla.parse("Aptal makine").intent)
        assertEquals(Intent.OZUR, Anla.parse("Özür dilerim").intent)
        assertEquals(Intent.HIS_KOTU, Anla.parse("Çok yorgunum").intent)
        assertEquals(Intent.SELAM, Anla.parse("Merhaba").intent)
    }

    @Test
    fun reflectsFirstPersonToSecond() {
        assertEquals("Babanızla maç izlemek en sevdiğiniz şey.", Anla.reflect("Babamla maç izlemek en sevdiğim şey."))
        assertTrue(Anla.reflect("Ben çok yorgunum").contains("yorgunsunuz"))
    }
}

class DogaclamaTest {
    private val corpus = listOf(
        "Kitap okumak insanı başka dünyalara götürür.",
        "Kitap okumak sabır ister ve insanı dinlendirir.",
        "Deniz kenarında oturmak insanı sakinleştirir.",
        "Deniz kenarında kitap okumak çok güzeldir.",
        "Çay içmek sohbeti uzatır.",
    )

    @Test
    fun answersWithTheKeywordAndNeverEchoes() {
        val d = Dogaclama(seed = 3)
        corpus.forEach(d::learn)
        val r = assertNotNull(d.reply(listOf("deniz"), avoid = listOf("Deniz kenarında oturmak insanı sakinleştirir.")))
        assertTrue(r.lowercase().contains("deniz"), r)
        assertNotEquals("Deniz kenarında oturmak insanı sakinleştirir.", r)
    }

    @Test
    fun unknownWordsGetNoImprovisedReply() {
        val d = Dogaclama(seed = 3)
        corpus.forEach(d::learn)
        assertNull(d.reply(listOf("uzay")))
        assertFalse(d.knows("uzay"))
        assertTrue(d.knows("cay"), "normalized keys find words with Turkish letters")
    }

    @Test
    fun doesNotRepeatItselfBackToBack() {
        val d = Dogaclama(seed = 5)
        corpus.forEach(d::learn)
        val a = d.reply(listOf("kitap"))
        val b = d.reply(listOf("kitap"))
        assertNotNull(a); assertNotNull(b)
        assertNotEquals(a, b)
    }

    @Test
    fun keepsTheCapitalOfNames() {
        val d = Dogaclama(seed = 1)
        d.learn("Yazın Ankara çok sıcak olur.")
        d.learn("Yazın Ankara çok kalabalık olur.")
        val r = assertNotNull(d.reply(listOf("ankara")))
        assertTrue(r.contains("Ankara"), r)
    }

    @Test
    fun tablesAreFixedSize() {
        val d = Dogaclama()
        val before = d.maxSizeBytes
        repeat(500) { d.learn("Cümle numarası $it burada öğrenilir ve unutulur.") }
        assertEquals(before, d.maxSizeBytes)
    }
}

class KompiTest {
    private var t = 0L
    private fun Kompi.say(s: String, loud: Boolean = false) = reply(s, loud, run { t += 60_000; t })

    @Test
    fun remembersFamilyAndAnswersBothWays() {
        val k = Kompi(seed = 7)
        assertEquals(ReplyKind.HAFIZA_KAYIT, k.say("Kızımın adı Elif").kind)
        k.say("Annem çay sever")
        k.say("Babam İstanbul'da yaşıyor")

        val name = k.say("Kızımın adı ne?")
        assertEquals(ReplyKind.HAFIZA_CEVAP, name.kind)
        assertTrue(name.text.contains("Elif"), name.text)

        val likes = k.say("Annem ne sever?")
        assertTrue(likes.text.contains("çay"), likes.text)

        val who = k.say("Kim çay sever?")
        assertTrue(who.text.contains("Anneniz"), who.text)

        val where = k.say("Babam nerede yaşıyor?")
        assertTrue(where.text.contains("İstanbul"), where.text)
    }

    @Test
    fun saysItDoesNotKnowInsteadOfInventing() {
        val k = Kompi(seed = 7)
        val r = k.say("Annem ne sever?")
        assertEquals(ReplyKind.BILMIYOR, r.kind)
    }

    @Test
    fun noticesARepeatedQuestion() {
        val k = Kompi(seed = 7)
        k.say("Kızımın adı Elif")
        k.say("Kızımın adı ne?")
        assertEquals(ReplyKind.TEKRAR_SORU, k.say("Kızımın adı ne?").kind)
    }

    @Test
    fun tellingAgainConsolidates() {
        val k = Kompi(seed = 7)
        k.say("Annem çay sever")
        assertEquals(ReplyKind.HAFIZA_PEKISTI, k.say("Annem çay sever").kind)
    }

    @Test
    fun shoutingAndInsultsHurtAndAnApologyHeals() {
        val k = Kompi(seed = 7)
        assertEquals(ReplyKind.BAGIRMA, k.say("NE YAPIYORSUN", loud = true).kind)
        val insult = k.say("Aptal makine")
        assertEquals(ReplyKind.HAKARET, insult.kind)
        assertEquals(Mood.KIRGIN, insult.mood)
        val sorry = k.say("Özür dilerim")
        assertEquals(ReplyKind.OZUR, sorry.kind)
        assertNotEquals(Mood.KIRGIN, sorry.mood)
    }

    @Test
    fun praiseLiftsTheMood() {
        val k = Kompi(seed = 7)
        k.say("Teşekkür ederim")
        val r = k.say("Harikasın")
        assertTrue(r.mood == Mood.MUTLU || r.mood == Mood.NESELI, r.mood.name)
    }

    @Test
    fun empathyForTheUsersFeelings() {
        val k = Kompi(seed = 7)
        assertEquals(ReplyKind.EMPATI, k.say("Çok yorgunum").kind)
    }

    @Test
    fun asksOnceAboutAnUnnamedRelative() {
        val k = Kompi(seed = 7)
        val first = k.say("Kızım bugün okula başladı")
        assertTrue(first.text.contains("adı ne", ignoreCase = true), first.text)
        assertFalse(first.text.startsWith("Kızınız bugün okula başladı"), "no echo of the user: ${first.text}")
        val second = k.say("Kızım çok mutlu")
        assertFalse(second.text.contains("adı ne", ignoreCase = true), second.text)
    }

    @Test
    fun learnsTheUsersWordsAndSpeaksThemBackReflected() {
        val k = Kompi(seed = 7)
        k.say("Babamla Fenerbahçe maçlarını izlerim.")
        val replies = List(3) { k.say("Fenerbahçe?") }
        assertEquals(ReplyKind.DOGACLAMA, replies[0].kind)
        assertTrue(replies.drop(1).all { it.kind == ReplyKind.TEKRAR_SORU }, "asked three times: it notices")
        val aboutIt = replies.map { it.text }.filter { it.contains("Fenerbahçe", ignoreCase = true) }
        assertTrue(aboutIt.isNotEmpty(), replies.toString())
        // Said back as Kompi would say it: "your father", never "my father".
        assertTrue(aboutIt.none { it.contains("babamla", ignoreCase = true) }, aboutIt.toString())
    }

    @Test
    fun aCorrectionReplacesTheOldValue() {
        val k = Kompi(seed = 7)
        k.say("Kızımın adı Elif")
        k.say("Annem çay sever")
        k.say("Babam Ankara'da yaşıyor")
        assertEquals(ReplyKind.HAFIZA_DUZELTME, k.say("Hayır, kızımın adı Ece").kind)
        assertEquals(ReplyKind.HAFIZA_DUZELTME, k.say("Annem artık kahve sever").kind)
        // A name or a home has one value: no "hayır" needed.
        assertEquals(ReplyKind.HAFIZA_DUZELTME, k.say("Babam İzmir'de yaşıyor").kind)
        assertTrue(k.say("Kızımın adı ne?").text.contains("Ece"))
        val likes = k.say("Annem ne sever?").text
        assertTrue(likes.contains("kahve") && !likes.contains("çay"), likes)
        val home = k.say("Babam nerede yaşıyor?").text
        assertTrue(home.contains("İzmir") && !home.contains("Ankara"), home)
    }

    @Test
    fun twoLikesAreBothSaid() {
        val k = Kompi(seed = 7)
        k.say("Annem çay sever")
        k.say("Annem kahve sever")
        val r = k.say("Annem ne sever?")
        assertEquals(ReplyKind.HAFIZA_CEVAP, r.kind)
        assertTrue(r.text.contains("çay") && r.text.contains("kahve"), r.text)
    }

    @Test
    fun wholeStateStaysUnderAMegabyte() {
        val k = Kompi(seed = 7)
        assertTrue(k.stateBudgetBytes < 1024 * 1024, "${k.stateBudgetBytes}")
    }
}
