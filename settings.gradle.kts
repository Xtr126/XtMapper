pluginManagement {
    repositories {
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}
rootProject.name = "XtMapper"
include(":app", ":app:hidden-api", ":compound-desktop", ":compound-desktop:hidden-api")
