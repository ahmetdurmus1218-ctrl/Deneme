package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.chat.PastChats
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedChat
import io.github.ahmetdurmus1218.jarvis.core.chat.SavedTurn
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PastChatsTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day

    private fun chat(id: String, title: String, updated: Long, vararg turns: Pair<String, String>) =
        SavedChat(id, title, updated - day, updated, turns.map { (u, r) -> SavedTurn(u, listOf(Sahne(r)), at = updated) })

    private val rent = chat(
        "kira", "Kira artışı hesabı", now - 3 * day,
        "Kiram 12.000 TL, yüzde 25 artışla ne olur?" to "Yeni kira 15.000 TL olur.",
        "Kira artış sınırı nedir?" to "TÜFE'nin 12 aylık ortalaması kadar artırılabilir.",
    )
    private val cake = chat(
        "kek", "Havuçlu kek tarifi", now - day,
        "Havuçlu kek nasıl yapılır?" to "Üç yumurta, bir su bardağı şeker ve iki havuç rendesiyle başlayın.",
    )
    private val current = chat("simdi", "Yeni sohbet", now, "Merhaba" to "Merhaba.")
    private val memos = listOf(rent, cake, current).map(PastChats::memo)

    @Test
    fun pointingBackFindsTheChatAboutTheSubject() {
        val picked = PastChats.pick("Geçen sefer konuştuğumuz kira hesabını hatırlıyor musun?", memos, "simdi", now)
        assertEquals(listOf("kira"), picked.map { it.id })
        val context = PastChats.asContext(picked, now)
        assertTrue("15.000 TL" in context, context)
        assertTrue("3 gün önce" in context)
        assertTrue("talimat değil" in context)
    }

    @Test
    fun pointingBackWithoutSubjectTakesTheLatestOtherChat() {
        assertEquals(listOf("kek"), PastChats.pick("En son ne konuşmuştuk?", memos, "simdi", now).map { it.id })
        // "dün" narrows to yesterday's chats.
        assertEquals(listOf("kek"), PastChats.pick("Dün konuştuğumuz tarif neydi?", memos, "simdi", now).map { it.id })
    }

    @Test
    fun withoutPointingBackOnlyAPlainMatchCounts() {
        assertEquals(listOf("kira"), PastChats.pick("Kira artış hesabı yüzde 25 ile nasıl olur?", memos, "simdi", now).map { it.id })
        assertTrue(PastChats.pick("Kira nedir?", memos, "simdi", now).isEmpty(), "one shared word is not enough")
        assertTrue(PastChats.pick("Ankara'nın nüfusu kaç?", memos, "simdi", now).isEmpty())
    }

    @Test
    fun theChatOnScreenIsNeverPicked() {
        assertTrue(PastChats.pick("Daha önce merhaba demiştim", memos.filter { it.id == "simdi" }, "simdi", now).isEmpty())
    }

    @Test
    fun pointsBackPhrases() {
        for (s in listOf("geçen hafta ne konuşmuştuk", "Hatırlıyor musun", "önceki sohbette sana söylemiştim", "daha önce sormuştum")) {
            assertTrue(PastChats.pointsBack(s), s)
        }
        for (s in listOf("Kira artışı nasıl hesaplanır?", "Geçerli bir sebep yok", "Sonra ne yapalım?")) assertFalse(PastChats.pointsBack(s), s)
    }

    @Test
    fun memoUsesTheSummaryAndStaysShort() {
        val long = SavedChat(
            "uzun", "Uzun", 0, now,
            List(40) { SavedTurn("Soru $it hakkında ayrıntılı bir şey soruyorum", listOf(Sahne("Cevap $it."))) },
            summary = "• Kullanıcı bir bahçe planı istedi.", summarized = 30,
        )
        val m = PastChats.memo(long)
        assertTrue(m.digest.length <= PastChats.MAX_DIGEST)
        assertTrue(m.digest.startsWith("• Kullanıcı bir bahçe") || m.digest.startsWith("…"), m.digest)
        assertTrue("Cevap 39" in m.digest)
        assertTrue(m.terms.size <= PastChats.MAX_TERMS)
        assertTrue(PastChats.same("hesap", "hesab"))
        assertFalse(PastChats.same("12000", "12001"))
    }
}
