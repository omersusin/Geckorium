// Shared by every Geckorium app: Android (../app), command line and desktop (../pc).
// Pure Kotlin. No android.*, no Compose, no root shell. If it needs a platform,
// put an interface here and the implementation into the app that needs it.
//
// The plugin version comes from the build that includes this module, so that
// Android and desktop can use different Kotlin versions.
plugins {
    kotlin("jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    // Android has org.json built in. The desktop apps add the same library themselves.
    compileOnly("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    api("org.iq80.leveldb:leveldb:0.9")
    api("org.iq80.snappy:snappy:0.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

tasks.test {
    // The LevelDB library frees its buffers with a method that Java 17 locks.
    jvmArgs("--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED")
}
