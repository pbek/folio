pluginManagement {
    plugins {
        id("com.android.application") version "9.5.3"
        id("com.android.library") version "9.5.3"
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Folio"
include(":app")
include(":sherpa")
