package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.chat.PickedItem
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PickedItemTest {
    private fun after(detail: String?) = listOf(
        ChatMessage(Role.USER, "Yarın için plan yap"),
        ChatMessage(Role.ASSISTANT, SceneJson.encodeToString(Reply.serializer(), Reply(listOf(Sahne("Hazır.")), detail))),
    )
    private val plan = after("**Plan:**\n\n1. **Sabah Rutini:** Koşuya çık.\n2. **İş:** Raporu bitir.\n   * Önce taslak\n3. **Akşam:** Dinlen.")

    @Test
    fun theFirstOneIsTheFirstItemOfTheList() {
        for (q in listOf("Birincisini biraz aç", "ilkini anlat", "birinci maddeyi açar mısın", "1. maddeyi biraz aç", "İlki nasıl olacak?", "birinciyi detaylandır"))
            assertEquals("Sabah Rutini: Koşuya çık.", PickedItem.of(q, plan), q)
        assertEquals("İş: Raporu bitir.", PickedItem.of("İkincisi ne kadar sürer?", plan))
        assertEquals("Akşam: Dinlen.", PickedItem.of("sonuncusunu değiştir", plan))
        assertEquals("Akşam: Dinlen.", PickedItem.of("3. maddeyi çıkar", plan), "a line under an item is not an item of its own")
    }

    @Test
    fun aNumberInBoldIsAnItemToo() {
        val days = after("**Yarının Planı**\n\n**1. Sabah Rutini (Enerji):**\n*   **07:00:** Koş.\n*   **08:00:** Kahvaltı.\n\n**2. Akşam:**\n*   Dinlen.")
        assertEquals("Sabah Rutini (Enerji):", PickedItem.of("Birincisini biraz aç", days))
        assertEquals("Akşam:", PickedItem.of("ikinciyi anlat", days))
        assertEquals("Koşu", PickedItem.of("ilkini aç", after("- Koşu\n- Yüzme")))
    }

    @Test
    fun nothingIsGuessed() {
        assertNull(PickedItem.of("Birincisini biraz aç", after("Liste yok.")))
        assertNull(PickedItem.of("Birincisini biraz aç", after(null)))
        assertNull(PickedItem.of("Birincisini biraz aç", emptyList()))
        assertNull(PickedItem.of("Beşincisini aç", plan))
        for (q in listOf("İlk insan aya ne zaman gitti?", "Birinci Dünya Savaşı ne zaman bitti?", "Son haberler ne?", "İkinci Mehmet kimdir?", "Teşekkürler"))
            assertNull(PickedItem.of(q, plan), q)
        assertEquals("Teşekkürler", PickedItem.asked("Teşekkürler", plan))
    }
}
