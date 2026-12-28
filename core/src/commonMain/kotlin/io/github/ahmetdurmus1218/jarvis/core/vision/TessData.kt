package io.github.ahmetdurmus1218.jarvis.core.vision

/**
 * The language files Tesseract reads with (tessdata_fast 4.1.0, Apache-2.0), with their SHA-256. The same as
 * tessdataPins in build.gradle.kts, which puts them into both apps (D119, more languages in D152).
 */
object TessData {
    val PINS: Map<String, String> = mapOf(
        "tur.traineddata" to "7393381111e1152420fc4092cb44eef4237580d21b92bf30d7d221aad192c6b7",
        "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "ara.traineddata" to "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729",
        "chi_sim.traineddata" to "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730",
        "deu.traineddata" to "19d219bbb6672c869d20a9636c6816a81eb9a71796cb93ebe0cb1530e2cdb22d",
        "ell.traineddata" to "4fba8a0b461038d51f1c20d043d4f2ac38c4e778f1b90830847f7bd8fa3ba726",
        "fas.traineddata" to "db1c0a91208aff00d3cf1ed2c1d23f76419afd5f024688b4f71adc3f2ce4a505",
        "fra.traineddata" to "ced037562e8c80c13122dece28dd477d399af80911a28791a66a63ac1e3445ca",
        "ita.traineddata" to "b8f89e1e785118dac4d51ae042c029a64edb5c3ee42ef73027a6d412748d8827",
        "jpn.traineddata" to "1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d",
        "kor.traineddata" to "6b85e11d9bbf07863b97b3523b1b112844c43e713df8b66418a081fd1060b3b2",
        "por.traineddata" to "c4932b937207a9514b7514d518b931a99938c02a28a5a5a553f8599ed58b7deb",
        "rus.traineddata" to "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225",
        "spa.traineddata" to "6f2e04d02774a18f01bed44b1111f2cd7f3ba7ac9dc4373cd3f898a40ea6b464",
    )

    /** The files for "tur+eng". */
    fun files(langs: String): List<String> = langs.split('+').map { "$it.traineddata" }
}
