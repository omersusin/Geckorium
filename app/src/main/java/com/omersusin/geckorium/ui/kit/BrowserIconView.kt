package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import com.google.android.material.R as M

/**
 * The real icon of an app in a rounded square, the same on every phone.
 *
 * Adaptive icons bring their own background, so they fill the square. Old
 * icons are drawn smaller on a quiet plate instead of being cropped.
 */
class BrowserIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var source: Drawable? = null
    private var renderedFor = 0

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        plate.color = attrColor(M.attr.colorSurfaceContainerHighest)
    }

    fun setIcon(icon: Drawable?) {
        if (icon === source && renderedFor == width && icon != null) return
        source = icon
        renderedFor = 0
        invalidate()
    }

    /** A chosen icon has a ring, so it needs a little room around it. */
    override fun setSelected(selected: Boolean) {
        if (selected != isSelected) renderedFor = 0
        super.setSelected(selected)
    }

    override fun onDraw(canvas: Canvas) {
        val box = minOf(width, height)
        val gap = if (isSelected) dp(5) else 0
        val size = box - 2 * gap
        if (size <= 0) return
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        if (renderedFor != size) {
            renderedFor = size
            paint.shader = BitmapShader(
                BrowserIcons.render(context, source, size), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
            ).apply { setLocalMatrix(Matrix().apply { setTranslate(left, top) }) }
        }
        val r = size * CORNER
        canvas.drawRoundRect(left, top, left + size, top + size, r, r, plate)
        canvas.drawRoundRect(left, top, left + size, top + size, r, r, paint)
        if (gap > 0) {
            val half = dp(1f)
            ring.strokeWidth = half * 2
            ring.color = attrColor(androidx.appcompat.R.attr.colorPrimary)
            val l = (width - box) / 2f + half
            val t = (height - box) / 2f + half
            canvas.drawRoundRect(l, t, l + box - 2 * half, t + box - 2 * half, r + gap, r + gap, ring)
        }
    }

    companion object {
        /** Corner radius as a share of the size. */
        const val CORNER = 0.24f
    }
}
