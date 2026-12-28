package io.github.ahmetdurmus1218.jarvis.gate

import okhttp3.CertificatePinner

/**
 * Certificate pins (SHA-256 of SubjectPublicKeyInfo) for every allowed host, captured from the live
 * chains by tools/probe.py on 2026-11-02 and cross-checked against the system CA store.
 * We pin the CA keys (roots + current intermediates), not leaf certificates, so routine leaf
 * renewals keep working. If a host changes CA, downloads fail closed until Kapı is updated.
 */
object Pins {
    private const val AMAZON_ROOT_CA_1 = "sha256/++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI="
    private const val AMAZON_ROOT_CA_2 = "sha256/f0KW/FtqTjs108NpYj42SrGvOB2PpxIVM8nWxjPqJGE="
    private const val AMAZON_ROOT_CA_3 = "sha256/NqvDJlas/GRcYbcWE8S/IceH9cq77kg0jVhZeAPXq8k="
    private const val AMAZON_ROOT_CA_4 = "sha256/9+ze1cZgR9KO1kZrVDxA4HQ6voHRCSVNz4RdTCx4U8U="
    private const val AMAZON_RSA_2048_M01 = "sha256/DxH4tt40L+eduF6szpY6TONlxhZhBd+pJ9wbHlQ2fuw="

    private const val ISRG_ROOT_X1 = "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M="
    private const val ISRG_ROOT_X2 = "sha256/diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI="
    private const val ISRG_ROOT_YR = "sha256/fk6IOKit1ild5647BH06ujSIq5XbCgqlbYl6ANhhi88="
    private const val LE_YR1 = "sha256/LoMHBotttiDko50Gi13uXW71eIy7LAttI+rYT8wXF4w="
    private const val LE_YR2 = "sha256/nWN7PSep5XDQdge5zK24CnCRXHr3KvzhKEGxsdqCX9E="
    // Let's Encrypt's 2025 hierarchy, captured from the Kiwix mirrors on 2026-12-06.
    private const val ISRG_ROOT_YE = "sha256/sCkq5UWXjg+7mKu9lMhhYF5bGLsy7VI/UNW3tccdR7w="
    private const val LE_YE1 = "sha256/brzvtCELCIZUo4sD/qPX0ccRtPsd3DY6RfmxpOU9oB4="
    private const val LE_YE2 = "sha256/s/tdAOmUzd8syaTuqfgGvFcn6DzA5Cmb+Vby1ST+U3Y="
    private const val LE_YE3 = "sha256/ppiiCCS+BOR6GjPE+kiHMb6SAR8jox6QDiyibJwqz84="
    private const val LE_YR3 = "sha256/UaqofZhLVZrGnpKfiIoCLYMuCJ/026CkErUQG8pLx5k="

    private const val SECTIGO_ROOT_E46 = "sha256/sLVjNUaFYfW7n6EtgBeEpjOlcnBdNPMrZDRF36iwBdE="
    private const val SECTIGO_ROOT_R46 = "sha256/Douxi77vs4G+Ib/BogbTFymEYq0QSFXwSgVCaZcI09Q="
    private const val SECTIGO_DV_E36 = "sha256/ZSagvDzjltLkewXEBuDxIzpW/dpVw1Juvvmd0hhkzdY="
    private const val USERTRUST_ECC = "sha256/ICGRfpgmOUXIWcQ/HXPLQTkFPEFPoDyjvH7ohhQpjzs="
    private const val USERTRUST_RSA = "sha256/x4QzPSC810K5/cMjb05Qm4k3Bw5zBn4lTdO/nEW/Td4="

    // Google Trust Services roots (storage.googleapis.com), from the JDK trust store on 2026-11-03.
    private const val GTS_ROOT_R1 = "sha256/hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc="
    private const val GTS_ROOT_R3 = "sha256/QXnt2YHvdHR3tJYmQIr0Paosp6t/nggsEGD4QJZ3Q0g="
    private const val GTS_ROOT_R4 = "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c="

