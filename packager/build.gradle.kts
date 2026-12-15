plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Makes an installable APK from a program written in the code workshop, on the phone itself (v1.23):
// the :appshell template gets the program's files, its own package name and label, and a signature
// from a key made on the device. Plain JVM, so the phone app uses it and the tests run on the JVM.
kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.apksig)
    testImplementation(libs.kotlin.test.junit)
}

// The tests fill the real template: it is built first and its path handed over.
val shellApk = project(":appshell").layout.buildDirectory.file("outputs/apk/release/appshell-release-unsigned.apk")
tasks.test {
    dependsOn(":appshell:assembleRelease")
    inputs.file(shellApk)
    systemProperty("rick.shellApk", shellApk.get().asFile.absolutePath)
    System.getenv("ANDROID_HOME")?.let { systemProperty("rick.androidHome", it) }
}
