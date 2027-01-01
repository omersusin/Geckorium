import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// The window version for Windows, macOS and Linux.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

val appVersion = providers.gradleProperty("geckorium.version").get()

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":engine"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    testImplementation("junit:junit:4.13.2")
}

// Colours, fonts and icons belong to the Android app. The PC app uses the very same files.
val android = rootDir.resolve("../app/src/main/res")
tasks.processResources {
    from(android.resolve("values/tokens.xml")) { into("look"); rename { "light.xml" } }
    from(android.resolve("values-night/tokens.xml")) { into("look"); rename { "dark.xml" } }
    from(android.resolve("font")) { into("look/font") }
    from(android.resolve("drawable")) { include("sym_*.xml"); into("look/icon") }
}

val openings = listOf(
    // See core/build.gradle.kts
    "--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED",
    "--enable-native-access=ALL-UNNAMED"
)

tasks.test {
    jvmArgs(openings)
    // The pictures of ScreensTest can show real test profiles.
    providers.gradleProperty("screens.home").orNull?.let {
        systemProperty("screens.home", it)
        outputs.upToDateWhen { false }
    }
}

compose.desktop.application {
    mainClass = "com.omersusin.geckorium.pc.desktop.MainKt"
    // One small memory limit for all: a history of 200 000 pages needs about 300 MB.
    jvmArgs += openings + listOf("-Xmx1g")
    buildTypes.release.proguard.isEnabled.set(false)
    nativeDistributions {
        targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.Rpm)
        // Checked with: ./gradlew :desktop:suggestRuntimeModules
        modules("java.sql", "java.naming", "java.management", "jdk.unsupported", "jdk.crypto.ec")
        packageName = "Geckorium"
        packageVersion = appVersion
        description = "Moves your browser data to another browser"
        copyright = "Ömer Süsin, 2026"
        vendor = "Ömer Süsin"
        licenseFile.set(rootDir.resolve("../LICENSE"))
        windows {
            iconFile.set(file("icons/geckorium.ico"))
            menu = true
            shortcut = true
            perUserInstall = true
            // Never change it: Windows finds the old version by it.
            upgradeUuid = "6F0C9A0B-5E7E-4B7B-9C6E-3B1D0A7E52C4"
        }
        macOS {
            iconFile.set(file("icons/geckorium.icns"))
            bundleID = "com.omersusin.geckorium.desktop"
        }
        linux {
            iconFile.set(file("icons/geckorium.png"))
            packageName = "geckorium"
            menuGroup = "Utility"
            appCategory = "utils"
        }
    }
}
