package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceCommands
import io.github.ahmetdurmus1218.jarvis.core.device.LockPolicy
import io.github.ahmetdurmus1218.jarvis.core.device.MediaKey
import io.github.ahmetdurmus1218.jarvis.core.device.OutsideApp
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import io.github.ahmetdurmus1218.jarvis.core.device.SettingsPanel
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The eight phone commands that work without the internet, each in the forms people say them
 * (Turkish case endings, with and without the apostrophe): nothing is sent by Rick itself.
 */
class OfflineIntentsTest {
    private fun device(text: String) = (QuickCommandRouter.route(text) as? QuickCommand.Device)?.action

    @Test
    fun alarmAndTimer() {
        assertIs<PhoneTask.Alarm>(PhoneTask.parse("Yarın sabah 7'de alarm kur"))
        assertIs<PhoneTask.Alarm>(PhoneTask.parse("beni sabah 6.30'da uyandır"))
        assertIs<PhoneTask.Alarm>(PhoneTask.parse("saat 8'e alarm kurar mısın"))
        assertEquals(PhoneTask.Timer(300), PhoneTask.parse("5 dakikalık zamanlayıcı kur"))
        assertEquals(PhoneTask.Timer(600), PhoneTask.parse("on dakikaya zamanlayıcı kur"))
    }

    @Test
    fun calendarOpensAConfirmation() {
        assertIs<PhoneTask.Calendar>(PhoneTask.parse("Takvime yarın 3'te dişçi ekle"))
        assertIs<PhoneTask.Calendar>(PhoneTask.parse("takvimime cuma toplantı yaz"))
    }

    @Test
    fun draftsWaitForTheUserToSend() {
        assertEquals(PhoneTask.Draft(false, "Ahmet'e", "geliyorum"), PhoneTask.parse("Ahmet'e geliyorum diye mesaj at"))
        assertTrue((PhoneTask.parse("Gmail'den Ayşe'ye mail gönder") as PhoneTask.Draft).mail)
        assertEquals(PhoneTask.Draft(false, "Ahmet'e", "geliyorum", whatsApp = true), PhoneTask.parse("Ahmet'e WhatsApp'tan geliyorum diye yaz"))
        assertEquals(PhoneTask.Draft(false, "Ahmet'e", "geliyorum", whatsApp = true), PhoneTask.parse("WhatsApp'tan Ahmet'e mesaj gönder: geliyorum"))
        assertEquals(PhoneTask.Draft(false, "Annem'e", "", whatsApp = true), PhoneTask.parse("Annem'e WhatsApp mesajı at"))
        assertEquals(PhoneTask.Draft(false, "Ahmet'e", "geç kalacağım", whatsApp = true), PhoneTask.parse("whatsappdan Ahmet'e geç kalacağım diye yaz"))
        assertEquals("WhatsApp", PhoneTask.parse("WhatsApp'tan mesaj gönder")!!.kind)
        // Opening WhatsApp itself stays an app command, not a draft.
        assertEquals(QuickCommand.OpenApp("whatsapp"), QuickCommandRouter.route("whatsapp aç"))
        assertEquals(PhoneTask.Unsupported, PhoneTask.parse("Telegram'dan Ahmet'e mesaj at"))
    }

    @Test
    fun whatsAppNeedsTheCountryCode() {
        assertEquals("905321234567", PhoneTask.whatsAppNumber("0532 123 45 67"))
        assertEquals("905321234567", PhoneTask.whatsAppNumber("532 123 4567"))
        assertEquals("905321234567", PhoneTask.whatsAppNumber("+90 532 123 45 67"))
        assertEquals("4915112345678", PhoneTask.whatsAppNumber("0049 151 12345678"))
        assertNull(PhoneTask.whatsAppNumber("112"))
    }

