import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// sherpa-onnx (Whisper speech-to-text) for the JVM is published only as GitHub release assets.
// Each jar is fetched once into the build folder and must match its pinned SHA-256.
val sherpaVersion = libs.versions.sherpa.onnx.get()
val sherpaJars = mapOf(
    // Java API
    "sherpa-onnx-jvm-$sherpaVersion.jar" to "8320e2457b6e38dd624fb619d3552e11ef78ffeb394622056126b16f2fd99d12",
    // Windows x64 native libraries (shipped in the MSI)
    "sherpa-onnx-native-lib-win-x64-$sherpaVersion.jar" to "536f1c09025996a780b22f972b2e56e0e8b2064e1ceb534456ea7eba0a6ae4cd",
    // Linux x64 native libraries (tests on the CI runner only)
    "sherpa-onnx-native-lib-linux-x64-$sherpaVersion.jar" to "744330a68a7024d9412f029c23b06f847b8444787c94e5118e0fdaf1b4b2cb3f",
)
val fetchSherpaJars = tasks.register("fetchSherpaJars") {
    val dir = layout.buildDirectory.dir("third-party")
    val base = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion"
    val pins = sherpaJars
    inputs.property("pins", pins)
    outputs.files(pins.keys.map { dir.get().file(it) })
    doLast { pins.forEach { (name, sha) -> fetchVerified("$base/$name", sha, dir.get().file(name).asFile) } }
}
fun sherpaJar(name: String) = files(layout.buildDirectory.file("third-party/$name")).builtBy(fetchSherpaJars)

/** Downloads [url] to [target] unless a file with the expected SHA-256 is already there. */
fun fetchVerified(url: String, expected: String, target: File) {
    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }
    if (target.isFile && sha256(target) == expected) return
    target.parentFile.mkdirs()
    val tmp = File(target.path + ".part")
    // The server is busy now and then (503): asked again after a pause.
    for (attempt in 1..5) try {
        URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        break
    } catch (e: java.io.IOException) {
        if (attempt == 5) throw e
        Thread.sleep(attempt * 6_000L)
    }
    val actual = sha256(tmp)
    if (actual != expected) {
        tmp.delete()
        throw GradleException("SHA-256 mismatch for $url: expected $expected, got $actual")
    }
    if (!tmp.renameTo(target)) throw GradleException("could not move ${tmp.name} into place")
}

// D119: Tesseract OCR (bytedeco's prebuilt JNI, Maven Central), with the natives of one platform each.
val bytedecoLibs = listOf(
    "tesseract" to libs.versions.bytedeco.tesseract.get(),
    "leptonica" to libs.versions.bytedeco.leptonica.get(),
    "javacpp" to libs.versions.bytedeco.javacpp.get(),
)

