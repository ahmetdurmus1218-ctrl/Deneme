import java.io.File
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

apply(from = rootProject.file("gradle/signing.gradle.kts"))

// sherpa-onnx (Whisper speech-to-text) is published only as a GitHub release asset, not on Maven.
// The AAR is fetched once into the build folder and must match the pinned SHA-256, else the build fails.
val sherpaVersion = libs.versions.sherpa.onnx.get()
val sherpaSha256 = "a8d09d1d32f3eb8520482c6d3d43fae674681c5b050385967c70a3c2c9bf0ee7"
val sherpaAar = layout.buildDirectory.file("third-party/sherpa-onnx-$sherpaVersion.aar")
val fetchSherpaAar = tasks.register("fetchSherpaAar") {
    val out = sherpaAar
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    val expected = sherpaSha256
    inputs.property("sha256", expected)
    outputs.file(out)
    doLast { fetchVerified(url, expected, out.get().asFile) }
}

// D69: the Studio's picture model runs on the official ONNX Runtime (onnxruntime-android 1.28.0). sherpa-onnx
// carries its own build (1.28.2) under the same file name, and its libraries ask for that build's symbol
// version (VERS_1.28.2), so one copy cannot serve both. sherpa's copy is renamed libonnxruntime-sherpa.so
// and its libraries are pointed at it (patchelf: DT_NEEDED and the version-needs file name); the two
// runtimes then live side by side.
val sherpaUnpacked = layout.buildDirectory.dir("third-party/sherpa-onnx-$sherpaVersion-unpacked")
val sherpaAarPatched = layout.buildDirectory.file("third-party/sherpa-onnx-$sherpaVersion-own-ort.aar")
val unpackSherpaAar = tasks.register<Sync>("unpackSherpaAar") {
    dependsOn(fetchSherpaAar)
    from(zipTree(sherpaAar))
    into(sherpaUnpacked)
    doLast {
        fun run(vararg cmd: String) {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (p.waitFor() != 0) throw GradleException("${cmd.joinToString(" ")} failed (is patchelf installed?): $out")
        }
        val jni = sherpaUnpacked.get().dir("jni").asFile
        jni.listFiles()?.filter { it.isDirectory }?.forEach { abi ->
            val ort = File(abi, "libonnxruntime.so")
            if (!ort.isFile) return@forEach
            val renamed = File(abi, "libonnxruntime-sherpa.so")
            if (!ort.renameTo(renamed)) throw GradleException("could not rename ${ort.path}")
            run("patchelf", "--set-soname", renamed.name, renamed.path)
            abi.listFiles()?.filter { it.name.startsWith("libsherpa-onnx") && it.name.endsWith(".so") }?.forEach { lib ->
                run("patchelf", "--replace-needed", "libonnxruntime.so", renamed.name, lib.path)
            }
        }
    }
}
val patchSherpaAar = tasks.register<Zip>("patchSherpaAar") {
    dependsOn(unpackSherpaAar)
    from(sherpaUnpacked)
    archiveFileName.set(sherpaAarPatched.get().asFile.name)
    destinationDirectory.set(sherpaAarPatched.get().asFile.parentFile)
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// D71: stable-diffusion.cpp runs the 4-bit picture model. Its source and its ggml are fetched with git at
// pinned commits (a commit id fixes every file's content) and built by CMake (src/main/cpp) for arm64.
// d813f43 is the release master-1231-d813f43, the same build the PC downloads as sd-cli (models.lock.json).
val sdCppCommit = "d813f431ecbd5f6ad28bdd62f8d0db40ff17df28"
val sdGgmlCommit = "5db9ef67837ac4595b7d1470ef8070bf6c69b0f3"
val sdCppDir = layout.buildDirectory.dir("third-party/stable-diffusion.cpp-$sdCppCommit")
val fetchSdCpp = tasks.register("fetchSdCpp") {
    val dir = sdCppDir
    inputs.property("commits", "$sdCppCommit/$sdGgmlCommit")
    outputs.file(dir.map { it.file(".fetched") })
    doLast {
        val root = dir.get().asFile
        val marker = File(root, ".fetched")
        if (marker.isFile && marker.readText() == "$sdCppCommit/$sdGgmlCommit") return@doLast
        root.deleteRecursively()
        gitCheckout("https://github.com/leejet/stable-diffusion.cpp.git", sdCppCommit, root)
        gitCheckout("https://github.com/leejet/ggml.git", sdGgmlCommit, File(root, "ggml"))
        marker.writeText("$sdCppCommit/$sdGgmlCommit")
    }
}

// D169: the engine that runs Qwen4 35B on the phone's AI chip, a program of its own next to Rick. Its MIT source is fetched at a
// pinned commit; src/main/chip/rick.patch lets it speak over a socket file instead of the network and keep no chat on
// disk, and src/main/chip/neuron declares the calls of the chip's library, which only the phone has. Android runs only
// programs that were installed with the app as lib*.so. The x86_64 one is a stand-in for the emulator tests
// (-Pjarvis.chipToy=true); no release has it.
val chipCommit = "91b11e384f5463701e5325bdf744586084b634f2"
val chipToy = providers.gradleProperty("jarvis.chipToy").orNull == "true"
val chipLibs = layout.buildDirectory.dir("generated/chip/jniLibs")
val buildChipEngine = tasks.register("buildChipEngine") {
    val source = layout.buildDirectory.dir("third-party/mediatek-npu-engine-$chipCommit")
    val work = layout.buildDirectory.dir("generated/chip/source")
    val own = layout.projectDirectory.dir("src/main/chip")
    val toy = layout.projectDirectory.file("src/chiptest/toy.cpp")
    val ndk = androidComponents.sdkComponents.ndkDirectory
    inputs.property("commit", chipCommit)
    inputs.property("toy", chipToy)
    inputs.property("ndk", libs.versions.android.ndk.get())
    inputs.dir(own)
    inputs.file(toy)
    outputs.dir(chipLibs)
    doLast {
        fun run(vararg cmd: String) {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (p.waitFor() != 0) throw GradleException("${cmd.joinToString(" ")} failed: $out")
        }
        val checkout = source.get().asFile
        val marker = File(checkout, ".fetched")
        if (!marker.isFile) {
            checkout.deleteRecursively()
            gitCheckout("https://github.com/charlesnchr/mediatek-npu-engine.git", chipCommit, checkout)
            marker.writeText(chipCommit)
        }
        val npu = File(work.get().asFile, "npu")
        npu.deleteRecursively()
        npu.mkdirs()
        // Only its C++ is taken; one of its tools has another licence and is not used.
        File(checkout, "npu").listFiles()!!.filter { it.extension in setOf("cpp", "h", "hpp") }.forEach { it.copyTo(File(npu, it.name)) }
        run("patch", "-p1", "--no-backup-if-mismatch", "-d", npu.path, "-i", own.file("rick.patch").asFile.path)
        val os = System.getProperty("os.name").lowercase()
        val host = if ("mac" in os) "darwin-x86_64" else if ("win" in os) "windows-x86_64" else "linux-x86_64"
        val bin = ndk.get().asFile.resolve("toolchains/llvm/prebuilt/$host/bin")
        val to = chipLibs.get().asFile
        to.deleteRecursively()
        fun build(target: String, abi: String, cpu: List<String>, main: String) {
            val out = File(to, "$abi/librickchip.so")
            out.parentFile.mkdirs()
            run(
                bin.resolve("clang++").path, "--target=$target-linux-android31", "-std=c++20", "-Wall", "-Wextra", "-O2", *cpu.toTypedArray(), "-static-libstdc++",
                "-I", own.asFile.path, "-I", npu.path, main, "-landroid", "-s", "-Wl,-z,max-page-size=16384", "-o", out.path,
            )
        }
        build("aarch64", "arm64-v8a", listOf("-march=armv8.2-a+fp16+fp16fml+dotprod"), File(npu, "chat.cpp").path)
        if (chipToy) build("x86_64", "x86_64", emptyList(), toy.asFile.path)
    }
}

// D176: the program that runs the 26B from the phone's storage (src/main/expert): llama.cpp at the version the PC uses, built in.
// Only for arm64: a phone without its two instructions is never offered this brain.
val expertLibs = layout.buildDirectory.dir("generated/expert/jniLibs")
val buildExpertEngine = tasks.register("buildExpertEngine") {
    val own = layout.projectDirectory.dir("src/main/expert")
    val work = layout.buildDirectory.dir("generated/expert")
    val sdk = androidComponents.sdkComponents.sdkDirectory
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val out = expertLibs
    inputs.dir(own)
    inputs.property("ndk", libs.versions.android.ndk.get())
    outputs.dir(out)
    doLast {
        val log = work.get().file("build.log").asFile.apply { parentFile.mkdirs(); delete() }
        fun run(vararg cmd: String) {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log)).start()
            if (p.waitFor() != 0) throw GradleException("${cmd.first()} failed:\n" + log.readLines().filter { "error" in it.lowercase() || "FAILED" in it }.take(30).joinToString("\n").ifEmpty { log.readText().takeLast(3000) })
        }
        fun onPath(name: String) = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, name) }.firstOrNull { it.canExecute() }?.path
        val inSdk = sdk.get().asFile.resolve("cmake").listFiles()?.sorted()?.lastOrNull()?.resolve("bin")
        val cmake = onPath("cmake") ?: inSdk?.resolve("cmake")?.path ?: throw GradleException("no cmake")
        val ninja = onPath("ninja") ?: inSdk?.resolve("ninja")?.takeIf { it.canExecute() }?.path
        val source = work.get().dir("llama").asFile.path
        val build = work.get().dir("build").asFile.path
        run("bash", own.file("fetch.sh").asFile.path, source)
        run(
            *listOfNotNull(
                cmake, "-S", own.asFile.path, "-B", build, "-G", if (ninja != null) "Ninja" else "Unix Makefiles", ninja?.let { "-DCMAKE_MAKE_PROGRAM=$it" },
                "-DLLAMA=$source", "-DCMAKE_TOOLCHAIN_FILE=${ndk.get().asFile.path}/build/cmake/android.toolchain.cmake", "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-31",
                "-DANDROID_STL=c++_static", "-DCMAKE_EXE_LINKER_FLAGS=-Wl,-z,max-page-size=16384 -s", "-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16",
            ).toTypedArray(),
        )
        run(cmake, "--build", build, "--target", "brain26", "-j", "${Runtime.getRuntime().availableProcessors()}")
        File(build, "brain26").copyTo(out.get().asFile.resolve("arm64-v8a/librick26.so"), overwrite = true)
    }
}

