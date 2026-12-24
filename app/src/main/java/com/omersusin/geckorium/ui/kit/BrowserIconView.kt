package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View

/**
 * A browser icon cut into a mineral shape.
 *
 * Adaptive icons bring their own background layer, so the shape can be filled
 * to the edge and can even morph. Old square icons are drawn smaller on a
 * neutral plate instead of being cropped.
 */
class BrowserIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val scratch = Matrix()
    private var source: Drawable? = null
    private var renderedFor = 0
    private var from = KitShape.COOKIE_4
    private var progress = 1f

    var shape = KitShape.COOKIE_4
        private set

    private val morphSpring by lazy(LazyThreadSafetyMode.NONE) {
        Motion.springValue(context, 0f) {
            progress = it
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        plate.color = attrColor(com.google.android.material.R.attr.colorSurfaceContainerHighest)
    }

    fun setIcon(icon: Drawable?) {
        if (icon === source && renderedFor == width && icon != null) return
        source = icon
        renderedFor = 0
        invalidate()
    }

    fun morphTo(next: KitShape, animate: Boolean = true) {
        if (next == shape) return
        from = shape
        shape = next
        if (animate) {
            morphSpring.snap(0f)
            morphSpring.to(1f)
        } else {
            morphSpring.snap(1f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height)
        if (size <= 0) return
        if (renderedFor != size) render(size)
        KitShape.morph(from, shape).writeTo(path, progress, width / 2f, height / 2f, size.toFloat(), scratch = scratch)
        canvas.drawPath(path, plate)
        if (paint.shader != null) canvas.drawPath(path, paint)
    }

    private fun render(size: Int) {
        renderedFor = size
        val bitmap = BrowserIcons.render(context, source, size)
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setTranslate((width - size) / 2f, (height - size) / 2f) })
        }
    }
}