kotlin {
    jvmToolchain(21)
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    sourceSets {
        // Rick's eye (photos, shared with the phone app): assets/rick-eye on the classpath.
        jvmMain.get().resources.srcDir(rootProject.file("assets"))
        // Python for the code workshop (D90): workshop/pyodide, fetched and hash-checked by :fetchPyodide.
        jvmMain.get().resources.srcDir(rootProject.layout.buildDirectory.dir("generated/pyodide"))
        // Tesseract's language files (D119): tessdata/, fetched and hash-checked by :fetchTessdata.
        jvmMain.get().resources.srcDir(rootProject.layout.buildDirectory.dir("generated/tessdata"))
        jvmMain.dependencies {
            implementation(project(":ui"))
            // D122: Zemberek (fetched, checked and slimmed by :fetchZemberek) and what it needs.
            implementation(rootProject.extra["zemberekFiles"] as FileCollection)
            implementation(libs.antlr4.runtime)
            implementation("com.google.guava:guava:${libs.versions.guava.get()}-jre")
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(sherpaJar("sherpa-onnx-jvm-$sherpaVersion.jar"))
            implementation(sherpaJar("sherpa-onnx-native-lib-win-x64-$sherpaVersion.jar"))
            implementation(libs.pdfbox.desktop)
            implementation(libs.commons.compress)
            implementation(libs.jna)
            implementation(libs.webview)
            // The Studio's picture model (D69) and voice cloning (D109).
            implementation(libs.onnxruntime.jvm)
            implementation(libs.zxing.core)
            implementation(project(":voiceclone"))
            // D119: reading text in photos (Windows natives; the Linux ones only for the tests below).
            for ((name, version) in bytedecoLibs) {
                implementation("org.bytedeco:$name:$version")
                implementation("org.bytedeco:$name:$version:windows-x86_64")
            }
        }
        // The small real map (Çanakkale) the map tests are made from (D146).
        jvmTest.get().resources.srcDir(rootProject.file("mapmaker/src/test/resources"))
        jvmTest.dependencies {
            implementation(project(":mapmaker"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(compose.desktop.uiTestJUnit4)
            implementation(sherpaJar("sherpa-onnx-native-lib-linux-x64-$sherpaVersion.jar"))
            for ((name, version) in bytedecoLibs) implementation("org.bytedeco:$name:$version:linux-x86_64")
        }
    }
}

compose.desktop {
    application {
        mainClass = "io.github.ahmetdurmus1218.jarvis.desktop.MainKt"
        jvmArgs += listOf("-Djarvis.version=${project.version}", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Rick"
            // MSI needs MAJOR.MINOR.BUILD; strip any "-suffix".
            packageVersion = project.version.toString().substringBefore('-')
            // ASCII only: WiX builds the MSI with code page 1252, which has no ı/ş/ğ.
            description = "Rick - offline Turkish personal assistant"
            vendor = "Rick"
            copyright = "Rick"
            // Bundle a complete Java runtime so the user never installs Java.
            includeAllModules = true
            windows {
                menu = true
                menuGroup = "Rick"
                shortcut = true
                dirChooser = false
                perUserInstall = true
                // Fixed so new versions upgrade the old install instead of installing side by side.
                upgradeUuid = "6a0f0c4e-1d43-4a5e-9f0b-3c1d6f2b7a91"
            }
        }
    }
}

// D150: the helper that uses other programs' windows, built from hands/RickHands.cs with the C# compiler every Windows
// has. Only on Windows; elsewhere the tests that need it are skipped and no Windows package is made anyway.
val handsExe = layout.buildDirectory.file("hands/rick-eller.exe")
val buildHands = tasks.register<Exec>("buildHands") {
    val source = layout.projectDirectory.file("hands/RickHands.cs")
    val net = "${System.getenv("SystemRoot") ?: "C:\\Windows"}\\Microsoft.NET\\Framework64\\v4.0.30319"
    onlyIf { System.getProperty("os.name").orEmpty().startsWith("Windows") }
    inputs.file(source)
    outputs.file(handsExe)
    doFirst { handsExe.get().asFile.parentFile.mkdirs() }
    commandLine(
        "$net\\csc.exe", "/nologo", "/target:winexe", "/platform:x64", "/optimize+", "/warnaserror+", "/codepage:65001", "/lib:$net\\WPF",
        "/out:${handsExe.get().asFile.absolutePath}",
        "/r:System.dll", "/r:System.Core.dll", "/r:System.Drawing.dll", "/r:System.Windows.Forms.dll", "/r:System.Web.Extensions.dll",
        "/r:UIAutomationClient.dll", "/r:UIAutomationTypes.dll", "/r:WindowsBase.dll", source.asFile.absolutePath,
    )
}
tasks.withType<Test>().configureEach {
    dependsOn(buildHands)
    environment("RICK_HANDS_EXE", handsExe.get().asFile.absolutePath)
}

// Section 4: a second launcher, rick-kapi.exe, is the only Rick program the firewall lets out
// (during an approved download). jpackage launchers read app/<launcher name>.cfg, so a copy of the
// launcher with its own .cfg (another main class) is a separate program with its own firewall rule.
// Compose's packageMsi builds from its own inputs, not from this image, so jarvisMsiWithKapi runs
// jpackage once more on the image (with the WiX that Compose downloaded) and replaces the MSI.
tasks.matching { it.name == "createDistributable" }.configureEach {
    dependsOn(buildHands)
    doLast {
        val image = layout.buildDirectory.dir("compose/binaries/main/app/Rick").get().asFile
        val exe = File(image, "Rick.exe")
        val cfg = File(image, "app/Rick.cfg")
        if (!exe.isFile || !cfg.isFile) {
            logger.lifecycle("rick-kapi: no Windows launcher in ${image.path}, skipped")
            return@doLast
        }
        exe.copyTo(File(image, "rick-kapi.exe"), overwrite = true)
        val kapiCfg = cfg.readLines().map { line ->
            if (line.startsWith("app.mainclass=")) "app.mainclass=io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessKt" else line
        }
        check(kapiCfg.any { it == "app.mainclass=io.github.ahmetdurmus1218.jarvis.desktop.kapi.KapiProcessKt" }) { "Rick.cfg has no app.mainclass" }
        File(image, "app/rick-kapi.cfg").writeText(kapiCfg.joinToString("\r\n", postfix = "\r\n"))
        logger.lifecycle("rick-kapi launcher added to ${image.path}")
        handsExe.get().asFile.copyTo(File(image, "rick-eller.exe"), overwrite = true)
        // D111: the music engine built by tools/build-acestep.sh, next to the launchers (firewall-blocked like them).
        val ace = System.getenv("RICK_ACESTEP_BUILD")?.let(::File)
        if (ace != null) {
            check(File(ace, "ace-lm.exe").isFile && File(ace, "ace-synth.exe").isFile) { "no ace-lm.exe / ace-synth.exe in ${ace.path}" }
            val dest = File(image, "acestep").apply { mkdirs() }
            ace.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(File(dest, it.name), overwrite = true) }
            logger.lifecycle("acestep added to ${image.path}: ${dest.list()?.joinToString()}")
        } else {
            logger.lifecycle("acestep: RICK_ACESTEP_BUILD not set, the image has no music engine")
        }
    }
}

val isWindowsHost = System.getProperty("os.name").orEmpty().startsWith("Windows")
val jarvisMsiWithKapi = tasks.register("jarvisMsiWithKapi") {
    description = "Rebuilds the MSI from the app image that contains rick-kapi.exe."
    dependsOn("createDistributable")
    val image = layout.buildDirectory.dir("compose/binaries/main/app/Rick")
    val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi")
    val wixRoot = rootProject.layout.buildDirectory.dir("wixToolset")
    val ownWix = layout.buildDirectory.dir("third-party/wix")
    val version = project.version.toString().substringBefore('-')
    onlyIf { isWindowsHost }
    doLast {
        val img = image.get().asFile
        check(File(img, "rick-kapi.exe").isFile) { "rick-kapi.exe missing from ${img.path}" }
        check(File(img, "rick-eller.exe").isFile) { "rick-eller.exe missing from ${img.path}" }
        // The WiX Compose downloaded if it can be found, otherwise our own pinned copy (GitHub release, SHA-256).
        val candle = wixRoot.get().asFile.walkTopDown().firstOrNull { it.name.equals("candle.exe", ignoreCase = true) } ?: run {
            val zip = ownWix.get().file("wix311-binaries.zip").asFile
            fetchVerified(
                "https://github.com/wixtoolset/wix3/releases/download/wix3112rtm/wix311-binaries.zip",
                "2c1888d5d1dba377fc7fa14444cf556963747ff9a0a289a3599cf09da03b9e2e", zip,
            )
            val dir = ownWix.get().dir("unpacked").asFile
            if (!File(dir, "candle.exe").isFile) {
                dir.mkdirs()
                ZipFile(zip).use { z ->
                    for (e in z.entries()) {
                        val out = File(dir, e.name).canonicalFile
                        require(out.path.startsWith(dir.canonicalPath + File.separator)) { "bad zip entry ${e.name}" }
                        if (e.isDirectory) out.mkdirs() else { out.parentFile.mkdirs(); z.getInputStream(e).use { i -> out.outputStream().use { i.copyTo(it) } } }
                    }
                }
            }
            File(dir, "candle.exe")
        }
        val dest = msiDir.get().asFile.apply { mkdirs() }
        dest.listFiles()?.filter { it.name.endsWith(".msi") }?.forEach { it.delete() }
        val jpackage = File(System.getProperty("java.home"), "bin/jpackage.exe")
        val pb = ProcessBuilder(
            jpackage.path, "--type", "msi", "--app-image", img.path, "--dest", dest.path,
            "--name", "Rick", "--app-version", version,
            "--description", "Rick - offline Turkish personal assistant", "--vendor", "Rick", "--copyright", "Rick",
            "--win-menu", "--win-menu-group", "Rick", "--win-shortcut", "--win-per-user-install",
            "--win-upgrade-uuid", "6a0f0c4e-1d43-4a5e-9f0b-3c1d6f2b7a91",
        ).redirectErrorStream(true)
        pb.environment()["PATH"] = candle.parentFile.path + File.pathSeparator + (System.getenv("PATH") ?: "")
        val proc = pb.start()
        val out = proc.inputStream.readBytes().decodeToString()
        if (proc.waitFor() != 0) throw GradleException("jpackage failed:\n$out")
        logger.lifecycle("MSI with rick-kapi.exe: ${dest.listFiles()?.joinToString { it.name }}")
    }
}
tasks.matching { it.name == "packageMsi" }.configureEach { finalizedBy(jarvisMsiWithKapi) }

// The workshop's Python runtime must be in place before the resources are copied.
tasks.matching { it.name == "jvmProcessResources" }.configureEach { dependsOn(":fetchPyodide", ":fetchTessdata") }

// The app loads ONNX Runtime before sherpa-onnx (Main.kt), so on Windows the newer onnxruntime.dll is the one in the
// process. In the shared test JVM an earlier test may already have loaded sherpa's older copy, so the check of that
// order runs in a JVM of its own (D109).
val jvmTestOrtFirst = tasks.register<Test>("jvmTestOrtFirst") {
    val main = tasks.named<Test>("jvmTest").get()
    testClassesDirs = main.testClassesDirs
    classpath = main.classpath
    filter { includeTestsMatching("*OnnxRuntimeWithSherpaTest") }
}
tasks.named<Test>("jvmTest") {
    filter {
        excludeTestsMatching("*OnnxRuntimeWithSherpaTest")
        isFailOnNoMatchingTests = false
    }
    dependsOn(jvmTestOrtFirst)
    // A crash inside a native library ends the whole test process without a word (Windows, D143): on CI the log names every
    // test as it starts and Java's crash report has a known place.
    if (System.getenv("CI") != null) {
        testLogging { events("started", "passed", "failed") }
        jvmArgs("-XX:ErrorFile=${layout.buildDirectory.file("native-crash-%p.log").get().asFile.absolutePath}")
    }
}