/** Shallow checkout of one exact commit; git checks every object against the commit id. */
fun gitCheckout(url: String, commit: String, target: File) {
    target.mkdirs()
    fun git(vararg args: String) {
        val p = ProcessBuilder(listOf("git", "-c", "advice.detachedHead=false") + args).directory(target).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0) throw GradleException("git ${args.joinToString(" ")} failed: $out")
    }
    git("init", "-q")
    git("fetch", "-q", "--depth", "1", url, commit)
    git("checkout", "-q", "FETCH_HEAD")
    val head = ProcessBuilder("git", "rev-parse", "HEAD").directory(target).start().inputStream.bufferedReader().readText().trim()
    if (head != commit) throw GradleException("$url: expected $commit, got $head")
}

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

android {
    namespace = "io.github.ahmetdurmus1218.jarvis"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        // "Rick Deneme" (D164, -Pjarvis.trial=true): another app to the phone, so it stands beside Rick and touches nothing of
        // it. Its permission has its own name too: two apps may not declare the same one with different keys.
        val trial = providers.gradleProperty("jarvis.trial").orNull == "true"
        val root = "io.github.ahmetdurmus1218.jarvis"
        applicationId = if (trial) "$root.deneme" else root
        manifestPlaceholders["gatePermission"] = if (trial) "$root.deneme.permission.GATE" else "$root.permission.GATE"
        manifestPlaceholders["gatePackage"] = if (trial) "$root.deneme.gate" else "$root.gate"
        manifestPlaceholders["appLabel"] = if (trial) "Rick Deneme" else "@string/app_name"
        manifestPlaceholders["appMark"] = if (trial) " Deneme" else ""
        manifestPlaceholders["appIcon"] = if (trial) "@mipmap/ic_launcher_trial" else "@mipmap/ic_launcher"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = project.extra["jarvisVersionCode"] as Int
        versionName = project.version.toString()
        // On-device probes run by the CI emulator test (no test framework needed), see src/androidTest.
        testInstrumentationRunner = "io.github.ahmetdurmus1218.jarvis.probe.Probes"
        externalNativeBuild {
            cmake {
                arguments += listOf("-DSD_SOURCE_DIR=${sdCppDir.get().asFile.absolutePath}", "-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release")
                // Only phones draw pictures; the x86_64 emulator build keeps the ONNX path (D69).
                abiFilters += "arm64-v8a"
            }
        }
    }
    ndkVersion = libs.versions.android.ndk.get()
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.android.cmake.get()
        }
    }
    // The probe APK targets the release app that the emulator test installs.
    testBuildType = "release"

    // Only in the trial app: a small real map (Çanakkale, © OpenStreetMap contributors) and a sample picture.
    if (providers.gradleProperty("jarvis.trial").orNull == "true") sourceSets.getByName("main").assets.srcDir(rootProject.file("trial/assets"))
    // Rick's eye (photos, shared with the PC app): assets/rick-eye.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("assets"))
    // Python for the code workshop (D90): workshop/pyodide, fetched and hash-checked by :fetchPyodide.
    sourceSets.getByName("main").assets.srcDir(rootProject.layout.buildDirectory.dir("generated/pyodide").get().asFile)
    // Tesseract's language files (D119): tessdata/, fetched and hash-checked by :fetchTessdata.
    sourceSets.getByName("main").assets.srcDir(rootProject.layout.buildDirectory.dir("generated/tessdata").get().asFile)
    // Programs made in the code workshop become APKs (v1.23): the unsigned :appshell template, as
    // assets/appshell/shell.apk; :packager fills and signs it on the phone.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/appshell").get().asFile)

    // The program for the phone's AI chip (D169), built by :buildChipEngine.
    sourceSets.getByName("main").jniLibs.srcDir(chipLibs.get().asFile)
    sourceSets.getByName("main").jniLibs.srcDir(expertLibs.get().asFile)

    // One APK per CPU type: rick.apk is the arm64 build (every Android 12+ phone is 64-bit ARM);
    // the x86_64 build exists only for the CI emulator. Shipping both in one APK doubled its size.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        create("jarvis") {
            storeFile = file(project.extra["jarvisStoreFile"] as String)
            storePassword = project.extra["jarvisStorePassword"] as String
            keyAlias = project.extra["jarvisKeyAlias"] as String
            keyPassword = project.extra["jarvisKeyPassword"] as String
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("jarvis")
        }
        getByName("release") {
            // Unused library code is left out (D149); -Pjarvis.shrink=false builds the whole app as before.
            isMinifyEnabled = providers.gradleProperty("jarvis.shrink").orNull != "false"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), rootProject.file("gradle/shrink-common.pro"), "proguard-rules.pro", "absent-classes.pro")
            signingConfig = signingConfigs.getByName("jarvis")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        // bytedeco (D119) ships GraalVM native-image configs, unused on Android and clashing between its jars.
        resources.excludes += setOf("/META-INF/native-image/**")
        // …and its build leftovers: C headers, cmake/pkgconfig files and a command-line tesseract program.
        resources.excludes += setOf("lib/*/include/**", "lib/*/lib/**", "lib/*/tesseract", "lib/*/bin/**")
        jniLibs.pickFirsts += setOf("**/libc++_shared.so")
        // Only the ZIM reader of java-libkiwix is used (AndroidZim loads c++_shared, zim, zim_wrapper);
        // the Kiwix server libraries would add ~30 MB per CPU type.
        jniLibs.excludes += setOf("**/libkiwix.so", "**/libkiwix_wrapper.so")
        // Compressed native libraries: a much smaller download; Android unpacks them once at install.
        jniLibs.useLegacyPackaging = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "MissingTranslation")
    }
}

