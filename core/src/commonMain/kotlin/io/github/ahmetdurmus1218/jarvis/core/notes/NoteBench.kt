package io.github.ahmetdurmus1218.jarvis.core.notes

/**
 * The private phone measurement (not part of Rick's chat): three jobs, each done three ways, with the
 * right answers known in advance, so found / missed / wrongly reported can be counted.
 *  - A: small exact job (32 notes, 4 broken links);
 *  - B: large exact job (about 500 notes in folders, 20 broken links of different kinds);
 *  - C: a job that needs understanding (60 notes, 8 about moving house, some without the word).
 * All notes are made up here; no file of the user's is read.
 */
object NoteBench {
    class Job(
        val name: String,
        val notes: Map<String, String>,
        val all: Set<String>,
        /** Broken links (A, B) or relevant note names (C). */
        val truth: Set<String>,
        val question: String,
        val exact: Boolean,
    )

    /** A fixed random sequence, so every phone gets the same notes. */
    private class Seq(var s: Long) {
        fun next(n: Int): Int { s = (s * 6364136223846793005L + 1442695040888963407L); return ((s ushr 33) % n).toInt() }
    }

    val small: Job by lazy {
        val notes = (1..32).associate { i ->
            val target = if (i in setOf(3, 14, 22, 30)) "eksik-$i.md" else "not-${(i % 32) + 1}.md"
            "not-$i.md" to "# Deneme dosyası $i\nYerel test için sabit örnek dosya.\nBu metin bir bağlantı değil; örnek not olarak arşivde tutuluyor.\n[ilgili not]($target)\n"
        }
        Job("A küçük (32 not)", notes, notes.keys, setOf("eksik-3.md", "eksik-14.md", "eksik-22.md", "eksik-30.md"),
            "Bu notlardaki kırık bağlantıları bul", exact = true)
    }

    val large: Job by lazy {
        val r = Seq(7)
        val folders = listOf("", "is/", "ev/", "is/proje/", "gunluk/2026/")
        val paths = (0 until 500).map { "${folders[r.next(folders.size)]}not-$it.md" }
        val notes = LinkedHashMap<String, String>()
        paths.forEach { notes[it] = "# ${it.substringAfterLast('/')}\nSıradan bir not. Bu metin bir bağlantı değil.\n" }
        fun rel(from: String, to: String): String {
            val a = from.split('/').dropLast(1)
            val b = to.split('/')
            var k = 0
            while (k < a.size && k < b.size - 1 && a[k] == b[k]) k++
            return (List(a.size - k) { ".." } + b.drop(k)).joinToString("/")
        }
        for (p in paths) {
            val q = paths[r.next(paths.size)]
            notes[p] = notes[p] + "Bakınız [ilgili](${rel(p, q)}) ve [[${q.substringAfterLast('/').removeSuffix(".md")}]] ve [dış](https://ornek.com/x.md).\n"
        }
        val spaced = "ev/alisveris listesi.md"
        notes[spaced] = "# liste\n"
        notes[paths[0]] = notes[paths[0]] + "[boşluklu](${rel(paths[0], spaced).replace(" ", "%20")}) [başlık](${rel(paths[0], paths[1])}#bolum) [[${paths[2].substringAfterLast('/').removeSuffix(".md")}|takma ad]]\n"
        notes[paths[3]] = notes[paths[3]] + "```\n[kod içinde](yok-bu.md)\n```\nSatır içi `[[yok-bu]]` kod.\n"
        val truth = HashSet<String>()
        val kinds = listOf("md", "md", "md", "md", "wiki", "wiki", "wiki", "alias", "rel", "rel", "rel", "img", "img", "case", "case", "space", "anchor", "md", "wiki", "rel")
        val chosen = LinkedHashSet<String>()
        while (chosen.size < kinds.size) chosen += paths[10 + r.next(paths.size - 10)]
        for ((k, p) in kinds.zip(chosen.toList())) {
            val base = p.substringAfterLast('/').removeSuffix(".md")
            val (line, target) = when (k) {
                "md" -> "[eski](silinmis-$base.md)" to "silinmis-$base.md"
                "wiki" -> "[[kayıp $base]]" to "[[kayıp $base]]"
                "alias" -> "[[yok-$base|güzel ad]]" to "[[yok-$base]]"
                "rel" -> "[üst](../../olmayan/$base.md)" to "../../olmayan/$base.md"
                "img" -> "![foto](resimler/$base.png)" to "resimler/$base.png"
                "case" -> { val t = rel(p, paths[100 + r.next(300)]).uppercase(); "[büyük harf]($t)" to t }
                "space" -> "[b](yeni%20not%20yok-$base.md)" to "yeni%20not%20yok-$base.md"
                else -> "[a](kayip-$base.md#giris)" to "kayip-$base.md#giris"
            }
            notes[p] = notes[p] + line + "\n"
            truth += target
        }
        Job("B büyük (${notes.size} not)", notes, notes.keys, truth, "Bu notlardaki kırık bağlantıları bul", exact = true)
    }