    @Test
    fun musicPlaysInTheInstalledApp() {
        assertEquals(DeviceAction.Media(MediaKey.PLAY), device("müziği başlat"))
        assertEquals(DeviceAction.Media(MediaKey.PAUSE), device("müziği durdur"))
        assertEquals(DeviceAction.OpenIn(OutsideApp.SPOTIFY, "Tarkan"), device("Spotify'dan Tarkan aç"))
        assertEquals(DeviceAction.OpenIn(OutsideApp.YOUTUBE, "Tarkan"), device("YouTube'dan Tarkan aç"))
    }

    @Test
    fun settingsPagesOpen() {
        assertEquals(DeviceAction.Panel(SettingsPanel.WIFI, true), device("Wi-Fi'ı aç"))
        assertEquals(DeviceAction.Panel(SettingsPanel.WIFI, false), device("wifiyi kapat"))
        assertEquals(DeviceAction.Panel(SettingsPanel.BLUETOOTH, true), device("Bluetooth'u aç"))
        assertEquals(DeviceAction.Panel(SettingsPanel.DISPLAY, null), device("parlaklığı ayarla"))
        assertEquals(DeviceAction.Panel(SettingsPanel.SOUND, null), device("ses ayarlarını göster"))
    }

    @Test
    fun torch() {
        assertEquals(DeviceAction.Torch(true), device("feneri aç"))
        assertEquals(DeviceAction.Torch(false), device("Feneri kapat"))
        assertEquals(DeviceAction.Torch(true), device("el fenerini yak"))
        assertTrue(LockPolicy.allowedWhileLocked(DeviceAction.Torch(true)))
    }

    @Test
    fun shareRicksAnswer() {
        for (said in listOf("bu cevabı paylaş", "bunu paylaş", "cevabı paylaş", "Bunu WhatsApp'tan paylaş", "son cevabını paylaşır mısın", "bunu paylaş lütfen")) {
            assertEquals(DeviceAction.Share(), device(said), said)
        }
        assertNull(device("fotoğrafı Instagram'da paylaş").takeIf { it is DeviceAction.Share })
        assertFalse(LockPolicy.allowedWhileLocked(DeviceAction.Share("x")))
        assertTrue(DeviceCommands.describe(DeviceAction.Share()).contains("siz"))
    }

    @Test
    fun showAContactsNumber() {
        assertEquals(DeviceAction.ShowNumber("Ahmet"), device("Ahmet'in numarasını göster"))
        assertEquals(null, device("Kasko poliçemde yazan telefon numarası kaç?"), "asks for a paper, not a person")
        assertEquals(DeviceAction.ShowNumber("Ayşe"), device("Ayşe'nin telefon numarası ne"))
        assertEquals(DeviceAction.ShowNumber("annem", "annemin"), device("annemin numarası ne"))
        assertEquals(DeviceAction.ShowNumber("babam", "babamın"), device("babamın telefon numarasını söyler misin"))
        assertEquals(DeviceAction.ShowNumber("Ahmet Yılmaz"), device("Ahmet Yılmaz'ın numarasını bul"))
        // A call stays a call; one's own or a non-person's number is not a phone-book look-up.
        assertIs<DeviceAction.Call>(device("Ahmet'in numarasını ara"))
        for (said in listOf("benim telefon numaram ne", "acil numara", "kapının numarası ne", "kaç numara giyiyorum", "112 numarası ne", "siparişin takip numarası ne")) {
            assertFalse(device(said) is DeviceAction.ShowNumber, said)
        }
        assertFalse(LockPolicy.allowedWhileLocked(DeviceAction.ShowNumber("Ahmet")))
    }

    @Test
    fun theOldShortcutsStillWork() {
        assertEquals(QuickCommand.OpenApp("kamera"), QuickCommandRouter.route("kamerayı aç"))
        assertEquals(QuickCommand.OpenApp("harita"), QuickCommandRouter.route("haritayı aç"))
        assertIs<DeviceAction.Call>(device("Ahmet'i ara"))
        assertEquals(DeviceAction.Navigate("Kadıköy"), device("Kadıköy'e yol tarifi"))
        assertNotNull(device("pil kaç"))
    }
}
