package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View

/**
 * Two browser icons that overlap: source behind, target in front. One glance
 * tells which way a transfer went.
 */
class PairIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val path = Path()
    private val scratch = Matrix()
    private var source: Drawable? = null
    private var target: Drawable? = null
    private var sourceShader: BitmapShader? = null
    private var targetShader: BitmapShader? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        plate.color = attrColor(com.google.android.material.R.attr.colorSurfaceContainerHighest)
        // The gap between the icons is cut out, so any row colour shows through.
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun set(source: Drawable?, target: Drawable?) {
        this.source = source
        this.target = target
        sourceShader = null
        targetShader = null
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        sourceShader = null
        targetShader = null
    }

    override fun onDraw(canvas: Canvas) {
        val box = minOf(width, height).toFloat()
        if (box <= 0f) return
        val icon = box * 0.66f
        val back = icon / 2f
        val front = box - icon / 2f
        sourceShader = sourceShader ?: shader(source, icon)
        targetShader = targetShader ?: shader(target, icon)
        drawIcon(canvas, sourceShader, back, back, icon)
        KitShape.morph(KitShape.COOKIE_4, KitShape.COOKIE_4)
            .writeTo(path, 0f, front, front, icon + dp(6f), scratch = scratch)
        canvas.drawPath(path, cut)
        drawIcon(canvas, targetShader, front, front, icon)
    }

    private fun drawIcon(canvas: Canvas, shader: BitmapShader?, cx: Float, cy: Float, size: Float) {
        KitShape.morph(KitShape.COOKIE_4, KitShape.COOKIE_4).writeTo(path, 0f, cx, cy, size, scratch = scratch)
        canvas.drawPath(path, plate)
        shader ?: return
        shader.setLocalMatrix(Matrix().apply { setTranslate(cx - size / 2f, cy - size / 2f) })
        paint.shader = shader
        canvas.drawPath(path, paint)
    }

    private fun shader(icon: Drawable?, size: Float) = BitmapShader(
        BrowserIcons.render(context, icon, size.toInt().coerceAtLeast(1)), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
    )
}
