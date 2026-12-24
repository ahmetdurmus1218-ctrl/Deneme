package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same hands on the phone (D151): what differs from the PC, with a phone that only writes down what it was told. */
class PhoneDeskTest {
    private class Store : TextStore {
        val kept = mutableMapOf<String, String>()
        override fun read(name: String) = kept[name]
        override fun write(name: String, text: String) { kept[name] = text }
    }

    private class FakePhone : PcHands {
        override val phone = true
        var off: String? = null
        var noFiles: String? = null
        var rick = true
        var app: PcWindow? = PcWindow("com.google.android.youtube", "YouTube", "com.google.android.youtube", label = "YouTube", w = 400, h = 850)
        var elements = listOf<PcElement>()
        var page: String? = null
        var found = listOf<PcFile>()
        var both: PcResult? = PcResult.Done(true)
        var moves = true
        var onScroll: () -> Unit = {}
        val did = mutableListOf<String>()
        var last: Pair<String, Boolean>? = null
        var opened = 0

        override fun missing() = off
        override val permissionOff get() = off != null
        override fun openPermission() { opened++ }
        override fun filesMissing() = noFiles
        override fun rickInFront() = rick
        override suspend fun front() = app
        override suspend fun windows() = listOfNotNull(app)
        override suspend fun look(links: Boolean) = app?.let { PcScreen("l", it, elements) }
        override suspend fun lookAtPicture(): PcScreen? = null
        override suspend fun pageText(max: Int) = page
        override suspend fun press(screen: PcScreen, element: PcElement): PcResult { did += "press ${element.name}"; return PcResult.Done() }
        override suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult { did += "type ${field?.name}:$text"; return PcResult.Done(true) }
        override suspend fun scroll(window: PcWindow, how: PcScroll): PcResult { did += "scroll $how"; onScroll(); return PcResult.Done(moves) }
        override suspend fun key(window: PcWindow, key: PcKey): PcResult { did += "key $key"; return PcResult.Done() }
        override suspend fun move(window: PcWindow, how: PcMove): PcResult { did += "move"; return PcResult.Done() }
        override suspend fun showDesktop(): PcResult { did += "home"; return PcResult.Done() }
        override suspend fun point(screen: PcScreen, element: PcElement): PcResult { did += "point ${element.name}"; return PcResult.Done() }
        override suspend fun together(first: String, second: String): PcResult? { did += "both $first+$second"; return both }
        override suspend fun state() = PcState(disks = listOf(PcDisk("Telefon", 40L shl 30, 128L shl 30)), memoryUsed = 6L shl 30, memoryTotal = 12L shl 30, battery = 63, charging = true)
        override suspend fun files(folder: String?) = found
        override suspend fun open(file: PcFile): String? { did += "open ${file.name}"; return null }
        override suspend fun begin(mouse: Boolean) {}
        override suspend fun end() {}
        override suspend fun watchStart() = true
        override suspend fun watchEnd() = emptyList<PcSeen>()
        override suspend fun done(text: String, needed: Boolean, byHand: Boolean) { last = text to needed }
    }

    private val phone = FakePhone()
    private val quicks = mutableListOf<QuickCommand>()
    private val desk = PcDesk(phone, PcMemory(Store()), { _, _, _ -> "Kısa özet." }, { quicks += it; null }, { 1_000L }, { "14:05" }, { true }, { })

    private fun e(name: String, role: PcRole = PcRole.BUTTON, y: Int = 0, secret: Boolean = false) = PcElement("$name$y", role, name, 10, y, 100, 40, secret = secret)
    private suspend fun say(t: String): PcReply? = if (desk.wants(t)) desk.handle(t) else null

    @Test
    fun theUsersOwnExamplesWork() = runTest {
        phone.elements = listOf(e("Reklamı atla"), e("Yorumlar", y = 500), e("Paylaş", y = 100))
        assertNotNull(say("reklamı geç"))
        assertEquals(listOf("press Reklamı atla"), phone.did)
        phone.did.clear()
        assertNotNull(say("Paylaş düğmesi nerede göster"))
        assertEquals(listOf("point Paylaş"), phone.did)
        phone.did.clear()
        assertNull(say("aşağı kaydır"), "Rick's own page while Rick is in front")
        assertNotNull(say("YouTube'da aşağı kaydır"))
        assertEquals(listOf("scroll DOWN"), phone.did)
        phone.did.clear()
        phone.rick = false
        assertNotNull(say("aşağı kaydır"))
        assertEquals(listOf("scroll DOWN"), phone.did)
        phone.did.clear()
        assertNotNull(say("geri git"))
        assertEquals(listOf("key BACK"), phone.did)
    }

    /** The page was still moving at the last look: at its end it is looked at once more before giving up (seen on the emulator). */
    @Test
    fun theCommentsAreFoundEvenWhenThePageStopsLate() = runTest {
        phone.elements = listOf(e("Satır"))
        phone.moves = false
        phone.onScroll = { phone.elements = listOf(e("Yorumlar", PcRole.OTHER, y = 300)) }
        assertEquals("Yorumlar ekranda.", say("yorumlara in")!!.text)
        phone.elements = listOf(e("Satır")); phone.onScroll = {}
        assertTrue("göremedim" in say("yorumlara in")!!.text)
    }

