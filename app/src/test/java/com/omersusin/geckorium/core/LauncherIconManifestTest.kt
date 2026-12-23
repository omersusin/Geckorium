package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LauncherIconManifestTest {

    private fun appMainDir(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("app/src/main not found from ${File(".").absolutePath}")
    }

    @Test
    fun manifestDeclaresFourStableAliasesWithMonogramDefault() {
        val manifest = File(appMainDir(), "AndroidManifest.xml").readText()
        val aliasBlocks = Regex(
            """<activity-alias\b.*?</activity-alias>""",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(manifest).map { it.value }.toList()
        assertEquals(4, aliasBlocks.size)

        val expected = mapOf(
            "IconAliasBridge" to ("bridge" to false),
            "IconAliasGeckoTab" to ("geckotab" to false),
            "IconAliasDualTone" to ("dualtone" to false),
            "IconAliasMonogram" to ("monogram" to true)
        )
        for ((alias, spec) in expected) {
            val (slug, enabled) = spec
            val block = aliasBlocks.singleOrNull {
                it.contains("android:name=\".$alias\"")
            } ?: error("Missing alias $alias")
            assertTrue(
                "$alias must target MainActivity",
                block.contains("android:targetActivity=\".MainActivity\"")
            )
            assertTrue("$alias enabled=$enabled", block.contains("android:enabled=\"$enabled\""))
            assertTrue(
                "$alias icon for $slug",
                block.contains("android:icon=\"@mipmap/ic_launcher_$slug\"")
            )
            assertTrue("$alias must handle MAIN", block.contains("android.intent.action.MAIN"))
            assertTrue("$alias must handle LAUNCHER", block.contains("android.intent.category.LAUNCHER"))
        }
    }

    @Test
    fun mainActivityDoesNotExposeASeparateLauncherFilter() {
        val manifest = File(appMainDir(), "AndroidManifest.xml").readText()
        val start = manifest.indexOf("android:name=\".MainActivity\"")
        assertTrue("MainActivity declaration missing", start >= 0)
        val selfClose = manifest.indexOf("/>", start)
        val blockEnd = manifest.indexOf("</activity>", start)
        val end = when {
            selfClose >= 0 && (blockEnd < 0 || selfClose < blockEnd) -> selfClose
            blockEnd >= 0 -> blockEnd
            else -> error("MainActivity block end missing")
        }
        val block = manifest.substring(start, end)
        assertFalse(
            "MainActivity must not keep its own LAUNCHER filter when aliases are used",
            block.contains("android.intent.category.LAUNCHER")
        )
    }

    @Test
    fun adaptiveLayersExistWithMonochromeAndSafeCanvas() {
        val res = File(appMainDir(), "res")
        val adaptiveDir = File(res, "mipmap-anydpi-v26")
        for (slug in listOf("bridge", "geckotab", "dualtone", "monogram")) {
            val adaptive = File(adaptiveDir, "ic_launcher_$slug.xml")
            assertTrue("Missing ${adaptive.path}", adaptive.isFile)
            val adaptiveText = adaptive.readText()
            assertTrue(adaptiveText.contains("@color/icon_${slug}_background"))
            assertTrue(adaptiveText.contains("@drawable/ic_launcher_${slug}_foreground"))
            assertTrue(adaptiveText.contains("@drawable/ic_launcher_${slug}_monochrome"))

            for (layer in listOf("foreground", "monochrome")) {
                val vector = File(res, "drawable/ic_launcher_${slug}_$layer.xml")
                assertTrue("Missing ${vector.path}", vector.isFile)
                val vectorText = vector.readText()
                assertTrue("${vector.name} width", vectorText.contains("android:width=\"108dp\""))
                assertTrue("${vector.name} height", vectorText.contains("android:height=\"108dp\""))
                assertTrue("${vector.name} viewport", vectorText.contains("android:viewportWidth=\"108\""))
                assertTrue("${vector.name} viewport height", vectorText.contains("android:viewportHeight=\"108\""))
                assertFalse("${vector.name} must not use gradients", vectorText.contains("Gradient", ignoreCase = true))
                assertFalse("${vector.name} must not use shadows", vectorText.contains("shadow", ignoreCase = true))
            }
        }

        val defaultIcon = File(adaptiveDir, "ic_launcher.xml").readText()
        assertTrue(defaultIcon.contains("@drawable/ic_launcher_monogram_foreground"))
        assertTrue(defaultIcon.contains("@drawable/ic_launcher_monogram_monochrome"))
    }

    @Test
    fun iconBackgroundColorsUseTheApprovedPalette() {
        val colors = File(appMainDir(), "res/values/colors.xml").readText()
        listOf(
            "icon_bridge_background\">#006A62",
            "icon_geckotab_background\">#3F4670",
            "icon_dualtone_background\">#0E1513",
            "icon_monogram_background\">#DDEB7A"
        ).forEach { expected ->
            assertTrue("Missing color $expected", colors.contains(expected))
        }
    }
}
