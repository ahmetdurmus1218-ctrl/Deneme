package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import io.github.ahmetdurmus1218.jarvis.ui.screens.MESSAGE_BOX

/**
 * Getting around the one-screen app (D103): the Studio and Ayarlar are in the ☰ menu, which a phone
 * opens as a drawer and a wide window keeps on the left; "‹ Sohbet" (or "✕ Kapat") goes back.
 */
internal fun SemanticsNodeInteractionsProvider.openFromMenu(label: String) {
    // On a phone the ☰ is on the chat only: from Ayarlar back to the chat first.
    if (onAllNodes(hasContentDescription("Menü")).fetchSemanticsNodes().isEmpty() &&
        onAllNodes(hasText(label)).fetchSemanticsNodes().isEmpty()) backToChat()
    val drawer = onAllNodes(hasContentDescription("Menü"))
    if (drawer.fetchSemanticsNodes().isNotEmpty()) drawer[0].performClick()
    onNode(hasText(label)).performClick()
}

internal fun SemanticsNodeInteractionsProvider.backToChat() {
    val back = onAllNodes(hasContentDescription("Sohbete dön") or hasContentDescription("Stüdyoyu kapat"))
    if (back.fetchSemanticsNodes().isNotEmpty()) back[0].performClick()
}

/** The chat's own text box (the menu has a search box too on a wide window). */
internal fun SemanticsNodeInteractionsProvider.chatBox(): SemanticsNodeInteraction =
    onNode(hasSetTextAction() and hasContentDescription(MESSAGE_BOX))
