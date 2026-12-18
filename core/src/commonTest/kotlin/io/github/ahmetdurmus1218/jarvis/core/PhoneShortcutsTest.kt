package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.device.DeviceCommands
import io.github.ahmetdurmus1218.jarvis.core.device.LockPolicy
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone shortcuts said in the chat, answered without the model: apps, maps, calls and web sites. */
class PhoneShortcutsTest {
    private fun route(text: String) = QuickCommandRouter.route(text)
    private fun site(text: String) = (route(text) as? QuickCommand.Device)?.action as? DeviceAction.OpenSite

    @Test
    fun cameraMapsAndAppsStayQuick() {
        assertEquals(QuickCommand.OpenApp("kamera"), route("Kamerayı aç"))
        assertEquals(QuickCommand.OpenApp("kamera"), route("kamera aç"))
        assertEquals(QuickCommand.OpenApp("harita"), route("Haritayı aç"))
        assertEquals(QuickCommand.OpenApp("harita"), route("harita aç"))
        assertEquals(QuickCommand.OpenApp("hesap makinesi"), route("hesap makinesini aç"))
        assertEquals(DeviceAction.Navigate("Kadıköy"), (route("Kadıköy'e yol tarifi") as QuickCommand.Device).action)
        assertEquals(DeviceAction.Call("Ahmet"), (route("Ahmet'i ara") as QuickCommand.Device).action)
    }

    @Test
    fun webSitesOpenInTheBrowser() {
        assertEquals(DeviceAction.OpenSite("booking.com"), site("booking.com'u aç"))
        assertEquals(DeviceAction.OpenSite("sahibinden.com"), site("sahibinden.com aç"))
        assertEquals(DeviceAction.OpenSite("e-devlet.gov.tr"), site("e-devlet.gov.tr sitesine gir"))
        assertEquals(DeviceAction.OpenSite("Trendyol"), site("Trendyol sitesini aç"))
        assertEquals(DeviceAction.OpenSite("Hepsiburada"), site("Hepsiburada web sitesini açar mısın"))
        assertEquals("https://booking.com", site("booking.com'u aç")!!.webUrl())
        assertEquals("booking.com", site("booking.com'u aç")!!.host)
    }

    @Test
    fun bookingOpensThePlaceAndLeavesTheBookingToTheUser() {
        assertEquals(DeviceAction.OpenSite("Nusret", "rezervasyon"), site("rezervasyon için Nusret'e bağlan"))
        assertEquals(DeviceAction.OpenSite("Hilton", "rezervasyon"), site("Hilton'a rezervasyon için bağlan"))
        assertEquals(DeviceAction.OpenSite("Booking", "rezervasyon"), site("Booking'den rezervasyon yap"))
        assertEquals(DeviceAction.OpenSite("booking.com", "rezervasyon"), site("rezervasyon için booking.com'a bağlan"))
        assertEquals(DeviceAction.OpenSite("Pegasus", "bilet"), site("bilet almak için Pegasus'a bağlan"))
        val nusret = site("rezervasyon için Nusret'e bağlan")!!
        assertNull(nusret.domain, "a bare name has no address Rick could know offline")
        assertTrue(nusret.webUrl().startsWith("https://www.google.com/search?q="), nusret.webUrl())
        assertTrue("rezervasyon" in nusret.webUrl())
        val said = DeviceCommands.describe(nusret)
        assertTrue("siz yaparsınız" in said, said)
    }

    @Test
    fun notEverySentenceIsASite() {
        assertNull(site("wifiye bağlan"))
        assertNull(site("bilgisayara bağlan"))
        assertNull(site("yarından randevu al"))
        assertNull(site("dosya.txt aç"))
        assertNull(site("saat 3.30 aç"))
        assertNull(site("Ankara'da otel ara"))
        assertNull(site("Google'da booking ara"))
        assertNull(site("YouTube'dan Tarkan aç"))
    }

    @Test
    fun domains() {
        assertEquals("booking.com", DeviceCommands.domainOf("booking.comu"))
        assertEquals("x.com.tr", DeviceCommands.domainOf("x.com.tryi"))
        assertEquals("turkiye.gov.tr", DeviceCommands.domainOf("turkiye.gov.tr"))
        assertNull(DeviceCommands.domainOf("rapor.pdf"))
        assertNull(DeviceCommands.domainOf("3.30"))
    }

    @Test
    fun aSiteIsNotOpenedOnALockedPhone() {
        assertFalse(LockPolicy.allowedWhileLocked(DeviceAction.OpenSite("booking.com")))
        assertTrue(Cannot.isCannot(LockPolicy.LOCKED))
    }
}

/** "Şu an yapamıyorum, çünkü …": one honest sentence for every failure. */
class CannotTest {
    @Test
    fun reasonsReadAsOneSentence() {
        assertEquals("Şu an yapamıyorum, çünkü harita uygulaması bulunamadı.", Cannot.because("Harita uygulaması bulunamadı"))
        assertEquals("Şu an yapamıyorum, çünkü YouTube kurulu değil.", Cannot.because("YouTube kurulu değil."))
        assertEquals("Şu an yapamıyorum, çünkü telefon buna izin vermedi.", Cannot.because(Cannot.Why.NO_PERMISSION))
        assertEquals("Şu an yapamıyorum, çünkü beklenmeyen bir hata oldu.", Cannot.because(""))
    }

    @Test
    fun saidOnceNotTwice() {
        val once = Cannot.because("tarayıcı bulunamadı")
        assertEquals(once, Cannot.because(once))
    }

    @Test
    fun exceptionsBecomeReadableReasons() {
        assertEquals(Cannot.Why.TIMEOUT.reason, Cannot.reasonOf(FakeTimeoutException()))
        assertEquals(Cannot.Why.NO_PERMISSION.reason, Cannot.reasonOf(SecurityException("Permission Denial: starting Intent")))
        assertEquals("model belleğe sığmadı", Cannot.reasonOf(IllegalStateException("model belleğe sığmadı")))
        val technical = Cannot.reasonOf(IllegalStateException("java.io.IOException: read failed at com.x.Y.z(Y.kt:3)"))
        assertTrue(technical.startsWith(Cannot.Why.UNKNOWN.reason), technical)
        assertTrue("IllegalStateException" in technical, technical)
        assertNotNull(Cannot.because(RuntimeException()))
        assertTrue(Cannot.isCannot(Cannot.because(RuntimeException())))
    }

    private class FakeTimeoutException : RuntimeException("Timed out waiting for 120000 ms")
    /** Named like the platform's own (not in common Kotlin): [Cannot] goes by the name. */
    private class SecurityException(message: String) : RuntimeException(message)
}
