package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.device.DeviceCommands
import io.github.ahmetdurmus1218.jarvis.core.device.PhoneTask
import kotlin.test.*

class PhoneTaskTest {
    @Test fun draftsPreserveSpelling() {
        assertEquals(PhoneTask.Draft(false, "Örnek Kişi'ye", "İş çıkışı görüşürüz!"),
            PhoneTask.parse("Rick, Örnek Kişi'ye mesaj at: İş çıkışı görüşürüz!"))
        assertEquals(PhoneTask.Draft(true, "Ada'ya", "Çay hazır"),
            PhoneTask.parse("Gmail'den Ada'ya Çay hazır diye mail gönder"))
        assertEquals(PhoneTask.Draft(false, null, "Yarın görüşürüz"), PhoneTask.parse("SMS yaz: Yarın görüşürüz"))
        assertNull(PhoneTask.parse("Mail nasıl gönderilir?"))
    }

    @Test fun choicesAreNotMerged() {
        val people = listOf("Ada A" to "00001", "Ada A" to "00002", "Ada B" to "00003")
        assertEquals(people, DeviceCommands.findContacts("Ada'ya", people + people.first()))
        val email = listOf("Ada" to "a@example.invalid", "Ada" to "b@example.invalid")
        assertEquals(email, DeviceCommands.findContacts("Ada", email))
    }

    @Test fun incompleteAndUnsupported() {
        assertTrue(assertIs<PhoneTask.Alarm>(PhoneTask.parse("saat yediye alarm kur")).ambiguous)
        assertNull(assertIs<PhoneTask.Alarm>(PhoneTask.parse("alarm kur")).time)
        assertNull(assertIs<PhoneTask.Alarm>(PhoneTask.parse("7 ya da 8 alarm kur")).time)
        assertIs<PhoneTask.Calendar>(PhoneTask.parse("takvime toplantı ekle"))
        assertIs<PhoneTask.Note>(PhoneTask.parse("not al: yoğurt"))
        // WhatsApp now opens a draft (the user presses send); Telegram stays unsupported.
        assertEquals(PhoneTask.Draft(false, null, "", whatsApp = true), PhoneTask.parse("WhatsApp'tan mesaj gönder"))
        assertEquals(PhoneTask.Unsupported, PhoneTask.parse("Telegram'dan mesaj gönder"))
        assertEquals(PhoneTask.Unsupported, PhoneTask.parse("havale yap"))
    }
}
