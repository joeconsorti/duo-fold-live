pluginManagement {
    repositories {
        google()
        // Shared GitHub runners can hit Maven Central's rate limit before Gradle can fall back.
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        }
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "DuoFoldLive"
include(":app")
