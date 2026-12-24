pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "jarvis"

include(":core", ":ui", ":androidApp", ":gate", ":desktopApp", ":appshell", ":packager", ":voiceclone", ":mapmaker", ":handstest")
