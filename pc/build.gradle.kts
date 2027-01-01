plugins {
    kotlin("jvm") version "2.5.0" apply false
    kotlin("plugin.compose") version "2.5.0" apply false
    id("org.jetbrains.compose") version "1.13.0" apply false
}

// ../core is also built by the Android project. Two builds may not share one output folder.
project(":core") {
    layout.buildDirectory = rootProject.layout.buildDirectory.dir("core")
}
