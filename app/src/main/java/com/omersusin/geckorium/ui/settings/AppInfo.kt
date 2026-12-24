package com.omersusin.geckorium.ui.settings

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.omersusin.geckorium.core.DiagnosticInfo
import com.omersusin.geckorium.core.InstallMode
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.root.RootHelper.AccessMode

/** Facts about this installation. Everything here is safe to show and share. */
object AppInfo {

    fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()

    fun versionCode(context: Context): Long = runCatching {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    }.getOrDefault(0L)

    /**
     * Input for DiagnosticSummary. [last] is the newest own transfer; rows from
     * the old app are skipped because they carry no verified fields.
     */
    fun diagnostics(context: Context, access: AccessMode?, last: HistoryRecord?): DiagnosticInfo {
        val record = last?.takeUnless { it.isLegacy }
        return DiagnosticInfo(
            appVersionName = versionName(context),
            appVersionCode = versionCode(context),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            androidSdk = Build.VERSION.SDK_INT,
            installMode = when (access) {
                AccessMode.SU_ROOT -> InstallMode.ROOT_SU
                AccessMode.SHIZUKU_ROOT -> InstallMode.SHIZUKU_ROOT
                AccessMode.SHIZUKU_ADB -> InstallMode.SHIZUKU_ADB
                AccessMode.SHIZUKU_NO_PERMISSION -> InstallMode.SHIZUKU_NO_PERMISSION
                AccessMode.NONE, null -> InstallMode.NONE
            },
            sourcePackage = record?.sourcePackage.orEmpty(),
            sourceEngine = record?.sourceEngine.orEmpty(),
            targetPackage = record?.targetPackage.orEmpty(),
            targetEngine = record?.targetEngine.orEmpty(),
            lastStatus = record?.status?.name.orEmpty(),
            lastRoute = record?.route.orEmpty(),
            selectedCategories = record?.selectedCategories.orEmpty()
        )
    }
}