    @Test
    fun withoutThePermissionItIsExplainedAndOneYesOpensTheSwitch() = runTest {
        phone.off = "İzin ekranını açayım mı?"
        phone.elements = listOf(e("Kaydet"))
        val r = say("Kaydet düğmesine bas")!!
        assertEquals("İzin ekranını açayım mı?", r.text)
        assertTrue(phone.did.isEmpty())
        val yes = desk.approve(assertNotNull(r.ask).id, spoken = true)!!
        assertEquals(1, phone.opened)
        assertEquals(PcDesk.PERMISSION_OPENED, yes.text)
        // Opening an app, and what the sentence could also mean elsewhere, goes on as before.
        assertNull(say("WhatsApp'a geç"))
        // The phone itself is told about without any permission.
        assertTrue("63" in say("telefonun durumu nasıl")!!.text)
    }

    @Test
    fun banksPasswordsStateAndSettingsAreNotTouched() = runTest {
        for ((pkg, label) in listOf(
            "com.ziraat.ziraatmobil" to "Ziraat Mobil", "com.garanti.cepsubesi" to "Garanti BBVA", "com.akbank.android.apps.akbank_direkt" to "Akbank",
            "tr.gov.turkiye.edevlet.kapisi" to "e-Devlet Kapısı", "tr.gov.saglik.enabiz" to "e-Nabız", "com.android.settings" to "Ayarlar", "com.papara.app" to "Papara",
            "com.google.android.apps.authenticator2" to "Authenticator", "com.x8bit.bitwarden" to "Bitwarden", "com.android.vending" to "Google Play Store", "com.pozitron.iscep" to "İşCep",
            "com.google.android.apps.walletnfcrel" to "Google Cüzdan", "com.btcturk" to "BtcTurk", "com.samsung.android.spay" to "Samsung Wallet", "com.belbim.istanbulkart" to "İstanbulkart", "com.akbank.juzdan" to "Juzdan",
            "com.ingbanktr.ingmobil" to "ING Mobil", "com.tmobtech.halkbank" to "Halkbank Mobil", "com.mobillium.papara" to "Papara", "com.getmidas.app" to "Midas",
        )) {
            phone.app = PcWindow(pkg, label, pkg, label = label)
            phone.elements = listOf(e("Tamam"))
            val r = say("Tamam'a bas")!!
            assertNull(r.ask, pkg)
            assertTrue(phone.did.isEmpty(), "$pkg: ${phone.did}")
        }
        for ((pkg, label) in listOf(
            "com.google.android.youtube" to "YouTube", "com.whatsapp" to "WhatsApp", "com.android.chrome" to "Chrome", "com.instagram.android" to "Instagram", "com.spotify.music" to "Spotify",
            "com.trendyol.app" to "Trendyol", "com.google.android.apps.maps" to "Haritalar", "com.samsung.android.app.notes" to "Samsung Notes", "com.google.android.gm" to "Gmail",
            "com.zhiliaoapp.musically" to "TikTok", "com.netflix.mediaclient" to "Netflix", "com.sahibinden" to "sahibinden", "org.telegram.messenger" to "Telegram", "com.facebook.katana" to "Facebook", "com.twitter.android" to "X",
            "com.google.android.calendar" to "Takvim", "com.sec.android.app.popupcalculator" to "Hesap Makinesi", "com.sec.android.gallery3d" to "Galeri", "com.getir" to "Getir", "com.yemeksepeti" to "Yemeksepeti",
            "com.turkishairlines.mobile" to "Türk Hava Yolları", "com.microsoft.office.word" to "Word", "com.google.android.apps.docs" to "Drive",
        )) assertNull(PhoneApps.handsOff(pkg, label), pkg)
    }

    @Test
    fun sendingAndCallingAreAskedPayingAndDeletingNeedAPress() = runTest {
        phone.app = PcWindow("com.whatsapp", "Ali", "com.whatsapp", label = "WhatsApp")
        for ((name, byHand) in listOf("Gönder" to false, "Sesli arama" to false, "Sil" to true, "Satın al" to true)) {
            phone.elements = listOf(e(name))
            val r = say("“$name” düğmesine bas")!!
            assertEquals(byHand, assertNotNull(r.ask, name).byHand, name)
            assertTrue(phone.did.isEmpty(), name)
            assertTrue(phone.last!!.second, "$name: Rick must come back to be answered")
            desk.decline(r.ask!!.id)
        }
        // Elsewhere "Ara" is a search.
        phone.app = PcWindow("com.google.android.youtube", "YouTube", "com.google.android.youtube", label = "YouTube")
        phone.elements = listOf(e("Ara"))
        assertNull(say("“Ara” düğmesine bas")!!.ask)
    }

