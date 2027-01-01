plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Unified updater versioning. Standard builds use base + CI run number, set by
// the trusted-ref workflow as UPDATER_BUILD_NUMBER only on push main,
// schedule and workflow_dispatch. The F-Droid flavor never reads that variable
// and stays reproducible with an explicit value or the fixed base.
val updaterVersionCodeBase = 26_000_000
val updaterVersionRaw = providers.environmentVariable("UPDATER_BUILD_NUMBER").orNull
val updaterBuildNumber: Int? = updaterVersionRaw
    ?.trim()
    ?.toIntOrNull()
    ?.takeIf { it > 0 }
val fdroidVersionRaw = providers.gradleProperty("fdroidVersionCode").orNull
    ?: providers.environmentVariable("FDROID_VERSION_CODE").orNull
val fdroidVersionCode: Int = fdroidVersionRaw
    ?.trim()
    ?.toIntOrNull()
    ?.takeIf { it > 0 }
    ?: updaterVersionCodeBase

android {
    namespace = "com.omersusin.geckorium"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.omersusin.geckorium"
        minSdk = 26
        targetSdk = 36
        versionCode = updaterVersionCodeBase
        versionName = "3.0.0"
    }

    flavorDimensions += "distribution"

    productFlavors {
        create("standard") {
            dimension = "distribution"
            // Stable and Nightly share this monotonic line.
            versionCode = updaterVersionCodeBase + (updaterBuildNumber ?: 0)
            versionName = "3.0.0"
        }
        create("fdroid") {
            dimension = "distribution"
            // F-Droid builds compile out the updater and never depend on
            // GITHUB_RUN_NUMBER / UPDATER_BUILD_NUMBER.
            versionCode = fdroidVersionCode
            versionName = "3.0.0"
        }
    }

    // Release signing material never lives in the repository. CI generates an
    // ephemeral keystore (or decodes a repository secret) and exports these
    // variables for the build step. Without them assembleRelease still builds,
    // producing an unsigned APK, instead of silently signing with a public
    // password copied from the source tree.
    val releaseStorePassword: String? =
        providers.gradleProperty("RELEASE_STORE_PASSWORD").orNull
            ?: providers.environmentVariable("RELEASE_STORE_PASSWORD").orNull
    val releaseKeyAlias: String =
        providers.gradleProperty("RELEASE_KEY_ALIAS").orNull
            ?: providers.environmentVariable("RELEASE_KEY_ALIAS").orNull
            ?: "browsermover"
    val releaseKeystore = file("keystore.jks")

    signingConfigs {
        if (releaseKeystore.exists() && !releaseStorePassword.isNullOrBlank()) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseStorePassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isDebuggable = true
            // When CI provides a stable signing key, use it for debug builds
            // too. Otherwise every CI run gets a fresh debug key and cannot
            // update the previous test install.
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        aidl = true
    }

    testOptions {
        // The LevelDB library frees its buffers with a method that Java 17 locks.
        unitTests.all { it.jvmArgs("--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED") }
    }
}

configurations.all {
    // org.iq80.leveldb pulls Guava 21, which already contains
    // ListenableFuture. The standalone listenablefuture artifact duplicates
    // the same classes and breaks Android's duplicate-class check.
    exclude(group = "com.google.guava", module = "listenablefuture")
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Shizuku/Sui support. Shizuku can execute as UID 0 only when the user
    // started it with root; the normal ADB backend is UID 2000 and cannot read
    // other apps' private data.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // Pure-Java LevelDB/Snappy readers/writers. Chrome's extension storage is
    // a LevelDB database, and Firefox's IndexedDB records are Snappy-compressed.
    // Using libraries here avoids shipping or invoking a native binary.
    implementation("org.iq80.leveldb:leveldb:0.9")
    implementation("org.iq80.snappy:snappy:0.4")
    testImplementation("junit:junit:4.13.2")
    // Android's android.jar only stubs org.json in local unit tests; the real
    // implementation is needed for the prefs.js parser test.
    testImplementation("org.json:json:20240303")
}
