package io.github.ahmetdurmus1218.jarvis.core.assistant

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * One honest way to say "I could not do it": "Şu an yapamıyorum, çünkü …". Rick never says it is
 * doing something and then goes quiet: a command or a question that fails ends with this sentence,
 * shown and spoken, with the reason (no app for it, no permission, needs the internet, the model did
 * not answer in time, the feature is missing).
 */
object Cannot {
    const val PREFIX = "Şu an yapamıyorum, çünkü "

    enum class Why(val reason: String) {
        NO_APP("bunu açacak bir uygulama bu telefonda yok"),
        NO_PERMISSION("telefon buna izin vermedi"),
        NEEDS_INTERNET("bunun için internet gerekiyor; ben internetsiz çalışıyorum"),
        TIMEOUT("model zamanında cevap vermedi"),
        NOT_SUPPORTED("bu özellik bu cihazda yok"),
        LOCKED("telefon kilitli; kilidi açınca yapabilirim"),
        DECLINED("onay verilmedi"),
        UNKNOWN("beklenmeyen bir hata oldu"),
    }

    /** "Harita uygulaması bulunamadı" → "Şu an yapamıyorum, çünkü harita uygulaması bulunamadı." */
    fun because(reason: String): String {
        val r = reason.trim().trimEnd('.', '!', ' ', ';', ':')
        if (r.isEmpty()) return PREFIX + Why.UNKNOWN.reason + "."
        if (isCannot(r)) return r + "."
        val first = r.substringBefore(' ')
        // "Harita uygulaması…" reads on in lower case; a name like "YouTube" or "PC" keeps its spelling.
        val keep = first.drop(1).any { it.isUpperCase() }
        return PREFIX + (if (keep) r else Turkish.lowercase(r.take(1)) + r.drop(1)) + "."
    }

    fun because(why: Why): String = because(why.reason)

    fun isCannot(text: String?): Boolean = text != null && text.trimStart().startsWith(PREFIX)

    /**
     * An exception as a reason the user can read: a timeout or a missing permission by name; a
     * Turkish message as it is; anything technical ("java.io.IOException: …") as an unexpected error,
     * with the error's kind in brackets so it can still be reported.
     */
    fun reasonOf(e: Throwable): String {
        val kind = e::class.simpleName.orEmpty()
        if (kind.contains("Timeout", ignoreCase = true)) return Why.TIMEOUT.reason
        if (kind == "SecurityException") return Why.NO_PERMISSION.reason
        if (kind == "ActivityNotFoundException") return Why.NO_APP.reason
        val m = e.message?.trim().orEmpty()
        if (m.isNotEmpty() && readable(m)) return m
        return Why.UNKNOWN.reason + if (kind.isNotEmpty()) " ($kind)" else ""
    }

    fun because(e: Throwable): String = because(reasonOf(e))

    /** A message meant for people: no class names, stack frames or long technical text. */
    private fun readable(m: String): Boolean =
        m.length <= 160 && !Regex("(?:Exception|Error|java\\.|kotlin\\.|android\\.|\\bat [a-z]+\\.|\\$|::|\\bnull\\b)").containsMatchIn(m)
}