    @Test
    fun writingIsReadBackAndAPasswordFieldIsLeftAlone() = runTest {
        phone.elements = listOf(e("Not başlığı", PcRole.FIELD), e("Şifre", PcRole.FIELD, y = 100, secret = true))
        assertNotNull(say("Not başlığı alanına alışveriş listesi yaz"))
        assertTrue(phone.did.any { it.startsWith("type Not başlığı:") && "alışveriş" in it.lowercase() }, phone.did.toString())
        phone.did.clear()
        assertNotNull(say("Şifre alanına 1234 yaz"))
        assertTrue(phone.did.none { it.startsWith("type") }, phone.did.toString())
    }

    @Test
    fun twoAppsTogetherOnlyWhereThePhoneAllowsIt() = runTest {
        assertTrue("bir arada" in say("YouTube ile Notlar'ı yan yana aç")!!.text)
        phone.both = null
        assertTrue("izin vermiyor" in say("YouTube ile Notlar'ı yan yana aç")!!.text)
    }

    @Test
    fun filesOnlyInTheFoldersTheUserPicked() = runTest {
        phone.noFiles = "Önce bir klasör gösterin."
        assertEquals("Önce bir klasör gösterin.", say("kira sözleşmesi dosyasını aç")!!.text)
        phone.noFiles = null
        phone.found = listOf(PcFile("content://x/1", "Kira_Sozlesmesi_2026.pdf", "Belgeler", 5), PcFile("content://x/2", "tatil.jpg", "Belgeler", 6))
        assertNotNull(say("kira sözleşmesi dosyasını aç"))
        assertEquals(listOf("open Kira_Sozlesmesi_2026.pdf"), phone.did)
    }

    @Test
    fun aPageIsSummedUpAndTheAnswerComesBackToRick() = runTest {
        phone.page = "Bugün hava güneşli olacak. ".repeat(12)
        assertTrue("Kısa özet." in say("bu sayfayı özetle")!!.text)
    }

    @Test
    fun ricksOwnPageStaysRicksOwn() = runTest {
        for (t in listOf("bu yazıyı Türkçeye çevir", "bu belgeyi özetle", "ana ekrana dön", "geri", "yukarı kaydır")) assertFalse(desk.wants(t), t)
        for (t in listOf("bu sayfayı özetle", "açık makaleyi özetle", "öndeki yazıyı özetle")) assertTrue(desk.wants(t), t)
        assertFalse(desk.wants("C kodu yaz: ekrana merhaba bas."))
        phone.rick = false
        for (t in listOf("bu yazıyı Türkçeye çevir", "ana ekrana dön", "geri", "yukarı kaydır")) assertTrue(desk.wants(t), t)
        // Without the permission these keep their old meaning instead of asking for it.
        phone.off = "İzin?"
        for (t in listOf("ana ekrana dön", "geri", "yukarı kaydır", "navigasyonu kapat", "etiketleri gizle", "WhatsApp'a geç")) assertNull(say(t), t)
    }

    @Test
    fun keysThePhoneDoesNotHaveAreSaidSo() = runTest {
        val r = say("yeni sekme aç")!!
        assertTrue(phone.did.none { it.startsWith("key") }, phone.did.toString())
        assertFalse("bastım" in r.text)
    }

    @Test
    fun wordsOfAPictureOfTheScreen() {
        val tsv = "5\t1\t1\t1\t1\t1\t20\t100\t60\t20\t95\tReklamı\n5\t1\t1\t1\t1\t2\t90\t98\t50\t22\t93\tatla\n5\t1\t1\t1\t1\t3\t600\t100\t70\t20\t90\tPaylaş\n5\t1\t1\t1\t2\t1\t20\t200\t60\t20\t10\tsaçma\n4\t1\t1\t1\t2\t0\t0\t0\t9\t9\t-1\t\n"
        val p = io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.places(tsv)
        assertEquals(listOf("Reklamı atla", "Paylaş"), p.map { it.text })
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Place("Reklamı atla", 20, 98, 120, 22), p[0])
    }

    @Test
    fun howMuchRoomIsLeftIsAnsweredHoweverItIsAsked() = runTest {
        val missed = listOf(
            "telefonda ne kadar yer var", "telefonda ne kadar yer kaldı", "telefonumda ne kadar boş yer var", "ne kadar yerim kaldı", "kaç GB yerim var", "telefonda kaç GB yer var",
            "depolama ne kadar dolu", "hafızada ne kadar yer var", "telefonun hafızası ne kadar dolu", "telefonda yer var mı", "telefonda ne kadar yer var?", "ne kadar boş yer var telefonda",
            "telefonda ne kadar yer kalmış", "boş alan ne kadar", "ne kadar boş alan var", "telefonun hafızası doldu mu", "depolama alanı ne kadar", "telefonda boş yer ne kadar",
        ).filter { say(it)?.text?.contains("boş yer var") != true }
        assertEquals(emptyList(), missed)
        // Rick's own memory, and room in other senses, are not the phone's.
        for (t in listOf("hafızanda ne var", "hafızamda ne kayıtlı", "arabada kaç kişilik yer var", "sinemada yer var mı", "Ankara'da ne kadar yer gezdim", "dünyada ne kadar yer kaplıyoruz")) assertNull(say(t), t)
    }
}
