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

    /**
     * Accent, black theme, motion and haptics in one compact string. SQLite is
     * read off the main thread; without this copy the first frame would use the
     * default accent and the app would flash and recreate itself.
     */
    fun look(): List<String>? = prefs.getString(KEY_LOOK, null)?.split('|')

    fun setLook(values: List<String>) {
        prefs.edit().putString(KEY_LOOK, values.joinToString("|")).apply()
    }

    fun notificationPermissionPrompted(): Boolean =
        prefs.getBoolean(KEY_NOTIFICATION_PROMPTED, false)

    fun setNotificationPermissionPrompted() {
        // This flag must survive a process kill while the permission dialog is shown.
        prefs.edit().putBoolean(KEY_NOTIFICATION_PROMPTED, true).commit()
    }

    /**
     * A transfer waiting for the notification permission result. Older than
     * [PENDING_MAX_AGE_MS] is stale and discarded instead of starting later.
     */
    fun pendingTransfer(
        nowMillis: Long = System.currentTimeMillis(),
        maxAgeMillis: Long = PENDING_MAX_AGE_MS
    ): String? {
        val raw = prefs.getString(KEY_PENDING_TRANSFER, null) ?: return null
        val writtenAt = prefs.getLong(KEY_PENDING_TRANSFER_AT, 0L)
        if (writtenAt <= 0L || nowMillis - writtenAt > maxAgeMillis || writtenAt > nowMillis + 60_000L) {
            setPendingTransfer(null)
            return null
        }
        return raw
    }

    fun setPendingTransfer(value: String?, nowMillis: Long = System.currentTimeMillis()) {
        val editor = prefs.edit()
        if (value == null) {
            editor.remove(KEY_PENDING_TRANSFER)
            editor.remove(KEY_PENDING_TRANSFER_AT)
        } else {
            editor.putString(KEY_PENDING_TRANSFER, value)
            editor.putLong(KEY_PENDING_TRANSFER_AT, nowMillis)
        }
        // A permission grant can kill the process immediately after this write.
        editor.commit()
    }

    fun legacyThemeFallback(legacyPrefs: SharedPreferences): Int? =
        (legacyPrefs.all[KEY_THEME_MODE] as? Number)?.toInt()

    companion object {
        const val PREFS_NAME = "geckorium_ui"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LANGUAGE_TAG = "language_tag"
        private const val KEY_NOTIFICATION_PROMPTED = "notification_permission_prompted"
        private const val KEY_PENDING_TRANSFER = "pending_transfer"
        private const val KEY_PENDING_TRANSFER_AT = "pending_transfer_at"
        private const val PENDING_MAX_AGE_MS = 15L * 60L * 1000L
        private const val KEY_LOOK = "look"
    }
}
