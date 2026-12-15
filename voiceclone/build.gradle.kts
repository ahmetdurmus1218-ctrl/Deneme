plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Voice cloning (v1.23, D109): Chatterbox multilingual as ONNX, run with ONNX Runtime on the phone and the PC.
// Plain JVM: ONNX Runtime is compileOnly, the phone brings onnxruntime-android and the PC onnxruntime (same
// ai.onnxruntime API). The tests load the real model only when its folder is given (-Drick.chatterbox=...).
kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.kotlin.test.junit)
}

tasks.test {
    System.getenv("RICK_CHATTERBOX")?.let { systemProperty("rick.chatterbox", it) }
    // Lip sync (D110): RICK_LIPS=<dir with the two ONNX files>, RICK_LIPS_FACE=<a photo with one face>.
    System.getenv("RICK_LIPS")?.let { systemProperty("rick.lips", it) }
    System.getenv("RICK_LIPS_FACE")?.let { systemProperty("rick.lips.face", it) }
    System.getenv("RICK_LIPS_EXPECT")?.let { systemProperty("rick.lips.expect", it) }
    maxHeapSize = "4g"
}
