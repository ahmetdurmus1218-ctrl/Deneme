package io.github.ahmetdurmus1218.jarvis.core.assistant

import io.github.ahmetdurmus1218.jarvis.core.device.DeviceAction
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand

/**
 * "Önce sor / kendin yap", chosen per kind of task in Ayarlar: for a kind set to "önce sor", Rick asks
 * "… yapayım mı?" and does it only after "evet". The rest is done at once, as before. A call always asks
 * (it has its own confirmation); reading the time, sums and in-app things never ask.
 */
object AskFirst {
    enum class Kind(val label: String) {
        ALARM("Alarm ve zamanlayıcı kurma"),
        APPS("Uygulama, site ve harita açma"),
        MESSAGES("Mesaj ve e-posta taslağı açma"),
        SETTINGS("Fener, ses ve telefon ayarları"),
        MEDIA("Müzik ve medya kontrolü"),
        SHARE("Paylaşma ve numara gösterme"),
    }

    /** Which kind a command is, or null when it is never asked about. */
    fun kindOf(cmd: QuickCommand): Kind? = when (cmd) {
        is QuickCommand.SetAlarm, is QuickCommand.StartTimer -> Kind.ALARM
        is QuickCommand.OpenApp -> Kind.APPS
        is QuickCommand.Device -> when (cmd.action) {
            is DeviceAction.Torch, is DeviceAction.Volume, is DeviceAction.Panel -> Kind.SETTINGS
            is DeviceAction.Media -> Kind.MEDIA
            is DeviceAction.Message -> Kind.MESSAGES
            is DeviceAction.Navigate, is DeviceAction.OpenIn, is DeviceAction.OpenSite -> Kind.APPS
            is DeviceAction.Share, is DeviceAction.ShowNumber -> Kind.SHARE
            else -> null
        }
        else -> null
    }

    /** Whether [cmd] waits for a yes under the user's choices ([askKinds] holds Kind names). */
    fun asks(cmd: QuickCommand, askKinds: Set<String>): Boolean = kindOf(cmd)?.name?.let { it in askKinds } == true

    /** The question shown and spoken instead of doing it. */
    fun question(said: String): String {
        val what = said.trim().trimEnd('.', '!', '?', ' ').ifEmpty { "bunu" }
        return "Önce soruyorum: \"$what\" yapayım mı?"
    }
}
