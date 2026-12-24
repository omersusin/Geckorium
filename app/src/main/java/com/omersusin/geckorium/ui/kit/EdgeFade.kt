package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.content.withStyledAttributes
import androidx.core.widget.NestedScrollView
import com.omersusin.geckorium.R

/**
 * Lets content melt into the background where it slides under a header or a
 * bar, instead of being cut off. The fade appears only while there is more to
 * scroll, so it also tells the user that the list goes on.
 */
class EdgeFade(private val view: View, attrs: AttributeSet?) {

    private val size = view.dp(24f)
    private val paint = Paint()
    private val matrix = Matrix()
    private var top = true
    private var bottom = false

    /** Colour behind the content. Set it when the parent is not the window. */
    @ColorInt var color: Int = 0
        set(value) {
            if (field == value) return
            field = value
            paint.shader = LinearGradient(
                0f, 0f, 0f, 1f, value or (0xFF shl 24), value and 0x00FFFFFF, Shader.TileMode.CLAMP
            )
            view.invalidate()
        }

    init {
        view.context.withStyledAttributes(attrs, R.styleable.EdgeFade) {
            top = getBoolean(R.styleable.EdgeFade_fadeTop, top)
            bottom = getBoolean(R.styleable.EdgeFade_fadeBottom, bottom)
        }
        color = view.attrColor(android.R.attr.colorBackground)
    }

    /** [above] and [below] are the hidden pixels in each direction. */
    fun draw(canvas: Canvas, above: Int, below: Int) {
        val y = view.scrollY.toFloat()
        if (top && above > 0) strip(canvas, y, size, above / size)
        if (bottom && below > 0) strip(canvas, y + view.height, -size, below / size)
    }

    private fun strip(canvas: Canvas, from: Float, length: Float, strength: Float) {
        matrix.setScale(1f, length)
        matrix.postTranslate(0f, from)
        paint.shader.setLocalMatrix(matrix)
        paint.alpha = (255 * strength.coerceIn(0f, 1f)).toInt()
        canvas.drawRect(0f, minOf(from, from + length), view.width.toFloat(), maxOf(from, from + length), paint)
    }
}

/**
 * Background for a bar that lies on moving content: solid behind the words,
 * then a short fade at the edge where the content comes out.
 */
class ShadeDrawable(
    @ColorInt private val color: Int,
    private val fade: Float,
    private val fadeAtTop: Boolean
) : Drawable() {

    private val solid = Paint().also { it.color = color }
    private val soft = Paint()

    override fun onBoundsChange(bounds: Rect) {
        val edge = (if (fadeAtTop) bounds.top else bounds.bottom).toFloat()
        soft.shader = LinearGradient(
            0f, inner(bounds), 0f, edge, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP
        )
    }

    private fun inner(b: Rect) = if (fadeAtTop) b.top + fade else b.bottom - fade

    override fun draw(canvas: Canvas) {
        val b = bounds
        val left = b.left.toFloat()
        val right = b.right.toFloat()
        val line = inner(b)
        if (fadeAtTop) {
            canvas.drawRect(left, b.top.toFloat(), right, line, soft)
            canvas.drawRect(left, line, right, b.bottom.toFloat(), solid)
        } else {
            canvas.drawRect(left, b.top.toFloat(), right, line, solid)
            canvas.drawRect(left, line, right, b.bottom.toFloat(), soft)
        }
    }

    override fun setAlpha(alpha: Int) {
        solid.alpha = alpha
        soft.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** NestedScrollView with [EdgeFade]. Use it for every scrolling screen. */
class FadeScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : NestedScrollView(context, attrs) {

    val fade = EdgeFade(this, attrs)

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val offset = computeVerticalScrollOffset()
        fade.draw(canvas, offset, computeVerticalScrollRange() - computeVerticalScrollExtent() - offset)
    }
}
