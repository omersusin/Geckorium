package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.transfer.PasswordFiles
import com.omersusin.geckorium.transfer.ReceiveStore

/** Turns an app icon into a square bitmap that can be cut into any shape. */
object BrowserIcons {

    /** Null for an app that is gone. A file with passwords has a picture of its own. */
    fun load(context: Context, packageName: String): Drawable? {
        if (packageName == PasswordFiles.SOURCE) return ContextCompat.getDrawable(context, R.drawable.kit_password_tile)
        if (packageName == ReceiveStore.SOURCE) return ContextCompat.getDrawable(context, R.drawable.kit_device_tile)
        return runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
    }

    fun render(context: Context, source: Drawable?, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val icon = source ?: ContextCompat.getDrawable(context, R.drawable.sym_language)?.mutate()?.apply {
            setTint(context.attrColor(M.attr.colorOnSurfaceVariant))
        } ?: return bitmap
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && icon is AdaptiveIconDrawable) {
            // Layers are 108dp wide with a 72dp visible window.
            val bleed = size / 4
            for (layer in listOf(icon.background, icon.foreground)) {
                layer?.setBounds(-bleed, -bleed, size + bleed, size + bleed)
                layer?.draw(canvas)
            }
        } else {
            val inset = (size * if (source == null) 0.28f else 0.16f).toInt()
            icon.setBounds(inset, inset, size - inset, size - inset)
            icon.draw(canvas)
        }
        return bitmap
    }
}
