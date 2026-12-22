plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

// Makes the offline map file (D146) from OpenStreetMap data, in CI. Not part of any app; the desktop tests use it
// to make a small real map.
kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

application {
    mainClass.set("io.github.ahmetdurmus1218.jarvis.mapmaker.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx13g")
}

tasks.test { maxHeapSize = "2g" }
