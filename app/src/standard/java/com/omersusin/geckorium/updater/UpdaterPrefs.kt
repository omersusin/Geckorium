package com.omersusin.geckorium.updater

import android.content.Context

internal class UpdaterPrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var channel: UpdateChannel
        get() = UpdateChannel.fromKey(prefs.getString(KEY_CHANNEL, null))
        set(value) {
            prefs.edit().putString(KEY_CHANNEL, value.key).apply()
        }

    var autoCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()
        }

    var installedChannel: UpdateChannel
        get() = UpdateChannel.fromKey(prefs.getString(KEY_INSTALLED_CHANNEL, null))
        set(value) {
            prefs.edit().putString(KEY_INSTALLED_CHANNEL, value.key).apply()
        }

    var lastCheckAtMillis: Long
        get() = prefs.getLong(KEY_LAST_CHECK_AT, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_CHECK_AT, value).apply()
        }

    fun lastInstallResultKind(): InstallResultKind? {
        val raw = prefs.getString(KEY_LAST_INSTALL_KIND, null) ?: return null
        return InstallResultKind.entries.firstOrNull { it.name == raw }
    }

    fun pending(): PendingUpdateInfo? {
        val versionCode = prefs.getInt(KEY_PENDING_VERSION, 0)
        if (versionCode <= 0) return null
        return PendingUpdateInfo(
            versionCode = versionCode,
            channel = UpdateChannel.fromKey(prefs.getString(KEY_PENDING_CHANNEL, null)),
            sessionId = prefs.getInt(KEY_PENDING_SESSION, -1),
            apkPath = prefs.getString(KEY_PENDING_APK, "").orEmpty(),
            sha256 = prefs.getString(KEY_PENDING_SHA, "").orEmpty(),
            state = prefs.getString(KEY_PENDING_STATE, PendingState.STARTED)
                ?: PendingState.STARTED
        )
    }

    fun savePending(info: PendingUpdateInfo) {
        prefs.edit()
            .putInt(KEY_PENDING_VERSION, info.versionCode)
            .putString(KEY_PENDING_CHANNEL, info.channel.key)
            .putInt(KEY_PENDING_SESSION, info.sessionId)
            .putString(KEY_PENDING_APK, info.apkPath)
            .putString(KEY_PENDING_SHA, info.sha256)
            .putString(KEY_PENDING_STATE, info.state)
            .remove(KEY_LAST_INSTALL_KIND)
            .commit()
    }

    fun markWaitingUser(sessionId: Int) {
        prefs.edit()
            .putString(KEY_PENDING_STATE, PendingState.WAITING_USER)
            .putInt(KEY_PENDING_SESSION, sessionId)
            .commit()
    }

    fun recordInstallResult(state: String, kind: InstallResultKind) {
        prefs.edit()
            .putString(KEY_PENDING_STATE, state)
            .putString(KEY_LAST_INSTALL_KIND, kind.name)
            .remove(KEY_PENDING_SESSION)
            .commit()
    }

    fun clearPending() {
        prefs.edit()
            .remove(KEY_PENDING_VERSION)
            .remove(KEY_PENDING_CHANNEL)
            .remove(KEY_PENDING_SESSION)
            .remove(KEY_PENDING_APK)
            .remove(KEY_PENDING_SHA)
            .remove(KEY_PENDING_STATE)
            .remove(KEY_LAST_INSTALL_KIND)
            .commit()
    }

    private companion object {
        const val PREFS_NAME = "updater_prefs"
        const val KEY_CHANNEL = "channel"
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_INSTALLED_CHANNEL = "installed_channel"
        const val KEY_LAST_CHECK_AT = "last_check_at"
        const val KEY_PENDING_VERSION = "pending_version"
        const val KEY_PENDING_CHANNEL = "pending_channel"
        const val KEY_PENDING_SESSION = "pending_session"
        const val KEY_PENDING_APK = "pending_apk"
        const val KEY_PENDING_SHA = "pending_sha"
        const val KEY_PENDING_STATE = "pending_state"
        const val KEY_LAST_INSTALL_KIND = "last_install_kind"
    }
}

internal class SharedPrefsUpdaterCache(context: Context) : UpdaterCacheStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(channel: UpdateChannel): CachedHttpResponse? {
        val prefix = channel.key
        val body = prefs.getString("${prefix}_body", null) ?: return null
        return CachedHttpResponse(
            etag = prefs.getString("${prefix}_etag", "").orEmpty(),
            body = body,
            fetchedAtMillis = prefs.getLong("${prefix}_fetched_at", 0L)
        )
    }

    override fun write(channel: UpdateChannel, value: CachedHttpResponse) {
        val prefix = channel.key
        prefs.edit()
            .putString("${prefix}_etag", value.etag)
            .putString("${prefix}_body", value.body)
            .putLong("${prefix}_fetched_at", value.fetchedAtMillis)
            .apply()
    }

    override fun clear(channel: UpdateChannel) {
        val prefix = channel.key
        prefs.edit()
            .remove("${prefix}_etag")
            .remove("${prefix}_body")
            .remove("${prefix}_fetched_at")
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "updater_cache"
    }
}