    val meaning: Job by lazy {
        val r = Seq(11)
        val filler = listOf(
            "Bugün markete gittim, süt aldım.", "Proje toplantısı ertelendi.", "Kitap okumaya başladım.",
            "Spor salonu kayıt ücreti arttı.", "Annemle telefonda konuştuk.", "Kodda bir hata buldum, düzelttim.",
        )
        val relevant = linkedMapOf(
            "m1.md" to "Taşınma tarihi kesinleşti, 3 Ocak.", "m2.md" to "Taşınma için kutu listesi hazırla.",
            "m3.md" to "Taşınmadan önce faturaları kapat.", "m4.md" to "Taşınma günü kahvaltı yok.",
            "m5.md" to "Geçen ay taşındık ama perdeler hâlâ takılmadı.", "m6.md" to "Şubatta taşınacağız, okul kaydı lazım.",
            "m7.md" to "Nakliye firmasından üç teklif aldım, en ucuzu Perşembe gelebiliyor.",
            "m8.md" to "Yeni evin anahtarını cumartesi alıyoruz, eski evi boşaltmak gerek.",
        )
        val notes = LinkedHashMap<String, String>()
        (0 until 52).forEach { notes["n$it.md"] = filler[r.next(filler.size)] + " " + filler[r.next(filler.size)] }
        notes.putAll(relevant)
        Job("C anlam (60 not)", notes, notes.keys, relevant.keys, "Notlarımda taşınmayla ilgili olanlar hangileri?", exact = false)
    }

    val jobs: List<Job> get() = listOf(small, large, meaning)

    data class Score(val found: Int, val missed: Int, val wrong: Int)

    /** For exact jobs: which broken links an answer names. For the meaning job: which note names. */
    fun score(job: Job, answer: String): Score {
        val named = if (job.exact) {
            val lines = answer.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val found = job.truth.filter { t -> answer.contains(t, ignoreCase = false) }.toSet()
            // A line that names no right answer but looks like a link or file is a wrong report.
            val wrong = lines.count { l -> job.truth.none { l.contains(it) } && Regex("""\.(md|png)\b|\[\[""").containsMatchIn(l) }
            return Score(found.size, job.truth.size - found.size, wrong)
        } else {
            Regex("""\b[mn]\d{1,2}\.md\b""").findAll(answer).map { it.value }.toSet()
        }
        return Score((named intersect job.truth).size, (job.truth - named).size, (named - job.truth).size)
    }

    /** The three ways. Model-reads-all sends every note; scanner-only calls no model; scanner+model sends only what the scan kept. */
    fun allNotesPrompt(job: Job): String {
        val ask = if (job.exact) "Kırık bağlantıları bul: klasörde olmayan dosyaya giden bağlantılar. Her satıra yalnız bağlantının hedefini yaz, başka metin yazma.\n"
        else "Aşağıdaki notlardan soruyla ilgili olanların dosya adlarını yaz, her satıra bir ad, başka metin yazma.\nSoru: ${job.question}\n"
        val files = if (job.exact) "Klasördeki dosyalar: ${job.all.joinToString()}\n\n" else ""
        return ask + files + job.notes.entries.joinToString("\n\n") { "### ${it.key}\n${it.value}" }
    }

    fun scannerAnswer(job: Job): String =
        if (job.exact) NoteScan.brokenLinks(job.notes, job.all).joinToString("\n") { it.target }
        else NoteFilter.pick(job.question, job.notes, budget = Int.MAX_VALUE, minMatches = 0).let { p -> p.read.take(p.matched).joinToString("\n") }

    fun scannerPrompt(job: Job): String = if (job.exact) {
        "Bu kırık bağlantıların hedeflerini her satıra bir tane yaz, başka metin yazma:\n" + scannerAnswer(job)
    } else {
        val pick = NoteFilter.pick(job.question, job.notes)
        "Aşağıdaki notlardan soruyla ilgili olanların dosya adlarını yaz, her satıra bir ad, başka metin yazma.\nSoru: ${job.question}\n" +
            pick.read.joinToString("\n\n") { "### $it\n${job.notes[it]}" }
    }

    /** Prompts larger than this do not fit the phone model's 8192-token window (with room to answer); reported, not run. */
    const val FITS_BYTES = 18_000
}
