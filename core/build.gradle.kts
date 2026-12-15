import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
}

// models.lock.json (repo root) is compiled into core as a string constant, so the apps carry the
// exact hashes they were built with and cannot be pointed at other files at runtime.
val generateLockedModels = tasks.register("generateLockedModels") {
    val input = rootProject.layout.projectDirectory.file("models.lock.json")
    val outDir = layout.buildDirectory.dir("generated/lock/kotlin")
    inputs.file(input).optional()
    outputs.dir(outDir)
    doLast {
        val src = input.asFile
        val json = if (src.exists()) src.readText() else """{"schemaVersion":1,"items":[]}"""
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
        val pieces = ArrayList<String>()
        var at = 0
        while (at < json.length) {
            var end = minOf(json.length, at + 8_000)
            if (end < json.length && Character.isHighSurrogate(json[end - 1])) end--
            pieces += escape(json.substring(at, end))
            at = end
        }
        val file = outDir.get().file("io/github/ahmetdurmus1218/jarvis/core/models/LockedModelsJson.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package io.github.ahmetdurmus1218.jarvis.core.models\n\n" +
                "/** Generated from models.lock.json at build time. Do not edit. */\n" +
                "internal val LOCKED_MODELS_JSON: String = listOf(\n" +
                pieces.joinToString("") { "    \"$it\",\n" } +
                ").joinToString(\"\")\n"
        )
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
