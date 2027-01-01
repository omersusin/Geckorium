package com.omersusin.geckorium.core

/** The folders of one Chromium profile. On a PC [dataDir] and [baseDir] are the same folder ("User Data"). */
data class ChromiumProfile(
    val dataDir: String,
    val baseDir: String,
    val profileDir: String
) {
    val history: String get() = "$profileDir/History"
    val bookmarks: String get() = "$profileDir/Bookmarks"
    val preferences: String get() = "$profileDir/Preferences"
    val securePreferences: String get() = "$profileDir/Secure Preferences"
    val networkCookies: String get() = "$profileDir/Network/Cookies"
    val legacyCookies: String get() = "$profileDir/Cookies"
}

/** The folders of one Gecko profile. On a PC [dataDir], [filesDir] and [profileDir] are the same folder. */
data class GeckoProfile(
    val dataDir: String,
    val filesDir: String,
    /** Null for browsers that keep only the files of Android Components. */
    val profileDir: String?,
    val placesDb: String
)
