package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles

/**
 * Firefox Nightly and debug builds lock their secrets with Android Keystore.
 * The key never leaves the phone's Keystore, but root can ask it as the browser.
 */
internal class SealedValue(
    private val context: Context,
    private val session: TransferSession,
    private val files: RootFiles
) {
    /** The value stored under [name] in a preferences file of the browser, or null when it stays locked. */
    suspend fun open(packageName: String, path: String, name: String): String? {
        val sealed = PrefsXml.get(files.pullText(path), name)?.takeIf { it.isNotBlank() }
        if (sealed == null) {
            session.diary.add(DiaryCode.READ, "category" to "SEALED_VALUE", "found" to false)
            return null
        }
        val uid = BrowserPaths.uid(packageName) ?: return null
        val local = files.local("sealed")
        return try {
            local.writeText(sealed)
            session.script.unseal(local, uid, packageName, files, context.applicationInfo.sourceDir).also {
                session.diary.add(DiaryCode.READ, "category" to "SEALED_VALUE", "found" to true, "opened" to (it != null))
            }
        } finally {
            local.delete()
        }
    }
}
