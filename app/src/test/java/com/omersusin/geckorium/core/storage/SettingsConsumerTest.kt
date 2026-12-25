package com.omersusin.geckorium.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Enforces the settings contract: every setting is a typed key with a
 * default, an accepted range, real consumers in app code and an explicit
 * migration rule. A new setting cannot be added without all five.
 */
class SettingsConsumerTest {

    private fun appJavaRoot(): File {
        val candidates = listOf(
            File("src/main/java"),
            File("app/src/main/java")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("main source root not found from ${File(".").absolutePath}")
    }

    private fun allMainKotlinFiles(): List<File> =
        appJavaRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()

    @Suppress("UNCHECKED_CAST")
    private fun SettingSpec<*>.asAny(): SettingSpec<Any> = this as SettingSpec<Any>

    private val expectedConsumers: Map<SettingConsumer, String> = mapOf(
        SettingConsumer.THEME to "THEME_MODE",
        SettingConsumer.LANGUAGE to "LANGUAGE_TAG",
        SettingConsumer.SOURCE_SELECTION to "SOURCE_PACKAGE",
        SettingConsumer.TARGET_SELECTION to "TARGET_PACKAGE",
        SettingConsumer.BACKUP_RETENTION to "BACKUP_RETENTION",
        SettingConsumer.HAPTICS to "HAPTIC_LEVEL",
        SettingConsumer.MOTION to "REDUCE_MOTION",
        SettingConsumer.ACCENT to "ACCENT",
        SettingConsumer.BLACK_THEME to "BLACK_THEME",
        SettingConsumer.START_CONTROL to "START_CONTROL",
        SettingConsumer.CATEGORIES_OFF to "CATEGORIES_OFF",
        SettingConsumer.KEEP_SCREEN_ON to "KEEP_SCREEN_ON",
        SettingConsumer.BACKUP_CHECK to "BACKUP_CHECK"
    )

    @Test
    fun everySettingHasTypedKeyDefaultRangeConsumerAndMigration() {
        val keys = HashSet<String>()
        for (spec in SettingsSchema.all) {
            assertTrue("setting key must be nonblank", spec.key.isNotBlank())
            assertTrue("duplicate setting key: ${spec.key}", keys.add(spec.key))
            assertTrue(
                "setting key must be stable snake_case: ${spec.key}",
                Regex("^[a-z][a-z0-9_]*$").matches(spec.key)
            )
            val typed = spec.asAny()
            assertTrue("default must validate for ${spec.key}", typed.validate(typed.defaultValue))

            when (spec.type) {
                SettingType.INT -> {
                    assertTrue("${spec.key} default must be Int", spec.defaultValue is Int)
                    assertTrue("${spec.key} needs an int range", spec.range is SettingRange.IntRange ||
                        spec.range is SettingRange.AllowedInts)
                    when (val range = spec.range) {
                        is SettingRange.IntRange -> {
                            val default = spec.defaultValue as Int
                            assertTrue(default in range.min..range.max)
                            assertFalse(typed.validate(range.min - 1))
                            assertFalse(typed.validate(range.max + 1))
                            assertTrue(typed.validate(range.min))
                            assertTrue(typed.validate(range.max))
                        }
                        is SettingRange.AllowedInts -> {
                            val default = spec.defaultValue as Int
                            assertTrue(default in range.values)
                            val rejected = (range.values.maxOrNull() ?: 0) + 1
                            assertFalse(typed.validate(rejected))
                            for (allowed in range.values) {
                                assertTrue(typed.validate(allowed))
                            }
                        }
                        else -> error("${spec.key} has incompatible range ${spec.range}")
                    }
                }
                SettingType.STRING -> {
                    assertTrue("${spec.key} default must be String", spec.defaultValue is String)
                    when (val range = spec.range) {
                        is SettingRange.AllowedStrings -> {
                            val default = spec.defaultValue as String
                            assertTrue(default in range.values)
                            assertFalse(typed.validate("__not_allowed__"))
                            for (allowed in range.values) {
                                assertTrue(typed.validate(allowed))
                            }
                        }
                        is SettingRange.PackageName -> {
                            val default = spec.defaultValue as String
                            assertEquals(range.allowEmpty, default.isEmpty())
                            assertTrue(typed.validate(default))
                            assertTrue(typed.validate("com.example.browser"))
                            assertFalse(typed.validate("not a package"))
                            assertFalse(typed.validate("../escape"))
                            assertFalse(typed.validate("a".repeat(range.maxLength + 1)))
                        }
                        is SettingRange.MaxLength -> {
                            val default = spec.defaultValue as String
                            assertTrue(typed.validate(default))
                            assertFalse(typed.validate("a".repeat(range.max + 1)))
                        }
                        else -> error("${spec.key} has incompatible range ${spec.range}")
                    }
                }
                SettingType.BOOLEAN -> {
                    assertTrue("${spec.key} default must be Boolean", spec.defaultValue is Boolean)
                    assertTrue(spec.range is SettingRange.AnyBoolean)
                    assertTrue(typed.validate(true))
                    assertTrue(typed.validate(false))
                }
            }

            assertNotNull("${spec.key} must declare a migration rule", spec.migration)
            when (val migration = spec.migration) {
                is SettingMigration.LegacyPref -> {
                    assertTrue(migration.prefKey.isNotBlank())
                    assertTrue(LegacyPrefsMigrator.LEGACY_PREF_KEYS.contains(migration.prefKey))
                }
                is SettingMigration.FrameworkLocale -> {
                    assertTrue(migration.source.isNotBlank())
                }
                SettingMigration.DefaultOnly -> Unit
            }
        }
    }

    @Test
    fun everySettingConsumerExistsInMainCodeAndEveryConsumerIsMapped() {
        assertEquals(SettingConsumer.entries.toSet(), expectedConsumers.keys)
        val files = allMainKotlinFiles()
        val schemaFile = files.firstOrNull { it.name == "SettingsSchema.kt" }
            ?: error("SettingsSchema.kt not found")
        val consumerSources = files.filter { it != schemaFile }
        for ((consumer, identifier) in expectedConsumers) {
            val marker = "SettingsSchema.$identifier"
            val referenced = consumerSources.any { file ->
                file.readText().contains(marker)
            }
            assertTrue(
                "setting consumer ${consumer.id} has no main-code reference to $marker",
                referenced
            )
        }
    }

    @Test
    fun allSpecsAreUniqueAndIndexedByKey() {
        val keys = SettingsSchema.all.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(
            setOf(
                "theme_mode",
                "language_tag",
                "source_package",
                "target_package",
                "backup_retention",
                "backup_check",
                "haptic_level",
                "reduce_motion",
                "accent",
                "black_theme",
                "start_control",
                "categories_off",
                "keep_screen_on"
            ),
            keys.toSet()
        )
        for (spec in SettingsSchema.all) {
            assertEquals(spec, SettingsSchema.byKey(spec.key))
        }
        assertNull(SettingsSchema.byKey("missing_key"))
    }

    @Test
    fun schemaMatchesApprovedSettingsAndDefaults() {
        assertEquals(
            -1,
            SettingsSchema.THEME_MODE.defaultValue
        )
        assertEquals(
            setOf(-1, 1, 2),
            (SettingsSchema.THEME_MODE.range as SettingRange.AllowedInts).values
        )
        assertEquals(
            SettingMigration.LegacyPref("theme_mode", PrefType.INT),
            SettingsSchema.THEME_MODE.migration
        )
        assertEquals(SettingConsumer.THEME, SettingsSchema.THEME_MODE.consumer)

        assertEquals("", SettingsSchema.LANGUAGE_TAG.defaultValue)
        assertEquals(SettingConsumer.LANGUAGE, SettingsSchema.LANGUAGE_TAG.consumer)
        assertTrue(SettingsSchema.LANGUAGE_TAG.migration is SettingMigration.FrameworkLocale)

        assertEquals(
            SettingMigration.LegacyPref("source_package", PrefType.STRING),
            SettingsSchema.SOURCE_PACKAGE.migration
        )
        assertEquals(
            SettingMigration.LegacyPref("target_package", PrefType.STRING),
            SettingsSchema.TARGET_PACKAGE.migration
        )

        assertEquals(5, SettingsSchema.BACKUP_RETENTION.defaultValue)
        val backupRange = SettingsSchema.BACKUP_RETENTION.range as SettingRange.IntRange
        assertEquals(1, backupRange.min)
        assertEquals(20, backupRange.max)
        assertEquals(SettingMigration.DefaultOnly, SettingsSchema.BACKUP_RETENTION.migration)
        assertEquals(
            SettingConsumer.BACKUP_RETENTION,
            SettingsSchema.BACKUP_RETENTION.consumer
        )
    }

    @Test
    fun storedValuesAreSanitizedThroughTheTypedSpec() {
        assertEquals(SettingsSchema.THEME_LIGHT, SettingsSchema.THEME_MODE.sanitizeStored("1"))
        assertEquals(SettingsSchema.THEME_DARK, SettingsSchema.THEME_MODE.sanitizeStored(" 2 "))
        assertEquals(SettingsSchema.THEME_FOLLOW_SYSTEM, SettingsSchema.THEME_MODE.sanitizeStored("0"))
        assertEquals(SettingsSchema.THEME_FOLLOW_SYSTEM, SettingsSchema.THEME_MODE.sanitizeStored("bogus"))

        assertEquals("tr", SettingsSchema.LANGUAGE_TAG.sanitizeStored("TR"))
        assertEquals("", SettingsSchema.LANGUAGE_TAG.sanitizeStored("fr"))
        assertEquals("", SettingsSchema.LANGUAGE_TAG.sanitizeStored(null))

        assertEquals(
            "org.example.browser",
            SettingsSchema.SOURCE_PACKAGE.sanitizeStored(" org.example.browser ")
        )
        assertEquals("", SettingsSchema.SOURCE_PACKAGE.sanitizeStored("bad package"))
        assertEquals("", SettingsSchema.TARGET_PACKAGE.sanitizeStored("bad package"))

        assertEquals(20, SettingsSchema.BACKUP_RETENTION.sanitizeStored("20"))
        assertEquals(1, SettingsSchema.BACKUP_RETENTION.sanitizeStored("1"))
        assertEquals(5, SettingsSchema.BACKUP_RETENTION.sanitizeStored("21"))
        assertEquals(5, SettingsSchema.BACKUP_RETENTION.sanitizeStored("0"))
        assertEquals(5, SettingsSchema.BACKUP_RETENTION.sanitizeStored("many"))
    }
}
