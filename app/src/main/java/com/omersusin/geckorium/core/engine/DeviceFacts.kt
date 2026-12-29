package com.omersusin.geckorium.core.engine

import android.content.Context
import android.os.Build
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.root.RootHelper

/** What a stranger has to know about a phone to explain a log. Nothing here tells who owns it. */
internal object DeviceFacts {

    suspend fun of(context: Context): Array<Pair<String, Any?>> = arrayOf(
        "app" to context.packageManager.getPackageInfo(context.packageName, 0).versionName,
        "android" to Build.VERSION.SDK_INT,
        "patch" to Build.VERSION.SECURITY_PATCH,
        "maker" to Build.MANUFACTURER,
        "model" to Build.MODEL,
        "abi" to Build.SUPPORTED_ABIS.firstOrNull(),
        "root" to RootHelper.accessMode(),
        "selinux" to RootHelper.exec("getenforce").stdout.trim(),
        "heap_mb" to Runtime.getRuntime().maxMemory() / 1_000_000,
        "free_mb" to context.filesDir.usableSpace / 1_000_000
    )

    fun browser(context: Context, packageName: String): Array<Pair<String, Any?>> {
        val info = runCatching { context.packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        // The name of an app that is not in the catalog could tell something about its user.
        val listed = BrowserCatalog.catalogEntry(packageName) != null
        return arrayOf(
            "name" to if (listed) BrowserCatalog.labelFor(packageName) else "UNLISTED",
            "version" to info?.versionName,
            "target_sdk" to info?.applicationInfo?.targetSdkVersion
        )
    }
}
