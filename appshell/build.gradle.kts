plugins {
    alias(libs.plugins.android.application)
}

// The shell of a program made in Rick's code workshop (v1.23): a WebView that shows the program's own
// files from the APK's assets, with no INTERNET permission. It is built here once, unsigned, and Rick
// fills it on the phone: the project's files go in, the placeholder package name and label are
// replaced, and the APK is signed with a key made on the phone (see :packager).
android {
    namespace = "io.github.ahmetdurmus1218.rickapp"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        // Placeholders of a fixed form that :packager replaces (AppTemplate.PACKAGE / AppTemplate.LABEL).
        applicationId = "io.github.ahmetdurmus1218.rickapp.p0000000000"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1"
    }

    buildTypes {
        getByName("release") {
            // Only the shell's own code stays (the Kotlin library the build adds is not used).
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = null
        }
    }

    // The Kotlin library's descriptors the build adds: the shell is plain Java.
    packaging { resources { excludes += "kotlin/**" } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "MissingTranslation", "SetJavaScriptEnabled", "MissingApplicationIcon")
    }
}
