package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.scene.SkyTopic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkyTopicTest {
    @Test
    fun aWorldIsSeenWhenItIsAskedAbout() {
        val asked = mapOf(
            "Mars'ın kaç uydusu var?" to SkyTopic.MARS, "MARS'TA HAYAT VAR MI" to SkyTopic.MARS, "marsa kim gitti" to SkyTopic.MARS,
            "Satürn'ün halkaları neden yapılmış?" to SkyTopic.SATURN, "Jüpiter ne kadar büyük?" to SkyTopic.JUPITER,
            "Dünya'nın çevresi kaç km?" to SkyTopic.EARTH, "Güneş'in yüzeyi ne kadar sıcak?" to SkyTopic.SUN, "güneş ne kadar sıcak" to SkyTopic.SUN,
            "Ay'a ilk kim gitti?" to SkyTopic.MOON, "ayın yüzeyi nasıl" to SkyTopic.MOON, "Neptün nerede" to SkyTopic.NEPTUNE, "merkür ile venüs arası" to SkyTopic.MERCURY,
        )
        asked.forEach { (q, t) -> assertEquals(t, SkyTopic.of(q), q) }
    }

    @Test
    fun anythingElseIsNot() = listOf(
        "Bu ay kaç gün çekiyor?", "ayın kaçı bugün", "güneş gözlüğü öner", "güneş kremi nedir", "dünya kupasını kim kazandı", "marş çalıyor mu", "Ayşe kaç yaşında",
        "saturnin diye bir isim", "aydınlatma nasıl yapılır", "", "merhaba",
    ).forEach { assertNull(SkyTopic.of(it), it) }
}
