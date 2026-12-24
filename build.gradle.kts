plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

// Single source of truth for the app version: gradle.properties (jarvis.version), overridable from CI
// with -Pjarvis.version=x.y.z (the release workflow passes the tag).
val jarvisVersion: String = providers.gradleProperty("jarvis.version").get()
allprojects { version = jarvisVersion }

subprojects {
    tasks.withType<Test>().configureEach {
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

// ---- Python for the code workshop (D90) ----
// Pyodide (CPython compiled to WebAssembly) runs Python programs inside the closed box on the phone
// and the PC. Its core archive is fetched from Pyodide's GitHub release at build time, checked against
// this SHA-256, and only the runtime's own data files are taken out (never python.exe or the CLI
// scripts in the same archive). Both apps bundle them under workshop/pyodide/.
buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.apache.commons:commons-compress:1.28.0") }
}

val pyodideVersion = "314.0.8"
val pyodideSha256 = "ff3e5f9d9bc8e98ff30b99515535fc24d375994f47a978c61975d653e162ca37"
val pyodideFiles = listOf("pyodide.js", "pyodide.mjs", "pyodide.asm.mjs", "pyodide.asm.wasm", "python_stdlib.zip", "pyodide-lock.json")
val pyodideOut = layout.buildDirectory.dir("generated/pyodide")

val fetchPyodide by tasks.registering {
    description = "Downloads and checks the Pyodide core runtime for the code workshop"
    inputs.property("version", pyodideVersion)
    inputs.property("sha256", pyodideSha256)
    outputs.dir(pyodideOut)
    val cacheDir = file(".gradle/rick-cache")
    val outDir = pyodideOut.map { it.dir("workshop/pyodide").asFile }
    doLast {
        fun sha(f: File): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        val archive = File(cacheDir, "pyodide-core-$pyodideVersion.tar.bz2")
        if (!archive.isFile || sha(archive) != pyodideSha256) {
            cacheDir.mkdirs()
            val url = "https://github.com/pyodide/pyodide/releases/download/$pyodideVersion/pyodide-core-$pyodideVersion.tar.bz2"
            val tmp = File(cacheDir, archive.name + ".part")
            // The server is busy now and then (503): asked again after a pause. What arrives is checked below all the same.
            for (attempt in 1..5) try {
                java.net.URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                break
            } catch (e: java.io.IOException) {
                if (attempt == 5) throw e
                Thread.sleep(attempt * 6_000L)
            }
            val got = sha(tmp)
            if (got != pyodideSha256) { tmp.delete(); throw GradleException("Pyodide archive hash mismatch: $got") }
            tmp.renameTo(archive)
        }
        val out = outDir.get().apply { deleteRecursively(); mkdirs() }
        val wanted = pyodideFiles.associateBy { "pyodide/$it" }
        val found = mutableSetOf<String>()
        org.apache.commons.compress.archivers.tar.TarArchiveInputStream(
            org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(archive.inputStream().buffered()),
        ).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                val name = wanted[e.name.removePrefix("./")] ?: continue
                if (!e.isFile) continue
                File(out, name).outputStream().use { tar.copyTo(it) }
                found += name
            }
        }
        val missing = pyodideFiles - found
        if (missing.isNotEmpty()) throw GradleException("Pyodide archive lacks $missing")
    }
}

// Tesseract's Turkish and English word lists (D119), from tessdata_fast 4.1.0 (Apache-2.0), fetched at build time
// and checked against these SHA-256. Both apps bundle them under tessdata/; nothing is downloaded at run time.
val tessdataPins = mapOf(
    "tur.traineddata" to "7393381111e1152420fc4092cb44eef4237580d21b92bf30d7d221aad192c6b7",
    "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
)
val tessdataOut = layout.buildDirectory.dir("generated/tessdata")

val fetchTessdata by tasks.registering {
    description = "Downloads and checks Tesseract's language files for reading text in photos"
    inputs.property("pins", tessdataPins.toString())
    outputs.dir(tessdataOut)
    val cacheDir = file(".gradle/rick-cache")
    val outDir = tessdataOut.map { it.dir("tessdata").asFile }
    val pins = tessdataPins
    doLast {
        fun sha(f: File): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        val out = outDir.get().apply { mkdirs() }
        for ((name, expected) in pins) {
            val cached = File(cacheDir, "tessdata-fast-4.1.0-$name")
            if (!cached.isFile || sha(cached) != expected) {
                cacheDir.mkdirs()
                val url = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/$name"
                val tmp = File(cacheDir, cached.name + ".part")
                // The server is busy now and then (503): asked again after a pause. What arrives is checked below all the same.
            for (attempt in 1..5) try {
                java.net.URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                break
            } catch (e: java.io.IOException) {
                if (attempt == 5) throw e
                Thread.sleep(attempt * 6_000L)
            }
                val got = sha(tmp)
                if (got != expected) { tmp.delete(); throw GradleException("$name hash mismatch: $got") }
                tmp.renameTo(cached)
            }
            cached.copyTo(File(out, name), overwrite = true)
        }
    }
}

