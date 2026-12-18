package io.github.ahmetdurmus1218.jarvis.core.models

/**
 * Rick Kapı (the separate download app) carries its own copy of the lock file. An older Kapı does not know
 * the items a newer Rick lists, and refuses them with its own short message. This turns that refusal into
 * what to do: update Kapı to Rick's version.
 */
object GateAdvice {
    private val UNKNOWN = listOf("Kilit dosyasında olmayan öğe reddedildi", "İstek kilit dosyasıyla eşleşmiyor")

    fun explain(message: String, gateVersion: String?, gateCode: Long?, appVersion: String, appCode: Long?): String {
        if (UNKNOWN.none { message.startsWith(it) }) return message
        val older = gateCode != null && appCode != null && gateCode < appCode
        if (!older) return message
        return "Rick Kapı eski sürüm (${gateVersion ?: "?"}), bu öğeyi tanımıyor. Kapı'yı da Rick'le aynı sürüme ($appVersion) güncelleyin, sonra İndir'e yeniden basın."
    }
}
