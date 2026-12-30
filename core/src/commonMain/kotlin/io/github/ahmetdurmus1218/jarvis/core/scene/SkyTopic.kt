package io.github.ahmetdurmus1218.jarvis.core.scene

/**
 * The world in the sky a question is about (D159): the galaxy of a waiting answer then gathers into it. Only plain
 * mentions count; a word that is usually something else ("ay" as a month, "güneş gözlüğü") never does.
 * [moons]: the names shown on its small companions, only the well-known ones.
 */
enum class SkyTopic(val art: String, val label: String, val moons: List<String> = emptyList()) {
    MERCURY("merkur", "Merkür"),
    VENUS("venus", "Venüs"),
    EARTH("dunya", "Dünya", listOf("Ay")),
    MOON("ay", "Ay"),
    MARS("mars", "Mars", listOf("Phobos", "Deimos")),
    JUPITER("jupiter", "Jüpiter", listOf("Io", "Europa", "Ganymede", "Callisto")),
    SATURN("saturn", "Satürn"),
    URANUS("uranus", "Uranüs"),
    NEPTUNE("neptun", "Neptün"),
    SUN("gunes", "Güneş"),
    ;

    companion object {
        private const val END = "(?:['’]?(?:[ıiuü]n|n[ıiuü]n|[yn]?[ıiuüae]|[dt][ea]n?|l[ae]|yl[ae]))?"
        private val rules: List<Pair<SkyTopic, Regex>> = listOf(
            SUN to Regex("güneş sistemi|güneş(?:['’]?(?:in|e|te|ten))? (?:kaç|ne kadar|nasıl|uzaklığı|sıcaklığı|yüzeyi|çapı|kütlesi|lekesi|lekeleri|patlaması)|güneş['’](?:in|e|te|ten|i)|güneş tutulması"),
            MOON to Regex("ay['’](?:ın|a|da|dan|ı) |ay (?:yüzeyi|tutulması|yürüyüşü|görevi)|ay[ıa] (?:ilk|kim|in|yüzey|çap|uzaklı|evre)|ayın (?:yüzeyi|çapı|uzaklığı|evreleri|kütlesi|karanlık yüzü)|dolunay"),
            EARTH to Regex("dünya(?:['’]?(?:nın|ya|da|dan|yı))? (?:kaç|ne kadar|nasıl oluş|yaşı|çapı|kütlesi|çevresi|yarıçapı|atmosferi|çekirdeği|güneş|yuvarlak|gezegeni)|dünya (?:gezegeni|kendi etrafında)|dünya['’](?:nın|ya|da|dan|yı)"),
            MARS to Regex("mars$END"), VENUS to Regex("venüs$END"), JUPITER to Regex("jüpiter$END"), SATURN to Regex("satürn$END"),
            URANUS to Regex("uranüs$END"), NEPTUNE to Regex("neptün$END"), MERCURY to Regex("merkür$END"),
        )

        /** The first world named in [question]; null when it is about something else. */
        fun of(question: String): SkyTopic? {
            val q = " " + question.replace('I', 'ı').replace('İ', 'i').lowercase().replace(Regex("\\s+"), " ") + " "
            return rules.mapNotNull { (t, r) -> Regex("(?<![\\p{L}])(?:${r.pattern})(?![\\p{L}])").find(q)?.let { t to it.range.first } }.minByOrNull { it.second }?.first
        }
    }
}
