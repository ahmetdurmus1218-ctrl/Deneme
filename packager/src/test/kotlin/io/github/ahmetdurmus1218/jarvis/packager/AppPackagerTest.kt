package io.github.ahmetdurmus1218.jarvis.packager

import com.android.apksig.ApkVerifier
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppPackagerTest {
    private val template = File(System.getProperty("rick.shellApk") ?: error("run through Gradle: the shell APK path is missing"))
    private val work = Files.createTempDirectory("packager").toFile()
    private val key by lazy { SigningKey.generate("Rick test") }
    private val files = mapOf(
        "index.html" to "<!doctype html><title>Sayaç</title><button id=b>0</button><script src=\"js/app.js\"></script>".toByteArray(),
        "js/app.js" to "b.onclick=()=>b.textContent=+b.textContent+1".toByteArray(),
    )

    private fun build(id: String = "proje-1", title: String = "Sayaç oyunu"): File {
        val out = File(work, "$id.apk")
        AppPackager.build(template, files, AppPackager.packageNameFor(id), AppPackager.labelFor(title), key, work, out)
        return out
    }

    @Test
    fun theApkIsSignedAndCarriesTheProgram() {
        val apk = build()
        val result = ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(31).build().verify()
        assertTrue(result.isVerified, "errors: ${result.errors} ${result.v2SchemeSigners.flatMap { it.errors }}")
        assertTrue(result.isVerifiedUsingV2Scheme || result.isVerifiedUsingV3Scheme, "v2 / v3 signature")
        assertEquals(key.certificate, result.signerCertificates.single())
        ZipFile(apk).use { z ->
            assertEquals(files["js/app.js"]!!.decodeToString(), z.getInputStream(z.getEntry("assets/app/js/app.js")).readBytes().decodeToString())
            assertNotNull(z.getEntry("classes.dex"))
            val manifest = z.getInputStream(z.getEntry("AndroidManifest.xml")).readBytes()
            val strings = AxmlStrings.read(manifest)
            assertTrue(AppPackager.packageNameFor("proje-1") in strings)
            assertTrue("Sayaç oyunu" in strings)
            assertTrue(strings.none { it == AppPackager.TEMPLATE_PACKAGE || it == AppPackager.TEMPLATE_LABEL })
            assertTrue(strings.none { it.startsWith("android.permission.") }, "the program asks for no permission: $strings")
        }
        aapt2(apk)?.let { badging ->
            assertTrue("package: name='${AppPackager.packageNameFor("proje-1")}'" in badging, badging)
            assertTrue("application-label:'Sayaç oyunu'" in badging, badging)
            assertTrue("uses-permission" !in badging, badging)
        }
    }

    @Test
    fun theSameProjectGetsTheSamePackageAndAnotherOneADifferentOne() {
        assertEquals(AppPackager.packageNameFor("a"), AppPackager.packageNameFor("a"))
        assertTrue(AppPackager.packageNameFor("a") != AppPackager.packageNameFor("b"))
        assertTrue(Regex("io\\.github\\.ahmetdurmus1218\\.rickapp\\.p\\d{10}").matches(AppPackager.packageNameFor("a")))
    }

    @Test
    fun theKeyIsKeptAcrossRuns() {
        val again = SigningKey.decode(key.encoded())
        assertEquals(key.certificate, again.certificate)
        assertEquals(key.privateKey, again.privateKey)
    }

    @Test
    fun badProgramsAreRefused() {
        assertNotNull(AppPackager.problem(mapOf("main.py" to ByteArray(1))))
        assertNotNull(AppPackager.problem(files + ("../x" to ByteArray(1))))
        assertNotNull(AppPackager.problem(files + ("/abs" to ByteArray(1))))
        assertNull(AppPackager.problem(files))
        assertFailsWith<IllegalArgumentException> {
            AppPackager.build(template, mapOf("a.js" to ByteArray(1)), AppPackager.packageNameFor("x"), "x", key, work, File(work, "x.apk"))
        }
        assertEquals("Rick programı", AppPackager.labelFor("  \n "))
        assertEquals("Bir iki", AppPackager.labelFor("Bir\n\tiki"))
    }

    /** aapt2's view of the APK, where the Android build tools are (CI and the dev machine); else null. */
    private fun aapt2(apk: File): String? {
        val home = System.getProperty("rick.androidHome") ?: System.getenv("ANDROID_HOME") ?: "/opt/android-sdk"
        val tool = File(home, "build-tools").listFiles()?.sortedDescending()?.map { File(it, "aapt2") }?.firstOrNull { it.canExecute() } ?: return null
        val p = ProcessBuilder(tool.path, "dump", "badging", apk.path).redirectErrorStream(true).start()
        return p.inputStream.readBytes().decodeToString().also { p.waitFor() }
    }
}
