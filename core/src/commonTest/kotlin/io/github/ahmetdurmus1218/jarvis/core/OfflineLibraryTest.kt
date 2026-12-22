package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.device.CallSafety
import io.github.ahmetdurmus1218.jarvis.core.emergency.Emergency
import io.github.ahmetdurmus1218.jarvis.core.knowledge.SearchTerms
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiAraTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiOkuTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBook
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimLibrary
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.StorageCheck
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The multi-book offline library, the storage rules and the emergency screen (HAS_Disk ideas in Rick). */
class OfflineLibraryTest {

    /** A tiny ZIM: [pages] path → (title, html body); [ready] says whether its file is "installed". */
    private class Book(val pages: Map<String, Pair<String, String>>, var ready: Boolean = true) : ZimBackend {
        val opened = mutableListOf<String>()
        override fun isReady() = ready
        override suspend fun titleSearch(query: String, limit: Int) =
            pages.filter { Turkish.normalize(it.value.first).contains(Turkish.normalize(query)) }.map { WikiHit(it.value.first, it.key) }.take(limit)
        override suspend fun fullTextSearch(query: String, limit: Int) =
            pages.filter { Turkish.normalize(it.value.second).contains(Turkish.normalize(query)) }.map { WikiHit(it.value.first, it.key) }.take(limit)
        override suspend fun article(path: String) = pages[path]?.let { opened += path; "<html><body><p>${it.second}</p></body></html>" to it.first }
    }

    private val wikipedia = Book(
        mapOf(
            "Yanık" to ("Yanık" to "Yanık, deride ısı ile oluşan hasardır."),
            "Ankara" to ("Ankara" to "Ankara Türkiye'nin başkentidir."),
        ),
    )
    private val health = Book(
        mapOf(
            "Burn" to ("Burn" to "A burn is an injury to skin. Cool the burn with running water."),
            "Yanık" to ("Yanık" to "MDWiki Turkish redirect page."),
        ),
    )
    private val repair = Book(mapOf("Telefon_ekranı" to ("Telefon ekranı değişimi" to "Ekran nasıl değişir.")), ready = false)

