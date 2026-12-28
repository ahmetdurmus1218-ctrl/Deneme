package io.github.ahmetdurmus1218.jarvis.core.models

/**
 * Rick Kapı (the separate download app) carries its own copy of the lock file. An older Kapı does not know
 * the items a newer Rick lists, and refuses them with its own short message. This turns that refusal into
 * what to do: update Kapı to Rick's version.
 */
object GateAdvice {
    private val UNKNOWN = listOf("Kilit dosyasında olmayan öğe reddedildi", "İstek kilit dosyasıyla eşleşmiyor")

    fun explain(message: String, gateVersion: String?, gateCode: Long?, appVersion: String, appCode: Long?): String {
        val older = gateCode != null && appCode != null && gateCode < appCode
        // OkHttp's own words, with a page of keys behind them.
        if (message.startsWith("Certificate pinning failure")) {
            val host = Regex("Pinned certificates for ([a-z0-9.-]+)").find(message)?.groupValues?.get(1) ?: "İndirme"
            return if (!older) unknownCertificate(host)
            else "$host sitesi güvenlik sertifikasını değiştirmiş; Rick Kapı'nın eski sürümü (${gateVersion ?: "?"}) yenisini tanımıyor. Kapı'yı da Rick'le aynı sürüme ($appVersion) güncelleyin, sonra İndir'e yeniden basın."
        }
        if (UNKNOWN.none { message.startsWith(it) }) return message
        if (!older) return message
        return "Rick Kapı eski sürüm (${gateVersion ?: "?"}), bu öğeyi tanımıyor. Kapı'yı da Rick'le aynı sürüme ($appVersion) güncelleyin, sonra İndir'e yeniden basın."
    }

    /** The site shows a certificate from an authority Rick does not expect there: nothing is downloaded. */
    fun unknownCertificate(host: String): String =
        "$host sitesinin güvenlik sertifikası Rick'in beklediği kurumdan değil, bu yüzden indirme durduruldu. İş yeri, okul ya da otel ağındaysanız " +
            "başka bir internetle deneyin; sorun sürerse Rick'in yeni sürümüne bakın."
}
