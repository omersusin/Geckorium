// Geckorium for Windows, macOS and Linux.
//
// This is a build of its own, so that the desktop can use a new Kotlin while
// Android keeps its toolchain. Run everything from this folder: ./gradlew ...
// The module :core is the same source code that the Android app uses.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "geckorium-pc"
include(":core", ":engine", ":cli", ":desktop")
project(":core").projectDir = file("../core")
