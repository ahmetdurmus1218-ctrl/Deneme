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
            java.net.URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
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
