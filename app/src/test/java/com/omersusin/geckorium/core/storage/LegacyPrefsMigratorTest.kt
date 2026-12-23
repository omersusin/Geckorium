package com.omersusin.geckorium.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyPrefsMigratorTest {

    private val now = 1_767_000_000_000L

    @Test
    fun validLegacySettingsAndLanguageSeedArePlanned() {
        val plan = LegacyPrefsMigrator.plan(
            mapOf(
                "theme_mode" to 2,
                "source_package" to "org.example.source",
                "target_package" to "org.example.target"
            ),
            frameworkLocaleTag = "tr",
            nowMillis = now
        )
        val settings = plan.settings.associate { it.key to it.encodedValue }
        assertEquals("2", settings[SettingsSchema.THEME_MODE.key])
        assertEquals("org.example.source", settings[SettingsSchema.SOURCE_PACKAGE.key])
        assertEquals("org.example.target", settings[SettingsSchema.TARGET_PACKAGE.key])
        assertEquals("tr", settings[SettingsSchema.LANGUAGE_TAG.key])
        assertEquals(emptyList<HistoryRecord>(), plan.history)
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun invalidOrUnexpectedLegacyValuesAreWarnedAndDefaulted() {
        val plan = LegacyPrefsMigrator.plan(
            mapOf(
                "theme_mode" to 99,
                "source_package" to "bad package!",
                "target_package" to "org.example.ok"
            ),
            frameworkLocaleTag = "fr",
            nowMillis = now
        )
        val keys = plan.settings.map { it.key }.toSet()
        assertEquals(setOf(SettingsSchema.TARGET_PACKAGE.key), keys)
        assertTrue(plan.warnings.any { it.contains("theme_mode") })
        assertTrue(plan.warnings.any { it.contains("source_package") })
        assertTrue(plan.warnings.any { it.contains("fr") })

        val wrongTypes = LegacyPrefsMigrator.plan(
            mapOf(
                "theme_mode" to "dark",
                "source_package" to 42,
                "target_package" to true
            ),
            frameworkLocaleTag = null,
            nowMillis = now
        )
        assertTrue(wrongTypes.settings.isEmpty())
        assertEquals(3, wrongTypes.warnings.size)
    }

    @Test
    fun legacyHistoryLinesArePreservedWithoutDroppingUnknowns() {
        val lines = listOf(
            "23 Dec · 08:59|Sideraven|Maglev|Failed",
            "23 Dec · 08:58|Alpha|Beta|Kısmi",
            "23 Dec · 08:57|Alpha|Beta|Complete",
            "23 Dec · 08:56|Alpha|Beta|Weird status",
            "unstructured legacy line with | pipes",
            "only|three|parts",
            "   ",
            "23 Dec · 08:55|Gamma|Delta|Başarısız"
        )
        val raw = lines.joinToString("\n")
        val plan = LegacyPrefsMigrator.plan(
            mapOf("recent_history" to raw),
            frameworkLocaleTag = null,
            nowMillis = now
        )
        val nonBlankCount = lines.count { it.isNotBlank() }
        assertEquals(nonBlankCount, plan.history.size)

        val first = plan.history[0]
        assertEquals(HistoryStatus.FAILED, first.status)
        assertEquals("Sideraven", first.sourceLabel)
        assertEquals("Maglev", first.targetLabel)
        assertEquals("23 Dec · 08:59", first.legacyStamp)
        assertEquals(now, first.createdAt)
        assertEquals("LEGACY", first.route)

        assertEquals(HistoryStatus.PARTIAL, plan.history[1].status)
        assertEquals(HistoryStatus.COMPLETE, plan.history[2].status)
        assertEquals(HistoryStatus.FAILED, plan.history[6].status)

        val unknownStatus = plan.history[3]
        assertEquals(HistoryStatus.UNKNOWN, unknownStatus.status)
        assertEquals("Alpha", unknownStatus.sourceLabel)
        assertEquals("Beta", unknownStatus.targetLabel)
        assertEquals(lines[3], unknownStatus.rawLegacy)
        assertEquals("Weird status", unknownStatus.summary.substringAfterLast("(").dropLast(1))
        assertEquals("LEGACY_UNKNOWN_STATUS", unknownStatus.errorCode)

        val unknownShape = plan.history[4]
        assertEquals(HistoryStatus.UNKNOWN, unknownShape.status)
        assertEquals(lines[4], unknownShape.rawLegacy)
        assertEquals("LEGACY_MALFORMED", unknownShape.errorCode)
        assertTrue(unknownShape.sourceLabel.isEmpty())
        assertNull(unknownShape.legacyStamp.ifEmpty { null })

        val malformed = plan.history[5]
        assertEquals(lines[5], malformed.rawLegacy)
        assertEquals("LEGACY_MALFORMED", malformed.errorCode)
        assertTrue(plan.warnings.any { it.contains("Unrecognized legacy history") })
    }

    @Test
    fun blankHistoryProducesNoRows() {
        val plan = LegacyPrefsMigrator.plan(
            mapOf("recent_history" to " \n \n "),
            frameworkLocaleTag = "",
            nowMillis = now
        )
        assertTrue(plan.history.isEmpty())
        assertTrue(plan.settings.isEmpty())
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun statusParsingIsCaseInsensitiveAndBilingual() {
        val statuses = mapOf(
            "complete" to HistoryStatus.COMPLETE,
            "Tamamlandı" to HistoryStatus.COMPLETE,
            "TAMAMLANDI" to HistoryStatus.COMPLETE,
            "partial" to HistoryStatus.PARTIAL,
            "Kısmi" to HistoryStatus.PARTIAL,
            "failed" to HistoryStatus.FAILED,
            "Başarısız" to HistoryStatus.FAILED,
            "BAŞARISIZ" to HistoryStatus.FAILED,
            "cancelled" to HistoryStatus.CANCELLED,
            "iptal" to HistoryStatus.CANCELLED
        )
        for ((text, expected) in statuses) {
            val plan = LegacyPrefsMigrator.plan(
                mapOf("recent_history" to "1 Jan · 10:00|A|B|$text"),
                frameworkLocaleTag = null,
                nowMillis = now
            )
            assertEquals("status '$text'", expected, plan.history.single().status)
        }
    }
}