// Zemberek (D122): Turkish word roots for document search, and Turkish letters put back into text typed without them.
// The code is Zemberek 0.17.1 (Java 8, so it runs on Android 12; 0.22 needs Android 16 APIs) from the author's own
// Maven repository; the dictionaries are the current ones from 0.22.0 on Maven Central (read as text, so the
// protobuf-based lexicon.bin and its runtime are not needed). Every file is checked against these SHA-256, then
// slimmed to what Rick uses: no process runner, no binary lexicon, no disambiguation model, and only the
// deasciifier from the normalization jar. Apache-2.0.
val zemberekPins = mapOf(
    "zemberek-core-0.17.1.jar" to "7f26282de8aba4e490566182341e3f5f72fa0b563418db469de8c5d9adfd8a68",
    "zemberek-tokenization-0.17.1.jar" to "19013840de8173eb42afd8af765c83b1b79b7bffa94673266d245bffa43c43c3",
    "zemberek-lm-0.17.1.jar" to "b62a930ff0324e3017768e9acb367d7336067de8964df2456be76718bf703423",
    "zemberek-morphology-0.17.1.jar" to "c7327c346f104876a45051cccbbd6cc8468ddf592a1f0e1fdc7641ed886fae68",
    "zemberek-normalization-0.17.1.jar" to "d36ef0a5b9fee90c1dad3199c386dc324afba244ea7e7ba080fa94f118a69dd9",
    "zemberek-morphology-0.22.0.jar" to "5acb89a4cee4302cd7787acfa8082ebef66545c955cb1f2bc2cf93351581f6ca",
)
val zemberekDictionaries = listOf("master-dictionary", "non-tdk", "proper", "proper-from-corpus", "abbreviations", "person-names")
val zemberekOut = layout.buildDirectory.dir("generated/zemberek")
/** The slimmed jars both apps put on their class path. */
val zemberekJars = listOf("zemberek-core", "zemberek-tokenization", "zemberek-lm", "zemberek-morphology", "zemberek-deasciifier", "zemberek-dict")
    .map { zemberekOut.get().file("$it-rick.jar").asFile }

val fetchZemberek by tasks.registering {
    description = "Downloads, checks and slims Zemberek for Turkish word roots"
    inputs.property("pins", zemberekPins.toString())
    inputs.property("dictionaries", zemberekDictionaries.toString())
    outputs.files(zemberekJars)
    val cacheDir = file(".gradle/rick-cache")
    val pins = zemberekPins
    val dictionaries = zemberekDictionaries
    val outDir = zemberekOut.map { it.asFile }
    doLast {
        fun sha(f: File): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        fun fetched(name: String): File {
            val expected = pins.getValue(name)
            val cached = File(cacheDir, name)
            if (cached.isFile && sha(cached) == expected) return cached
            cacheDir.mkdirs()
            val version = name.substringAfterLast('-').removeSuffix(".jar")
            val artifact = name.removeSuffix("-$version.jar")
            val url = if (version == "0.17.1") {
                "https://raw.githubusercontent.com/ahmetaa/maven-repo/master/zemberek-nlp/$artifact/$version/$name"
            } else {
                "https://repo1.maven.org/maven2/io/github/ahmetaa/$artifact/$version/$name"
            }
            val tmp = File(cacheDir, "$name.part")
            // The server is busy now and then (503): asked again after a pause. What arrives is checked below all the same.
            for (attempt in 1..5) try {
                java.net.URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                break
            } catch (e: java.io.IOException) {
                if (attempt == 5) throw e
                Thread.sleep(attempt * 6_000L)
            }
            val got = sha(tmp)
            if (got != expected) { tmp.delete(); throw GradleException("$name hash mismatch: $got") }
            tmp.renameTo(cached)
            return cached
        }
        /** Copies the entries of [from] that [keep] accepts (renamed by it) into [to], with fixed times. */
        fun slim(from: File, to: File, keep: (String) -> String?) {
            java.util.zip.ZipFile(from).use { zip ->
                java.util.zip.ZipOutputStream(to.outputStream()).use { out ->
                    val seen = HashSet<String>()
                    for (e in zip.entries().toList().sortedBy { it.name }) {
                        if (e.isDirectory) continue
                        val name = keep(e.name) ?: continue
                        if (!seen.add(name)) continue
                        out.putNextEntry(java.util.zip.ZipEntry(name).apply { time = 315532800000L })
                        zip.getInputStream(e).use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
            }
        }
        val out = outDir.get().apply { mkdirs() }
        val meta = { n: String -> n.startsWith("META-INF/") }
        slim(fetched("zemberek-core-0.17.1.jar"), File(out, "zemberek-core-rick.jar")) { n ->
            n.takeUnless { meta(it) || it.startsWith("zemberek/core/process/") }
        }
        slim(fetched("zemberek-tokenization-0.17.1.jar"), File(out, "zemberek-tokenization-rick.jar")) { n -> n.takeUnless(meta) }
        slim(fetched("zemberek-lm-0.17.1.jar"), File(out, "zemberek-lm-rick.jar")) { n -> n.takeUnless(meta) }
        slim(fetched("zemberek-morphology-0.17.1.jar"), File(out, "zemberek-morphology-rick.jar")) { n ->
            n.takeUnless { meta(it) || it == "tr/lexicon.bin" || it.startsWith("tr/ambiguity/") }
        }
        slim(fetched("zemberek-normalization-0.17.1.jar"), File(out, "zemberek-deasciifier-rick.jar")) { n ->
            n.takeIf { it.startsWith("zemberek/normalization/deasciifier/") || it == "patterns/turkishPatternTable" }
        }
        val wanted = dictionaries.associateBy { "tr/$it.dict" }
        slim(fetched("zemberek-morphology-0.22.0.jar"), File(out, "zemberek-dict-rick.jar")) { n ->
            wanted[n]?.let { "zemberek-dict/$it.dict" }
        }
    }
}
/** The jars, built by :fetchZemberek, for :core (compile only), Rick and the PC app. */
extra["zemberekFiles"] = files(zemberekJars).builtBy(fetchZemberek)
