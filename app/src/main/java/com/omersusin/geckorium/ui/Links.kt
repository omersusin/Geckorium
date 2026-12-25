package com.omersusin.geckorium.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.fragment.app.Fragment
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.shell.shell

fun Context.copyText(label: String, text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * Opens an https link, in the browser [inPackage] when one is given. When no
 * app can open it, the link is copied instead.
 */
fun Fragment.openLink(url: String, inPackage: String? = null) {
    val target = url.trim()
    if (!target.startsWith("https://") || target.any { it.isWhitespace() }) {
        shell.message(getString(R.string.link_unavailable))
        return
    }
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(target)).addCategory(Intent.CATEGORY_BROWSABLE)
    if (inPackage != null && runCatching { startActivity(Intent(view).setPackage(inPackage)) }.isSuccess) return
    runCatching { startActivity(view) }.onFailure {
        requireContext().copyText(getString(R.string.link_clipboard_label), target)
        shell.message(getString(R.string.link_fallback_copied))
    }
}

fun Fragment.shareText(text: String, title: String, type: String = "text/plain", subject: String? = null) {
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_TEXT, text)
    if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
    runCatching { startActivity(Intent.createChooser(send, title)) }.onFailure {
        requireContext().copyText(title, text)
        shell.message(getString(R.string.support_prompt_share_failed))
    }
}

/** Launches another app. Returns false when it has no launcher screen. */
fun Fragment.openApp(packageName: String): Boolean = runCatching {
    val intent = requireContext().packageManager.getLaunchIntentForPackage(packageName) ?: return false
    startActivity(intent)
    true
}.getOrDefault(false)
