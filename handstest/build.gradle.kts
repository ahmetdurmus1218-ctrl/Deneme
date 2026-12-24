// A small app of plain buttons for the emulator test of Rick's hands (D151). It is never released.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.ahmetdurmus1218.jarvis.handstest"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.ahmetdurmus1218.jarvis.handstest"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
