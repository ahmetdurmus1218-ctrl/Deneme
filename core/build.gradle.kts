import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
}

// models.lock.json (repo root) is compiled into core as a string constant, so the apps carry the
// exact hashes they were built with and cannot be pointed at other files at runtime. The same goes for the list
// of the files that Qwen4 35B has for the phone's AI chip (D169).
val generateLockedModels = tasks.register("generateLockedModels") {
    val sources = mapOf(
        "LOCKED_MODELS_JSON" to rootProject.layout.projectDirectory.file("models.lock.json").asFile,
        "QWEN4_CHIP_FILES" to rootProject.layout.projectDirectory.file("bundles/qwen4-35b-chip.txt").asFile,
    )
    val outDir = layout.buildDirectory.dir("generated/lock/kotlin")
    inputs.files(sources.values).optional()
    outputs.dir(outDir)
    doLast {
        fun escape(part: String) = buildString {
            for (c in part) when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> {}
                else -> append(c)
            }
        }
        // A JVM string constant holds at most 65535 bytes (UTF-8): the file goes in as pieces joined at start.
        fun constant(name: String, text: String): String {
            val pieces = ArrayList<String>()
            var at = 0
            while (at < text.length) {
                var end = minOf(text.length, at + 8_000)
                if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
                pieces += escape(text.substring(at, end))
                at = end
            }
            return "internal val $name: String get() = listOf(\n" + pieces.joinToString("") { "    \"$it\",\n" } + ").joinToString(\"\")\n"
        }
        val dir = outDir.get().file("io/github/ahmetdurmus1218/jarvis/core/models").asFile
        dir.mkdirs()
        for ((name, src) in sources) {
            val text = if (src.exists()) src.readText() else if (name == "LOCKED_MODELS_JSON") """{"schemaVersion":1,"items":[]}""" else ""
            val file = File(dir, if (name == "LOCKED_MODELS_JSON") "LockedModelsJson.kt" else "Qwen4ChipFiles.kt")
            file.writeText(
                "package io.github.ahmetdurmus1218.jarvis.core.models\n\n" +
                    "/** Generated from ${src.name} at build time. Do not edit. */\n" + constant(name, text),
            )
        }
    }
}

// Zemberek (D122), fetched, checked and slimmed by the root project's :fetchZemberek.
val zemberek = rootProject.extra["zemberekFiles"] as FileCollection

kotlin {
    jvmToolchain(21)

    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    android {
        namespace = "io.github.ahmetdurmus1218.jarvis.core"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateLockedModels)
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.json)
                api(libs.kotlinx.datetime)
            }
        }
        // The Zemberek adapter is the same Kotlin on the PC and the phone. Only compiled against here: the apps
        // (Rick and the PC app) carry the libraries, so Kapı, which also uses :core, gets none of them.
        jvmMain {
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies { compileOnly(zemberek) }
        }
        androidMain {
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies { compileOnly(zemberek) }
        }
        jvmTest.dependencies {
            implementation(zemberek)
            implementation(libs.antlr4.runtime)
            implementation("com.google.guava:guava:${libs.versions.guava.get()}-jre")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
