package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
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
    fun manifestQueriesMatchWebBrowserIntentShape() {
        val manifest = manifestFile().readText()
        val queries = manifest.substringAfter("<queries>", "").substringBefore("</queries>")
        val webIntents = queries.split("<intent>")
            .drop(1)
            .map { it.substringBefore("</intent>") }
            .filter { it.contains("android.intent.category.BROWSABLE") }
        assertEquals("Expected http and https web queries", 2, webIntents.size)
        listOf("https", "http").forEach { scheme ->
            val match = webIntents.firstOrNull {
                it.contains("""android:scheme="$scheme"""")
            }
            assertTrue("Missing <queries> intent for $scheme", match != null)
            assertTrue(
                "Web query for $scheme missing VIEW action",
                match!!.contains("android.intent.action.VIEW")
            )
            assertTrue(
                "Web query for $scheme missing BROWSABLE category",
                match.contains("android.intent.category.BROWSABLE")
            )
            assertTrue(
                "Web query for $scheme must not add a MIME type that hides browsers",
                !match.contains("android:mimeType")
            )
        }
    }

    @Test
    fun waterfoxAndForkPackagesAreDeclared() {
        val manifest = manifestFile().readText()
        listOf(
            "net.waterfox.android.release",
            "io.github.forkmaintainers.iceraven",
            "app.sideraven.browser",
            "eu.weblibre.gecko",
            "org.mozilla.fenix"
        ).forEach { pkg ->
            assertTrue("$pkg missing from manifest queries", manifest.contains(pkg))
        }
    }
}