    // Wikimedia (tr.wikipedia.org) is served with DigiCert and Let's Encrypt certificates (earlier
    // GlobalSign). Root keys computed from the system trust store on 2026-11-03; DigiCert Global Root
    // CA and GlobalSign Root CA (R1) are no longer in that store, so their widely published pins are
    // used for phones whose chains still end there.
    private const val DIGICERT_GLOBAL_ROOT_CA = "sha256/r/mIkG3eEpVdm+u/ko/cwxzOMo1bk4TyHIlByibiA5E="
    private const val DIGICERT_GLOBAL_ROOT_G2 = "sha256/i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY="
    private const val DIGICERT_GLOBAL_ROOT_G3 = "sha256/uUwZgwDOxcBXrQcntwu+kYFpkiVkOaezL0WYEZ3anJc="
    private const val DIGICERT_TLS_ECC_P384_G5 = "sha256/oC+voZLIy4HLE0FVT5wFtxzKKokLDRKY1oNkfJYe+98="
    private const val DIGICERT_TLS_RSA4096_G5 = "sha256/ape1HIIZ6T5d7GS61YBs3rD4NVvkfnVwELcCRW4Bqv0="
    private const val GLOBALSIGN_R1 = "sha256/K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q="
    private const val GLOBALSIGN_R3 = "sha256/cGuxAXyFXFkWm61cF4HPWX8S0srS9j0aSqN0k4AP+4A="
    private const val GLOBALSIGN_R6 = "sha256/aCdH+LpiG4fN07wpXtXKvOciocDANj0daLOJKNJ4fx4="
    private const val GLOBALSIGN_ECC_R4 = "sha256/CLOmM1/OXvSPjw5UOYbAf9GKOxImEp9hhku9W90fHMk="
    private const val GLOBALSIGN_ECC_R5 = "sha256/fg6tdrtoGdwvVFEahDVPboswe53YIFjqbABPAdndpd8="
    private const val GLOBALSIGN_R46 = "sha256/rn+WLLnmp9v3uDP7GPqbcaiRdd+UnCMrap73yz3yu/w="
    private const val GLOBALSIGN_E46 = "sha256/4EoCLOMvTM8sf2BGKHuCijKpCfXnUUR/g/0scfb9gXM="

    private val WIKIMEDIA = arrayOf(
        DIGICERT_GLOBAL_ROOT_CA, DIGICERT_GLOBAL_ROOT_G2, DIGICERT_GLOBAL_ROOT_G3, DIGICERT_TLS_ECC_P384_G5, DIGICERT_TLS_RSA4096_G5,
        GLOBALSIGN_R1, GLOBALSIGN_R3, GLOBALSIGN_R6, GLOBALSIGN_ECC_R4, GLOBALSIGN_ECC_R5, GLOBALSIGN_R46, GLOBALSIGN_E46,
        ISRG_ROOT_X1, ISRG_ROOT_X2, ISRG_ROOT_YR, LE_YR1, LE_YR2, ISRG_ROOT_YE, LE_YE1, LE_YE2, LE_YE3, LE_YR3,
    )

    private val GOOGLE = arrayOf(GTS_ROOT_R1, GTS_ROOT_R3, GTS_ROOT_R4)
    private val NEWS by lazy { (WIKIMEDIA + SECTIGO + AMAZON + GOOGLE).distinct().toTypedArray() }
    private val AMAZON = arrayOf(AMAZON_ROOT_CA_1, AMAZON_ROOT_CA_2, AMAZON_ROOT_CA_3, AMAZON_ROOT_CA_4, AMAZON_RSA_2048_M01)
    private val LETS_ENCRYPT = arrayOf(ISRG_ROOT_X1, ISRG_ROOT_X2, ISRG_ROOT_YR, LE_YR1, LE_YR2, ISRG_ROOT_YE, LE_YE1, LE_YE2, LE_YE3, LE_YR3)
    private val SECTIGO = arrayOf(SECTIGO_ROOT_E46, SECTIGO_ROOT_R46, SECTIGO_DV_E36, USERTRUST_ECC, USERTRUST_RSA)

    /** github.com went from Sectigo to Let's Encrypt on 2026-12-26; its file hosts were there before (D154). */
    private val GITHUB = SECTIGO + LETS_ENCRYPT

    val pinner: CertificatePinner = CertificatePinner.Builder()
        .add("huggingface.co", *AMAZON)
        .add("**.huggingface.co", *AMAZON)
        .add("hf.co", *AMAZON)
        .add("**.hf.co", *AMAZON)
        .add("download.kiwix.org", *LETS_ENCRYPT)
        .add("**.download.kiwix.org", *LETS_ENCRYPT)
        .add("wi.mirror.driftle.ss", *LETS_ENCRYPT)
        .add("ny.mirror.driftle.ss", *LETS_ENCRYPT)
        .add("ftp.nluug.nl", *LETS_ENCRYPT)
        .add("mirrors.dotsrc.org", *LETS_ENCRYPT)
        .add("dumps.wikimedia.org", *WIKIMEDIA)
        .add("github.com", *GITHUB)
        .add("objects.githubusercontent.com", *GITHUB)
        .add("release-assets.githubusercontent.com", *GITHUB)
        .add("storage.googleapis.com", *GOOGLE)
        .add("tr.wikipedia.org", *WIKIMEDIA)
        // BBC Türkçe's RSS (the day's headlines, since 1.3): served through CDNs whose CA can change,
        // so the widely used public roots are pinned (an unknown CA still fails closed).
        .add("feeds.bbci.co.uk", *NEWS)
        .build()
}
