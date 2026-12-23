package com.browserrelay.app.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AndroidManifestCatalogTest {

    private fun manifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("AndroidManifest.xml not found from ${File(".").absolutePath}")
    }

    @Test
    fun everyKnownCatalogPackageIsDeclaredInManifestQueries() {
        val manifest = manifestFile().readText()
        val missing = BrowserCatalog.knownTypes().keys
            .filterNot { manifest.contains("""<package android:name="$it" />""") }
        assertTrue(
            "Packages missing from <queries>: $missing",
            missing.isEmpty()
        )
    }

    @Test
    fun waterfoxAndForkPackagesAreDeclared() {
        val manifest = manifestFile().readText()
        listOf(
            "net.waterfox.android.release",
            "io.github.forkmaintainers.iceraven",
            "eu.weblibre.gecko",
            "org.mozilla.fenix"
        ).forEach { pkg ->
            assertTrue("$pkg missing from manifest queries", manifest.contains(pkg))
        }
    }
}
