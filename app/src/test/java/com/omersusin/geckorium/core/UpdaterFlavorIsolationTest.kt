package com.omersusin.geckorium.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdaterFlavorIsolationTest {

    private fun root(): File {
        val candidates = listOf(File("."), File(".."))
        return candidates.firstOrNull { File(it, "app/src/main/AndroidManifest.xml").isFile }
            ?: error("repository root not found from ${File(".").absolutePath}")
    }

    private fun read(relative: String): String = File(root(), relative).readText()

    @Test
    fun installPermissionsAndCallbackComponentsLiveOnlyInStandardFlavor() {
        val mainManifest = read("app/src/main/AndroidManifest.xml")
        val standardManifest = read("app/src/standard/AndroidManifest.xml")
        val fdroidManifest = read("app/src/fdroid/AndroidManifest.xml")

        listOf(
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            ".updater.InstallResultReceiver",
            ".updater.UpdaterJobService",
            "android.permission.BIND_JOB_SERVICE"
        ).forEach { forbidden ->
            assertFalse("main manifest must not contain $forbidden", mainManifest.contains(forbidden))
            assertFalse("fdroid manifest must not contain $forbidden", fdroidManifest.contains(forbidden))
        }

        listOf(
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            "android:name=\".updater.InstallResultReceiver\"",
            "android:exported=\"false\"",
            "android:name=\".updater.UpdaterJobService\"",
            "android:permission=\"android.permission.BIND_JOB_SERVICE\""
        ).forEach { required ->
            assertTrue("standard manifest missing $required", standardManifest.contains(required))
        }
        assertTrue(
            "receiver must be non-exported",
            Regex("<receiver[\\s\\S]*?android:exported=\"false\"").containsMatchIn(standardManifest)
        )
    }

    @Test
    fun onlyTheUpdaterTalksToTheInternet() {
        // Both flavors have the permission, because Android asks for it even for a
        // device in the same network. So the code is checked instead.
        assertTrue(read("app/src/main/AndroidManifest.xml").contains("android.permission.INTERNET"))
        val web = listOf("HttpURLConnection", "HttpsURLConnection", "openConnection", "okhttp", "WebView(")
        val sources = listOf("app/src/main/java", "app/src/fdroid/java", "core/src/main/kotlin").map { File(root(), it) }
        val found = sources.flatMap { it.walkTopDown().filter { f -> f.extension == "kt" } }
            .filter { file -> file.readText().let { text -> web.any(text::contains) } }.map { it.name }.toList()
        assertTrue("only the standard updater may use the internet: $found", found.isEmpty())
    }

    @Test
    fun socketsLiveOnlyInTheDeviceLink() {
        val allowed = setOf("DeviceLink.kt", "Discovery.kt", "SendStore.kt", "ReceiveStore.kt")
        val sources = listOf("app/src/main/java", "app/src/fdroid/java", "core/src/main/kotlin").map { File(root(), it) }
        val found = sources.flatMap { it.walkTopDown().filter { f -> f.extension == "kt" } }
            .filter { SOCKET.containsMatchIn(it.readText()) }
            .map { it.name }.filter { it !in allowed }
        assertTrue("sockets belong to core/link: $found", found.isEmpty())
    }

    @Test
    fun fdroidFlavorContainsOnlyNoOpUpdaterFacade() {
        val fdroidJava = File(root(), "app/src/fdroid/java")
        val files = fdroidJava.walkTopDown().filter { it.isFile }.map { it.name }.toList()
        assertTrue(files.contains("UpdaterController.kt"))
        assertTrue(
            "fdroid updater sources must stay a no-op facade: $files",
            files.all { it == "UpdaterController.kt" }
        )
        val source = File(fdroidJava, "com/omersusin/geckorium/updater/UpdaterController.kt").readText()
        listOf("HttpURLConnection", "PackageInstaller", "Intent", "BroadcastReceiver", "JobService")
            .forEach { forbidden ->
                assertFalse("fdroid facade must not reference $forbidden", source.contains(forbidden))
            }
        assertFalse(File(root(), "app/src/fdroid/res").exists())
    }

    @Test
    fun standardFlavorOwnsUpdaterUiAndSecurityPrimitives() {
        val required = listOf(
            "app/src/standard/res/layout/sheet_updater.xml",
            "app/src/standard/res/layout/row_updater_settings.xml",
            "app/src/standard/res/values/strings.xml",
            "app/src/standard/res/values-tr/strings.xml",
            "app/src/standard/java/com/omersusin/geckorium/updater/UpdaterCore.kt",
            "app/src/standard/java/com/omersusin/geckorium/updater/UpdaterInstaller.kt",
            "app/src/standard/java/com/omersusin/geckorium/updater/InstallResultReceiver.kt",
            "app/src/standard/java/com/omersusin/geckorium/updater/UpdaterJobService.kt",
            "app/src/standard/java/com/omersusin/geckorium/updater/UpdaterController.kt"
        )
        required.forEach { relative ->
            assertTrue("missing $relative", File(root(), relative).isFile)
        }
        val installer = read("app/src/standard/java/com/omersusin/geckorium/updater/UpdaterInstaller.kt")
        listOf(
            "MODE_FULL_INSTALL",
            "setAppPackageName",
            "setSize",
            "INSTALL_REASON_USER",
            "PACKAGE_SOURCE_DOWNLOADED_FILE",
            "USER_ACTION_NOT_REQUIRED",
            "FLAG_MUTABLE"
        ).forEach { needle ->
            assertTrue("installer missing $needle", installer.contains(needle))
        }
        val receiver = read("app/src/standard/java/com/omersusin/geckorium/updater/InstallResultReceiver.kt")
        assertTrue(receiver.contains("IntentSanitizer"))
        assertTrue(receiver.contains("STATUS_PENDING_USER_ACTION") || receiver.contains("PENDING_USER_ACTION"))
        assertTrue(receiver.contains("EXTRA_SESSION_ID"))
        assertTrue(installer.contains("PendingIntent.FLAG_MUTABLE"))
        assertTrue(installer.contains("InstallResultReceiver::class.java"))
    }

    @Test
    fun gradleIsolatesUpdaterVersionCodeFromFdroid() {
        val gradle = read("app/build.gradle.kts")
        assertTrue(gradle.contains("26_000_000"))
        assertTrue(gradle.contains("flavorDimensions += \"distribution\""))
        assertTrue(gradle.contains("create(\"standard\")"))
        assertTrue(gradle.contains("create(\"fdroid\")"))
        assertTrue(gradle.contains("versionCode = fdroidVersionCode"))
        assertTrue(gradle.contains("fdroidVersionCode"))
        assertTrue(gradle.contains("UPDATER_BUILD_NUMBER"))
    }

    @Test
    fun workflowSignsOnlyTrustedRefsAndSplitsNightlyFromStable() {
        val workflow = read(".github/workflows/build.yml")
        assertTrue(workflow.contains("GITHUB_REPOSITORY"))
        assertTrue(workflow.contains("omersusin/Geckorium"))
        assertTrue(workflow.contains("GITHUB_EVENT_NAME"))
        assertTrue(workflow.contains("pull_request"))
        assertTrue(workflow.contains("refs/heads/main"))
        assertTrue(workflow.contains("refs/tags/v"))
        assertTrue(workflow.contains("'v*'"))
        assertTrue(workflow.contains("inputs.channel"))
        assertFalse(workflow.contains("inputs.channels"))
        assertTrue(workflow.contains("contents: write"))
        assertTrue(workflow.contains("actions/download-artifact@v8.0.2"))
        assertTrue(workflow.contains("publish_release.sh"))
        assertTrue(workflow.contains("immutable-releases") || read("scripts/publish_release.sh").contains("immutable-releases"))
        assertTrue(workflow.contains("schedule:"))
        assertTrue(workflow.contains("workflow_dispatch:"))
        assertFalse(workflow.contains("nightly.link"))
        val script = read("scripts/publish_release.sh")
        val meta = read("scripts/release_meta.sh")
        assertTrue(script.contains("updater_publish_channels_allowed"))
        assertTrue(meta.contains("push:refs/heads/main:nightly"))
        assertTrue(meta.contains("workflow_dispatch:refs/heads/main:stable"))
        assertTrue(meta.contains("push:refs/tags/v*:stable"))
    }

    @Test
    fun mainActivityUsesFlavorFacadeWithoutDirectUpdaterDependencies() {
        val main = read("app/src/main/java/com/omersusin/geckorium/MainActivity.kt")
        assertTrue(main.contains("import com.omersusin.geckorium.updater.UpdaterController"))
        assertTrue(main.contains("updater?.onResume()"))
        val settings = read("app/src/main/java/com/omersusin/geckorium/ui/settings/SettingsFragment.kt")
        assertTrue(settings.contains("updater?.attachSettings"))
        assertFalse(main.contains("HttpURLConnection"))
        assertFalse(main.contains("PackageInstaller"))
    }

    private companion object {
        val SOCKET = Regex("import java\\.net\\.\\w*(Socket|InetAddress)")
    }
}