    private fun library() = ZimLibrary(
        listOf(
            ZimBook("wiki-tr", "Türkçe Wikipedia", wikipedia),
            ZimBook("kitap-saglik", "Sağlık: MDWiki", health),
            ZimBook("kitap-tamir", "Tamir: iFixit", repair),
        ),
    )

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun input(vararg kv: Pair<String, Any>) = JsonObject(kv.associate { (k, v) -> k to (if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString())) })

    @Test
    fun wikipediaKeepsPlainPathsAndOtherBooksArePrefixed() = runTest {
        val lib = library()
        val hits = lib.titleSearch("yanık", 10)
        assertEquals(listOf("Yanık", "@kitap-saglik/Yanık"), hits.map { it.path }, "Wikipedia's paths stay as before; other books carry their id")
        assertEquals(listOf("Türkçe Wikipedia", "Sağlık: MDWiki"), hits.map { it.source })
        assertEquals("Sağlık: MDWiki", lib.labelOf("@kitap-saglik/Burn"))
        assertEquals("Türkçe Wikipedia", lib.labelOf("Ankara"))
        assertNull(lib.labelOf("@yok-boyle-kitap/X"))
    }

    @Test
    fun articlesOpenFromTheRightBook() = runTest {
        val lib = library()
        assertEquals("Burn", lib.article("@kitap-saglik/Burn")?.second)
        assertEquals(listOf("Burn"), health.opened)
        assertEquals("Ankara", lib.article("Ankara")?.second)
        assertNull(lib.article("@kitap-saglik/Ankara"), "a path only opens in its own book")
        assertNull(lib.article("@kitap-tamir/Telefon_ekranı"), "a book that is not installed is not opened")
    }

    @Test
    fun booksThatAreNotInstalledAreLeftOutUntilTheyAre() = runTest {
        val lib = library()
        assertEquals(listOf("Türkçe Wikipedia", "Sağlık: MDWiki"), lib.installed().map { it.label })
        assertTrue(lib.titleSearch("ekran", 5).isEmpty())
        repair.ready = true // the download finished while Rick runs
        assertEquals("@kitap-tamir/Telefon_ekranı", lib.titleSearch("ekran", 5).single().path)
        assertTrue(lib.isReady())
        assertFalse(ZimLibrary(listOf(ZimBook("wiki-tr", "Türkçe Wikipedia", Book(emptyMap(), ready = false)))).isReady())
    }

    @Test
    fun anExactTitleFromAnyBookComesFirstAndBooksTakeTurns() = runTest {
        val lib = library()
        val hits = lib.fullTextSearch("burn", 5)
        assertEquals("@kitap-saglik/Burn", hits.first().path, "exact title match first, even from a second book")
        val mixed = lib.fullTextSearch("a", 3)
        assertEquals(setOf("Türkçe Wikipedia", "Sağlık: MDWiki"), mixed.map { it.source }.toSet(), "one big book cannot push the others out")
    }

    @Test
    fun wikiToolsNameTheBookTheyReadFrom() = runTest {
        val wiki = Wikipedia(library())
        val ara = json(WikiAraTool(wiki).run(input("sorgu" to "Burn")).text)
        val first = ara["sonuclar"]!!.jsonArray.first().jsonObject
        assertEquals("@kitap-saglik/Burn", first["yol"]!!.jsonPrimitive.content)
        assertEquals("Sağlık: MDWiki", first["kitap"]!!.jsonPrimitive.content)
        assertEquals("Sağlık: MDWiki", ara["kaynak"]!!.jsonPrimitive.content)
        assertEquals("Sağlık: MDWiki", ara["ilk_makale"]!!.jsonObject["kitap"]!!.jsonPrimitive.content)
        assertTrue("running water" in ara["ilk_makale"]!!.jsonObject["metin"]!!.jsonPrimitive.content)

        val oku = json(WikiOkuTool(wiki).run(input("yol" to "@kitap-saglik/Burn")).text)
        assertEquals("Burn", oku["baslik"]!!.jsonPrimitive.content)
        assertEquals("Sağlık: MDWiki", oku["kitap"]!!.jsonPrimitive.content)
        assertEquals(listOf("Türkçe Wikipedia", "Sağlık: MDWiki"), wiki.installedBooks())
    }

    @Test
    fun turkishWordsFindTheirEnglishSearchTerms() {
        assertEquals("burn", SearchTerms.toEnglish("yanık"))
        assertEquals("burn", SearchTerms.toEnglish("yanığa ne yapılır"), "suffix and k→ğ softening")
        assertEquals("bleeding", SearchTerms.toEnglish("kanamada"))
        assertEquals("bone fracture", SearchTerms.toEnglish("kırığı"))
        assertEquals("water purification", SearchTerms.toEnglish("su arıtma"), "the longer phrase wins over \"su\"")
        assertEquals("emergency kit", SearchTerms.toEnglish("deprem çantası"))
        assertEquals("first aid snakebite", SearchTerms.toEnglish("ilk yardım yılan ısırığı"))
        assertNull(SearchTerms.toEnglish("Atatürk"), "unknown words give no English search")
        assertNull(SearchTerms.toEnglish("derin yarar"), "short stems do not swallow other words (deri/derin, yara/yarar)")
        assertNull(SearchTerms.toEnglish("sus"), "\"su\" only matches exactly")
    }

    @Test
    fun englishBooksAreSearchedWithEnglishWords() = runTest {
        val turkishOnly = Book(mapOf("Yanık" to ("Yanık" to "Yanık, deride hasardır.")))
        val english = Book(mapOf("Burn" to ("Burn" to "A burn is an injury to skin.")))
        val lib = ZimLibrary(
            listOf(
                ZimBook("wiki-tr", "Türkçe Wikipedia", turkishOnly),
                ZimBook("kitap-saglik", "Sağlık: MDWiki", english, english = true),
            ),
        )
        val hits = lib.titleSearch("yanığa", 5)
        assertEquals(listOf("@kitap-saglik/Burn"), hits.map { it.path }, "the Turkish book gets the Turkish word, the English book \"burn\"")
        assertEquals(listOf("Yanık", "@kitap-saglik/Burn"), lib.titleSearch("yanık", 5).map { it.path })
        assertEquals(listOf("@kitap-saglik/Burn"), lib.titleSearch("burn", 5).map { it.path }, "an English query (from the model) still works")
        val wiki = Wikipedia(lib)
        val ara = json(WikiAraTool(wiki).run(input("sorgu" to "yanığa ne yapmalıyım?")).text)
        assertTrue(ara["sonuclar"]!!.jsonArray.any { it.jsonObject["yol"]!!.jsonPrimitive.content == "@kitap-saglik/Burn" })
    }

    @Test
    fun libraryIsBuiltFromTheLockWithWikipediaFirst() {
        fun zim(id: String, group: String, title: String, file: String) = LockedItem(
            id, "zim", listOf("android"), title, group, "https://mirror.download.kiwix.org/zim/x/$file", "mirror.download.kiwix.org",
            file, 1, "0".repeat(64), "2026-11", "kiwix:$file",
        )
        val items = listOf(
            zim("kitap-saglik-mdwiki", "kitap-saglik", "Sağlık: MDWiki tıp ansiklopedisi (İngilizce)", "mdwiki_en_all_maxi_2025-11.zim"),
            zim("wiki-tr-nopic", "wiki-tr", "Türkçe Wikipedia (resimsiz)", "wikipedia_tr_all_nopic_2026-09.zim"),
        )
        val seen = mutableListOf<String>()
        val lib = ZimLibrary.of(items) { seen += it.id; Book(emptyMap()) }
        assertEquals(listOf("wiki-tr-nopic", "kitap-saglik-mdwiki"), seen, "the Turkish Wikipedia is the first book (plain paths)")
        assertEquals(listOf("Türkçe Wikipedia", "Sağlık: MDWiki tıp ansiklopedisi"), lib.installed().map { it.label })
        assertEquals(listOf(false, true), lib.installed().map { it.english }, "Kiwix's _en_ marks an English book")
    }

    @Test
    fun theBundledLockStillHasTheTurkishWikipedia() {
        val zims = ModelRegistry.bundled.lock.items.filter { it.kind == "zim" }
        assertTrue(zims.any { it.group == ZimLibrary.WIKIPEDIA_GROUP })
        assertEquals(zims.size, zims.map { it.group }.distinct().size, "one ZIM per book")
    }

    @Test
    fun downloadsNeverFillTheDevice() {
        val gb = 1_000_000_000L
        assertTrue(StorageCheck.fits(free = 10 * gb, needed = 4 * gb))
        assertFalse(StorageCheck.fits(free = 4 * gb, needed = 3_700_000_000L), "1 GB stays free for the phone")
        assertTrue(StorageCheck.fits(free = 0, needed = 4 * gb), "unknown free space never blocks")
        assertEquals(700_000_000L, StorageCheck.shortfall(free = 4 * gb, needed = 3_700_000_000L))
        assertTrue("3,7 GB gerekiyor" in StorageCheck.notEnoughText(4 * gb, 3_700_000_000L))
        assertNotNull(StorageCheck.lowWarning(1_500_000_000L))
        assertNull(StorageCheck.lowWarning(5 * gb))
        assertNull(StorageCheck.lowWarning(0), "unknown is not low")
    }

    @Test
    fun emergencyScreenOpensByVoice() {
        for (said in listOf("acil durum", "Rick, acil durum", "ilk yardım", "Deprem oldu!", "SOS", "acil durum ekranını aç", "gaz kokusu var", "Rick, gaz kokusu alıyorum!", "karbonmonoksit zehirlenmesi", "sobadan zehirlendik")) {
            assertEquals(QuickCommand.Emergency, QuickCommandRouter.route(said), said)
        }
        assertEquals(null, QuickCommandRouter.route("ilk yardım çantasında ne olmalı"), "a real question still goes to the assistant")
    }

    /** The rules a wrong word could turn into harm: they are checked, not only written (D144). */
    @Test
    fun emergencyTextSaysTheLifeSavingPartsRight() {
        fun section(word: String) = Emergency.sections.single { it.title.startsWith(word) }.steps.joinToString("\n")
        for (gas in listOf(section("Gaz kokusu"), section("Deprem sonrası").lines().single { it.startsWith("Gaz kokusu varsa") })) {
            for (must in listOf("gaz vanasını kapat", "pencereleri aç", "binadan hemen çık", "ibrit", "şalter", "187", "112")) {
                assertTrue(gas.contains(must, ignoreCase = true), "gas: $must")
            }
            assertFalse(Regex("elektriği (de )?kapat").containsMatchIn(gas), "no switch is touched while gas is smelled")
        }
        assertTrue(section("Deprem sonrası").lines().single { it.contains("şalterini kapat") }.startsWith("Gaz kokusu yoksa"))
        val co = section("Karbonmonoksit")
        for (must in listOf("baş ağrısı", "temiz hava", "112", "havalandırma", "jeneratör", "yatmadan önce")) assertTrue(must in co, "co: $must")
        val water = section("İçme suyu")
        for (must in listOf("%5–9", "2 damla", "30 dakika", "kimyasalları temizlemez", "parfümlü")) assertTrue(must in water, "water: $must")
        assertTrue(Emergency.sections.first().title.startsWith("Deprem"), "the first section is still the earthquake")
    }

    @Test
    fun emergencyNumbersOnlyOpenTheDialer() {
        assertEquals("112", Emergency.numbers.first().number)
        for (n in Emergency.numbers) assertEquals(CallSafety.Kind.EMERGENCY, CallSafety.kind(n.number, fromContacts = false), n.number)
        assertTrue(Emergency.sections.size >= 5)
        assertTrue(Emergency.sections.all { it.steps.isNotEmpty() && it.title.isNotBlank() })
        assertTrue("112" in Emergency.DISCLAIMER)
    }
}
