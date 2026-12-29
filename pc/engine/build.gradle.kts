// Everything about browsers on a PC. No user interface, no printing.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":core"))
    // Android has org.json built in, so core leaves it out.
    api("org.json:json:20261213")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // See core/build.gradle.kts
    jvmArgs("--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED")
}

// "geckorium --version" and every log name the version.
val versionFile = tasks.register("versionFile") {
    val version = providers.gradleProperty("geckorium.version")
    val folder = layout.buildDirectory.dir("version")
    inputs.property("version", version)
    outputs.dir(folder)
    doLast {
        folder.get().file("geckorium/version.txt").asFile.run {
            parentFile.mkdirs()
            writeText(version.get())
        }
    }
}
sourceSets.main { resources.srcDir(versionFile) }
