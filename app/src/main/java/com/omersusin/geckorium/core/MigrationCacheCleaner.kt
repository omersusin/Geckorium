package com.omersusin.geckorium.core

import java.io.File

/**
 * Removes stale sensitive temporary copies left in the app cache by an
 * interrupted conversion or process death. Only known migration prefixes are
 * touched so unrelated cache files are preserved.
 */
object MigrationCacheCleaner {

    private val STALE_DIRS = listOf("cross_engine", "trestle_import")

    private val STALE_PREFIXES = listOf(
        "gecko_merge_",
        "chromium_path_",
        "jpatch_",
        "firefox_idb_",
        "s_"
    )

    fun cleanup(cacheDir: File): Int {
        var removed = 0
        for (name in STALE_DIRS) {
            val dir = File(cacheDir, name)
            if (!dir.exists()) continue
            if (dir.deleteRecursively()) removed++
        }
        val files = cacheDir.listFiles() ?: return removed
        for (file in files) {
            if (!file.isFile) continue
            if (STALE_PREFIXES.any { file.name.startsWith(it) } && file.delete()) {
                removed++
            }
        }
        return removed
    }
}
