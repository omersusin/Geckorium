package com.omersusin.geckorium.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ForegroundServiceManifestTest {

    private fun manifest(): String {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("AndroidManifest.xml not found from ${File(".").absolutePath}")
    }

    @Test
    fun manifestDeclaresForegroundServiceAndPermissions() {
        val manifest = manifest()
        listOf(
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
            "android:name=\".MigrationService\"",
            "android:foregroundServiceType=\"specialUse\"",
            "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
        ).forEach { expected ->
            assertTrue("Missing from manifest: $expected", manifest.contains(expected))
        }
    }
}
