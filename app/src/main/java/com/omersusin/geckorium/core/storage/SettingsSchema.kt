package com.omersusin.geckorium.core.storage

import com.omersusin.geckorium.core.PackageValidator

enum class SettingType { INT, STRING, BOOLEAN }

enum class PrefType { INT, STRING, BOOLEAN }

sealed class SettingRange {
    data class IntRange(val min: Int, val max: Int) : SettingRange()
    data class AllowedInts(val values: Set<Int>) : SettingRange()
    data class AllowedStrings(val values: Set<String>) : SettingRange()
    data class MaxLength(val max: Int) : SettingRange()
    data class PackageName(val allowEmpty: Boolean, val maxLength: Int = 256) : SettingRange()
    data object AnyBoolean : SettingRange()
}

enum class SettingConsumer(val id: String) {
    THEME("theme_applicator"),
    LANGUAGE("language_applicator"),
    SOURCE_SELECTION("source_selection"),
    TARGET_SELECTION("target_selection"),
    BACKUP_RETENTION("backup_pruner")
}

sealed class SettingMigration {
    /** Seed the setting once from the legacy SharedPreferences file. */
    data class LegacyPref(val prefKey: String, val prefType: PrefType) : SettingMigration()

    /** Seed the setting once from the framework locale list on first run. */
    data class FrameworkLocale(val source: String = "AppCompatDelegate.applicationLocales") :
        SettingMigration()

    /** New setting without legacy data; starts at its default. */
    data object DefaultOnly : SettingMigration()
}

/**
 * One typed app setting. [range] documents and enforces the accepted domain;
 * [validate] is the single executable definition used by both reads and
 * writes so a corrupt stored value can never leak past the repository.
 */
class SettingSpec<T>(
    val key: String,
    val type: SettingType,
    val defaultValue: T,
    val range: SettingRange,
    val consumer: SettingConsumer,
    val migration: SettingMigration,
    val encode: (T) -> String,
    val decode: (String) -> T?,
    val validate: (T) -> Boolean
) {
    fun normalize(value: T): T? = value.takeIf(validate)

    fun sanitizeStored(raw: String?): T {
        if (raw == null) return defaultValue
        val decoded = decode(raw) ?: return defaultValue
        return decoded.takeIf(validate) ?: defaultValue
    }

    fun acceptsStored(raw: String): Boolean {
        val decoded = decode(raw) ?: return false
        return validate(decoded)
    }
}

object SettingsSchema {
    const val THEME_FOLLOW_SYSTEM = -1
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    const val BACKUP_RETENTION_MIN = 1
    const val BACKUP_RETENTION_MAX = 20
    const val BACKUP_RETENTION_DEFAULT = 5

    private val THEME_VALUES = setOf(THEME_FOLLOW_SYSTEM, THEME_LIGHT, THEME_DARK)
    private val LANGUAGE_VALUES = setOf("", "en", "tr")

    val THEME_MODE: SettingSpec<Int> = SettingSpec(
        key = "theme_mode",
        type = SettingType.INT,
        defaultValue = THEME_FOLLOW_SYSTEM,
        range = SettingRange.AllowedInts(THEME_VALUES),
        consumer = SettingConsumer.THEME,
        migration = SettingMigration.LegacyPref("theme_mode", PrefType.INT),
        encode = { it.toString() },
        decode = { it.trim().toIntOrNull() },
        validate = { it in THEME_VALUES }
    )

    val LANGUAGE_TAG: SettingSpec<String> = SettingSpec(
        key = "language_tag",
        type = SettingType.STRING,
        defaultValue = "",
        range = SettingRange.AllowedStrings(LANGUAGE_VALUES),
        consumer = SettingConsumer.LANGUAGE,
        migration = SettingMigration.FrameworkLocale(),
        encode = { it },
        decode = { it.trim().lowercase().takeIf { tag -> tag in LANGUAGE_VALUES } },
        validate = { it in LANGUAGE_VALUES }
    )

    val SOURCE_PACKAGE: SettingSpec<String> = SettingSpec(
        key = "source_package",
        type = SettingType.STRING,
        defaultValue = "",
        range = SettingRange.PackageName(allowEmpty = true, maxLength = 256),
        consumer = SettingConsumer.SOURCE_SELECTION,
        migration = SettingMigration.LegacyPref("source_package", PrefType.STRING),
        encode = { it },
        decode = { raw -> raw.trim().takeIf { it.isNotEmpty() } ?: "" },
        validate = { allowedPackage(it) }
    )

    val TARGET_PACKAGE: SettingSpec<String> = SettingSpec(
        key = "target_package",
        type = SettingType.STRING,
        defaultValue = "",
        range = SettingRange.PackageName(allowEmpty = true, maxLength = 256),
        consumer = SettingConsumer.TARGET_SELECTION,
        migration = SettingMigration.LegacyPref("target_package", PrefType.STRING),
        encode = { it },
        decode = { raw -> raw.trim().takeIf { it.isNotEmpty() } ?: "" },
        validate = { allowedPackage(it) }
    )

    val BACKUP_RETENTION: SettingSpec<Int> = SettingSpec(
        key = "backup_retention",
        type = SettingType.INT,
        defaultValue = BACKUP_RETENTION_DEFAULT,
        range = SettingRange.IntRange(BACKUP_RETENTION_MIN, BACKUP_RETENTION_MAX),
        consumer = SettingConsumer.BACKUP_RETENTION,
        migration = SettingMigration.DefaultOnly,
        encode = { it.toString() },
        decode = { it.trim().toIntOrNull() },
        validate = { it in BACKUP_RETENTION_MIN..BACKUP_RETENTION_MAX }
    )

    val all: List<SettingSpec<*>> = listOf(
        THEME_MODE,
        LANGUAGE_TAG,
        SOURCE_PACKAGE,
        TARGET_PACKAGE,
        BACKUP_RETENTION
    )

    fun byKey(key: String): SettingSpec<*>? = all.firstOrNull { it.key == key }

    private fun allowedPackage(value: String): Boolean {
        if (value.isEmpty()) return true
        if (value.length > 256) return false
        if (value != value.trim()) return false
        return PackageValidator.isValid(value)
    }
}
