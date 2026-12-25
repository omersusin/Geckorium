package com.omersusin.geckorium.core.probe

import android.content.Context
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.root.RootHelper

/** Asks [ProfileProbeMain] for the real number of items in a profile. */
internal class ProfileProbe(private val context: Context) {

    suspend fun gecko(profile: GeckoProfile): Map<TransferCategory, Long> {
        val dir = profile.profileDir
        return run(
            ProfileCounts.Kind.GECKO_PLACES to profile.placesDb,
            ProfileCounts.Kind.GECKO_COOKIES to (BrowserPaths.geckoCookies(profile) ?: ""),
            ProfileCounts.Kind.GECKO_LOGINS to "${profile.dataDir}/databases/logins2.sqlite",
            ProfileCounts.Kind.GECKO_TABS to
                "${profile.filesDir}/mozilla_components_session_storage_gecko.json",
            ProfileCounts.Kind.GECKO_LOGINS to (dir?.let { "$it/logins2.sqlite" } ?: ""),
            ProfileCounts.Kind.GECKO_ADDRESSES to "${profile.dataDir}/databases/autofill.sqlite"
        )
    }

    suspend fun chromium(profile: ChromiumProfile): Map<TransferCategory, Long> = run(
        ProfileCounts.Kind.CHROMIUM_HISTORY to profile.history,
        ProfileCounts.Kind.CHROMIUM_BOOKMARKS to profile.bookmarks,
        ProfileCounts.Kind.CHROMIUM_COOKIES to (BrowserPaths.chromiumCookies(profile) ?: ""),
        ProfileCounts.Kind.CHROMIUM_LOGINS to "${profile.profileDir}/Login Data",
        ProfileCounts.Kind.CHROMIUM_ADDRESSES to "${profile.profileDir}/Web Data",
        ProfileCounts.Kind.CHROMIUM_TABS to "${profile.dataDir}/app_tabs/0/tab_state0"
    )

    private suspend fun run(vararg files: Pair<ProfileCounts.Kind, String>): Map<TransferCategory, Long> {
        val args = files.filter { it.second.startsWith("/") }
            .joinToString(" ") { (kind, path) -> BrowserPaths.q("${kind.name}=$path") }
        if (args.isEmpty()) return emptyMap()
        val command = "mkdir -p $WORK_DIR && chmod 700 $WORK_DIR; " +
            "CLASSPATH=${BrowserPaths.q(context.applicationInfo.sourceDir)} " +
            "app_process /system/bin ${ProfileProbeMain::class.java.name} $WORK_DIR $args 2>/dev/null"
        return runCatching { ProfileCounts.parse(RootHelper.exec(command).stdout) }.getOrDefault(emptyMap())
    }

    private companion object {
        const val WORK_DIR = "/data/local/tmp/geckorium"
    }
}
