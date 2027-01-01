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

/**
 * The command line version with its own Java, for people who have none:
 * build/bundle/geckorium. Pack that folder, unpack it anywhere, run "geckorium".
 */
val bundle = tasks.register<Exec>("bundle") {
    val install = tasks.installDist
    dependsOn(install)
    val lib = layout.buildDirectory.dir("install/geckorium/lib")
    val target = layout.buildDirectory.dir("bundle")
    inputs.dir(lib)
    outputs.dir(target)
    val windows = System.getProperty("os.name").startsWith("Windows")
    val java = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
    val number = version.toString()
    val options = application.applicationDefaultJvmArgs.flatMap { listOf("--java-options", it) }
    doFirst {
        // macOS calls the folder geckorium.app.
        for (name in listOf("geckorium", "geckorium.app")) target.get().asFile.resolve(name).deleteRecursively()
        executable = java.get().metadata.installationPath.file("bin/jpackage" + if (windows) ".exe" else "").asFile.path
        args(
            listOf(
                "--type", "app-image", "--name", "geckorium", "--app-version", number,
                "--input", lib.get().asFile.path, "--main-jar", "cli-$number.jar",
                "--main-class", "com.omersusin.geckorium.pc.cli.MainKt", "--dest", target.get().asFile.path,
                // jdk.charsets: the Windows console of many countries has an old character set.
                "--add-modules", "java.sql,java.naming,java.management,jdk.unsupported,jdk.crypto.ec,jdk.charsets",
                "--java-options", "-Xmx1g"
            ) + options + if (windows) listOf("--win-console") else emptyList()
        )
    }
}
