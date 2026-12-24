package com.omersusin.geckorium.core.storage

import android.content.Context
import android.content.SharedPreferences

/**
 * Small synchronous cache used only before `super.onCreate` and for lightweight
 * UI state such as whether the notification permission explanation was shown.
 * SQLite remains the source of truth and is loaded off the main thread.
 */
class StartupPrefsCache(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun themeMode(): Int? = (prefs.all[KEY_THEME_MODE] as? Number)?.toInt()

    fun setThemeMode(value: Int) {
        prefs.edit().putInt(KEY_THEME_MODE, value).apply()
    }

    fun languageTag(): String? = prefs.getString(KEY_LANGUAGE_TAG, null)

    fun setLanguageTag(value: String) {
        prefs.edit().putString(KEY_LANGUAGE_TAG, value).apply()
    }

    fun notificationPermissionPrompted(): Boolean =
        prefs.getBoolean(KEY_NOTIFICATION_PROMPTED, false)

    fun setNotificationPermissionPrompted() {
        prefs.edit().putBoolean(KEY_NOTIFICATION_PROMPTED, true).apply()
    }

    fun legacyThemeFallback(legacyPrefs: SharedPreferences): Int? =
        (legacyPrefs.all[KEY_THEME_MODE] as? Number)?.toInt()

    companion object {
        const val PREFS_NAME = "geckorium_ui"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LANGUAGE_TAG = "language_tag"
        private const val KEY_NOTIFICATION_PROMPTED = "notification_permission_prompted"
    }
}
