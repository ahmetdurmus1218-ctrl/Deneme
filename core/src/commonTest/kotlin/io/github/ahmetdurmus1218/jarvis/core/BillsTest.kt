package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Steps
import io.github.ahmetdurmus1218.jarvis.core.assistant.WorkStep
import io.github.ahmetdurmus1218.jarvis.core.bills.Bill
import io.github.ahmetdurmus1218.jarvis.core.bills.BillAction
import io.github.ahmetdurmus1218.jarvis.core.bills.BillBook
import io.github.ahmetdurmus1218.jarvis.core.bills.BillCommands
import io.github.ahmetdurmus1218.jarvis.core.bills.BillDraft
import io.github.ahmetdurmus1218.jarvis.core.bills.BillReminder
import io.github.ahmetdurmus1218.jarvis.core.bills.Days
import io.github.ahmetdurmus1218.jarvis.core.bills.Money
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BillsTest {
    private class Files : TextStore {
        val m = mutableMapOf<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    /** Tuesday, 29 December 2026, 14:30. */
    private val now = Now(2026, 12, 29, 14, 30, 2, "Europe/Istanbul", Days.of(2026, 12, 29)!! * 86_400_000L + (14 * 60 + 30) * 60_000L - 3 * 3_600_000L)
    private val today = Days.of(now)
    private fun day(y: Int, m: Int, d: Int) = Days.of(y, m, d)!!
    private fun said(t: String) = BillCommands.add(t, now)

    @Test
    fun amounts() {
        assertEquals(64050, Money.parse("640,50"))
        assertEquals(64050, Money.parse("640.5"))
        assertEquals(125075, Money.parse("1.250,75"))
        assertEquals(125000, Money.parse("1.250"))
        assertEquals(125000, Money.parse("1250"))
        assertNull(Money.parse("12.34.56"))
        assertNull(Money.parse("0"))
        assertNull(Money.parse("abc"))
        assertEquals("640,50 lira", Money.say(64050))
        assertEquals("1.250.000 lira", Money.say(125_000_000))
        assertEquals("7,05 lira", Money.say(705))
    }

    @Test
    fun whatIsSaid() {
        val jan3 = day(2027, 1, 3)
        assertEquals(BillDraft("Elektrik", 64050, jan3), said("elektrik faturası 640,50 lira, son gün 3 Ocak"))
        assertEquals(BillDraft("Elektrik", 64050, jan3), said("Elektrik faturası 640 lira 50 kuruş son gün 3 ocak"))
        assertEquals(BillDraft("Elektrik", 64050, jan3), said("elektrik faturası altı yüz kırk lira elli kuruş son gün üç ocak"))
        assertEquals(BillDraft("Doğalgaz", 125075, day(2026, 12, 28)), said("Doğalgaz faturası geldi, 1.250,75 TL, son ödeme 28 Aralık"))
        assertEquals(BillDraft("Su", 21000), said("su faturası 210 lira"))
        assertEquals(BillDraft("İnternet", 45000, day(2027, 1, 20)), said("internet faturam 450 tl ayın 20'sinde"))
        assertEquals(BillDraft("Kira", 1500000, day(2026, 12, 30)), said("kira 15.000 lira yarın"))
        assertEquals(BillDraft("Site aidatı", 80000, day(2027, 1, 1)), said("site aidatı 800 lira cuma"))
        assertEquals(BillDraft("Kredi kartı borcu", 500000, day(2027, 1, 12)), said("kredi kartı borcum 5.000 lira son gün 12.01.2027"))
        assertEquals(BillDraft("Telefon", 30000, day(2027, 1, 3)), said("telefon faturası 300 lira 5 gün sonra"))
    }

    @Test
    fun otherSentencesAreLeftAlone() {
        val book = BillBook(Files())
        for (t in listOf(
            "Elektrik faturası 640 lira geldi, neden bu kadar yüksek?", "elektrik faturası nasıl düşürülür", "elektrik faturam çok geldi",
            "Faturayı 3 kişiye bölüşürsek 640 lira ne eder", "elektrik faturası 640 lira geldi çok kızgınım", "bana 100 lira lazım",
            "fatura nedir", "elektrik faturası", "elektrik faturasını ödedim", "yapılacaklara faturayı öde ekle", "Kiralık ev 15.000 lira",
        )) assertNull(BillCommands.parse(t, book, now), t)
    }

    @Test
    fun keptPaidAndGivenBack() {
        val files = Files()
        val book = BillBook(files) { 1000 }
        val e = book.add(said("elektrik faturası 640,50 lira, son gün 3 Ocak")!!)
        assertEquals(e, book.add(said("elektrik faturası 640,50 lira, son gün 3 Ocak")!!)) // told twice, written once
        val s = book.add(said("su faturası 210 lira son gün 31 aralık")!!)
        assertEquals(listOf(s, e), book.open())
        assertEquals(85050, book.total())
        assertIs<BillAction.Show>(BillCommands.parse("Rick, faturalarım", book, now))
        assertIs<BillAction.Show>(BillCommands.parse("ödenmemiş faturalarımı göster", book, now))
        assertIs<BillAction.Show>(BillCommands.parse("faturalarım ne kadar?", book, now))
        assertEquals("2 fatura bekliyor, toplam 850,50 lira. İlk sırada Su: 2 gün kaldı.", BillCommands.summary(book, today))
        val paid = assertIs<BillAction.Paid>(BillCommands.parse("Elektrik faturasını ödedim", book, now))
        assertEquals(e, paid.bill)
        assertIs<BillAction.NotFound>(BillCommands.parse("doğalgaz faturasını ödedim", book, now))
        book.setPaid(e.id, true)
        assertEquals(listOf(s.id, e.id), BillBook(files).items().map { it.id })
        assertTrue(BillBook(files).items()[1].paid)
        book.setPaid(e.id, false)
        assertEquals(2, book.open().size)
        val gone: Bill = book.remove(s.id)!!
        assertEquals(1, book.open().size)
        book.restore(gone); book.restore(gone)
        assertEquals(listOf(s, e), BillBook(files).open())
    }

    @Test
    fun reminders() {
        val book = BillBook(Files())
        assertNull(BillReminder.next(book.open(), now))
        book.add(BillDraft("Elektrik", 64050, day(2027, 1, 3)))
        assertNull(book.reminderToday(today)) // five days: too early
        val morning = now.epochMillis - (4 * 60 + 30) * 60_000L // ten o'clock today
        assertEquals(morning + 2 * 86_400_000L, BillReminder.next(book.open(), now)) // 31 December, three days before
        val su = book.add(BillDraft("Su", 21000, today + 1))
        assertEquals(morning + 86_400_000L, BillReminder.next(book.open(), now))
        assertEquals("Su: 210 lira, yarın son gün.", book.reminderToday(today))
        assertNull(book.reminderToday(today)) // once a day
        assertEquals("Su: 210 lira, 1 gün geçti.", BillReminder.text(listOf(su), today + 2))
        assertEquals("3 Ocak", Days.say(day(2027, 1, 3), today))
        assertEquals("3 Haziran 2027", Days.say(day(2027, 6, 3), today))
    }

    @Test
    fun deletedThingsComeBackWhereTheyWere() = runTest {
        val list = TodoList(Files()) { 5 }
        val a = list.add("Süt al")!!; list.add("Ekmek al")
        list.remove(a.id)
        assertEquals(1, list.goneSince(0).size)
        list.restore(listOf(a)); list.restore(listOf(a))
        assertEquals(listOf("Süt al", "Ekmek al"), list.items().map { it.text })
        assertTrue(list.goneSince(0).isEmpty()) // the other device does not delete it either
        val m = InMemoryMemoryStore()
        m.add("Kahveyi şekersiz içer"); m.add("Kedisi var")
        val f = m.list().first()
        m.remove(f.id); m.restore(f)
        assertEquals(f, m.list().first())
    }

    @Test
    fun stepsSayOnlyWhatHappened() {
        var s = Steps.merge(emptyList(), Steps.searching(listOf("wiki_ara", "belge_ara")))
        s = Steps.merge(s, Steps.done("wiki_ara", "", """{"sorgu":"x","sonuclar":[{"baslik":"Mars"},{"baslik":"Phobos"}],"ilk_makale":{"baslik":"Mars"}}""", true))
        s = Steps.merge(s, Steps.done("belge_ara", "", """{"sonuclar":[],"not":"Henüz belge eklenmedi"}""", false))
        s = Steps.merge(s, listOf(Steps.writing(), Steps.willCheck()))
        assertEquals(
            listOf("Vikipedi'de aradım · 2 sayfa buldum", "Belgelerinize baktım · ilgili bir şey yok", "\"Mars\" sayfasını okudum", "Cevabı yazıyorum…", "Sayıları kaynakla karşılaştıracağım"),
            s.map { it.text },
        )
        assertEquals(listOf(WorkStep.State.DONE, WorkStep.State.DONE, WorkStep.State.DONE, WorkStep.State.RUNNING, WorkStep.State.WAITING), s.map { it.state })
        val f = Steps.failed(s)
        assertEquals("Cevabı yazıyorum" to WorkStep.State.FAILED, f.last().text to f.last().state)
        assertEquals("Vikipedi'de aradım · bulamadım", Steps.done("wiki_ara", "", "not json", false).single().text)
    }
}
