// The command line version. It has no window and needs no installation.
plugins {
    kotlin("jvm")
    application
}

version = providers.gradleProperty("geckorium.version").get()

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":engine"))
    testImplementation("junit:junit:4.13.2")
}

application {
    applicationName = "geckorium"
    mainClass = "com.omersusin.geckorium.pc.cli.MainKt"
    applicationDefaultJvmArgs = listOf(
        // See core/build.gradle.kts. The last one is for the libraries that call Windows and SQLite.
        "--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED",
        "--enable-native-access=ALL-UNNAMED"
    )
}
