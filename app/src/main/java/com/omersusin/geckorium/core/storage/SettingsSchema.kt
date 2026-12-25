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
    BACKUP_RETENTION("backup_pruner"),
    BACKUP_CHECK("backup_check"),
    HAPTICS("haptics"),
    MOTION("motion"),
    ACCENT("accent_overlay"),
    BLACK_THEME("black_overlay"),
    START_CONTROL("start_control"),
    CATEGORIES_OFF("category_switches"),
    KEEP_SCREEN_ON("run_screen")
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

    /** Compares every file of a new backup with the original. Off: only the databases. */
    val BACKUP_CHECK: SettingSpec<Boolean> = boolean("backup_check", false, SettingConsumer.BACKUP_CHECK)

    val HAPTIC_LEVEL: SettingSpec<Int> = SettingSpec(
        key = "haptic_level",
        type = SettingType.INT,
        defaultValue = 2,
        range = SettingRange.IntRange(0, 2),
        consumer = SettingConsumer.HAPTICS,
        migration = SettingMigration.DefaultOnly,
        encode = { it.toString() },
        decode = { it.trim().toIntOrNull() },
        validate = { it in 0..2 }
    )

    val REDUCE_MOTION: SettingSpec<Boolean> = boolean("reduce_motion", false, SettingConsumer.MOTION)
    val BLACK_THEME: SettingSpec<Boolean> = boolean("black_theme", false, SettingConsumer.BLACK_THEME)
    val KEEP_SCREEN_ON: SettingSpec<Boolean> =
        boolean("keep_screen_on", true, SettingConsumer.KEEP_SCREEN_ON)

    private val ACCENT_VALUES = setOf(
        "malachite", "azurite", "citrine", "rhodonite", "amethyst", "aquamarine", "wallpaper"
    )

    val ACCENT: SettingSpec<String> =
        choice("accent", "malachite", ACCENT_VALUES, SettingConsumer.ACCENT)

    /** "tap" is the normal button, "slide" asks for a deliberate drag. */
    val START_CONTROL: SettingSpec<String> =
        choice("start_control", "tap", setOf("tap", "slide"), SettingConsumer.START_CONTROL)

    /**
     * Categories the user switched off, as comma separated names. Passwords are
     * never remembered as "on": they need a decision for every transfer.
     */
    val CATEGORIES_OFF: SettingSpec<String> = SettingSpec(
        key = "categories_off",
        type = SettingType.STRING,
        defaultValue = "",
        range = SettingRange.MaxLength(400),
        consumer = SettingConsumer.CATEGORIES_OFF,
        migration = SettingMigration.DefaultOnly,
        encode = { it },
        decode = { it.trim() },
        validate = { it.length <= 400 }
    )

    private fun boolean(key: String, default: Boolean, consumer: SettingConsumer) = SettingSpec(
        key = key,
        type = SettingType.BOOLEAN,
        defaultValue = default,
        range = SettingRange.AnyBoolean,
        consumer = consumer,
        migration = SettingMigration.DefaultOnly,
        encode = { it.toString() },
        decode = { it.trim().lowercase().toBooleanStrictOrNull() },
        validate = { true }
    )

    private fun choice(key: String, default: String, values: Set<String>, consumer: SettingConsumer) =
        SettingSpec(
            key = key,
            type = SettingType.STRING,
            defaultValue = default,
            range = SettingRange.AllowedStrings(values),
            consumer = consumer,
            migration = SettingMigration.DefaultOnly,
            encode = { it },
            decode = { it.trim().lowercase() },
            validate = { it in values }
        )

    val all: List<SettingSpec<*>> = listOf(
        THEME_MODE,
        LANGUAGE_TAG,
        SOURCE_PACKAGE,
        TARGET_PACKAGE,
        BACKUP_RETENTION,
        BACKUP_CHECK,
        HAPTIC_LEVEL,
        REDUCE_MOTION,
        ACCENT,
        BLACK_THEME,
        START_CONTROL,
        CATEGORIES_OFF,
        KEEP_SCREEN_ON
    )

    fun byKey(key: String): SettingSpec<*>? = all.firstOrNull { it.key == key }

    private fun allowedPackage(value: String): Boolean {
        if (value.isEmpty()) return true
        if (value.length > 256) return false
        if (value != value.trim()) return false
        return PackageValidator.isValid(value)
    }
}