// D65: LiteRT pulls in Play's AI-pack delivery, which only serves AiPackModelProvider (downloads
// through Google Play). Rick never uses it: models come through the Kapı with their hash checked.
configurations.configureEach { exclude(group = "com.google.android.play", module = "ai-delivery") }

// The native build needs the stable-diffusion.cpp checkout first.
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach { dependsOn(fetchSdCpp) }

dependencies {
    implementation(project(":ui"))
    implementation(project(":packager"))
    implementation(project(":voiceclone"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.litertlm.android)
    // D119: reading text in photos, native code for both APK splits (arm64-v8a phones, x86_64 emulators).
    for (lib in listOf(libs.bytedeco.tesseract, libs.bytedeco.leptonica, libs.bytedeco.javacpp)) {
        implementation(lib)
        implementation(variantOf(lib) { classifier("android-arm64") })
        implementation(variantOf(lib) { classifier("android-x86_64") })
    }
    // D122: Zemberek (fetched, checked and slimmed by :fetchZemberek) and what it needs.
    implementation(rootProject.extra["zemberekFiles"] as FileCollection)
    implementation(libs.antlr4.runtime)
    implementation("com.google.guava:guava:${libs.versions.guava.get()}-android")
    implementation(libs.kiwix.libkiwix)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mediapipe.tasks.vision)
    // The Studio's depth model (D65).
    implementation(libs.litert)
    implementation(libs.litert.gpu)
    implementation(libs.commons.compress)
    implementation(libs.jump3r)
    testImplementation(libs.kotlin.test.junit)
    implementation(libs.pdfbox.android) {
        // Only needed for password-protected PDFs, which are refused; saves ~7 MB.
        exclude(group = "org.bouncycastle")
    }
    implementation(files(sherpaAarPatched).builtBy(patchSherpaAar))
    // The Studio's picture model (D69).
    implementation(libs.onnxruntime.android)
    // QR codes and barcodes in photos (Apache-2.0, pure Java, no network).
    implementation(libs.zxing.core)
}

// The workshop's app template (v1.23), built unsigned by :appshell.
val copyShellApk by tasks.registering(Copy::class) {
    dependsOn(":appshell:assembleRelease")
    from(project(":appshell").layout.buildDirectory.file("outputs/apk/release/appshell-release-unsigned.apk"))
    into(layout.buildDirectory.dir("generated/appshell/appshell"))
    rename { "shell.apk" }
}

// The workshop's Python runtime must be in place before the assets are merged.
tasks.named("preBuild") { dependsOn(":fetchPyodide", ":fetchTessdata", copyShellApk, buildChipEngine, buildExpertEngine) }
