package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.content.withStyledAttributes
import com.omersusin.geckorium.R

/**
 * Segmented group: rows with a 2dp gap that share one outer shape. It replaces
 * "card with a border that contains cards".
 *
 * Just add rows. The layout gives every visible child the right corners, also
 * when rows appear or disappear. A pressed row rounds its corners.
 */
class GroupLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private var color = 0
    private var outer = 0f
    private var inner = 0f
    private var gap = 0

    init {
        orientation = VERTICAL
        color = attrColor(com.google.android.material.R.attr.colorSurfaceContainer)
        outer = dp(28f)
        inner = dp(4f)
        gap = dp(2)
        context.withStyledAttributes(attrs, R.styleable.GroupLayout) {
            color = getColor(R.styleable.GroupLayout_groupColor, color)
            outer = getDimension(R.styleable.GroupLayout_groupOuterRadius, outer)
            inner = getDimension(R.styleable.GroupLayout_groupInnerRadius, inner)
            gap = getDimensionPixelSize(R.styleable.GroupLayout_groupGap, gap)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        shapeChildren()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun shapeChildren() {
        val shown = children.filter { it.visibility != View.GONE }
        shown.forEachIndexed { index, child ->
            val params = child.layoutParams as LayoutParams
            val margin = if (index == 0) 0 else gap
            if (params.topMargin != margin) params.topMargin = margin
            val top = if (index == 0) outer else inner
            val bottom = if (index == shown.lastIndex) outer else inner
            applySegment(child, color, top, bottom, dp(20f))
        }
    }

    companion object {
        /** Also used by RecyclerView rows, where every row is its own view. */
        fun applySegment(view: View, color: Int, top: Float, bottom: Float, pressed: Float) {
            val existing = view.getTag(R.id.tag_segment) as? SegmentDrawable
            if (existing != null) {
                existing.color = color
                existing.setCorners(top, bottom)
                return
            }
            val segment = SegmentDrawable(view.context, color, top, bottom, pressed)
            view.setTag(R.id.tag_segment, segment)
            val ink = view.attrColor(com.google.android.material.R.attr.colorOnSurface)
            view.background = RippleDrawable(rippleColor(ink), segment, null)
            view.clipToOutline = true
        }
    }
}

/** Rounded segment whose corners open up while it is pressed. */
class SegmentDrawable(
    context: Context,
    color: Int,
    private var top: Float,
    private var bottom: Float,
    private val pressedRadius: Float
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)
    private var press = 0f
    private val spring = Motion.springValue(context, 0f, Motion.Spatial.FAST) {
        press = it
        rebuild()
        invalidateSelf()
    }

    var color: Int
        get() = paint.color
        set(value) {
            if (paint.color == value) return
            paint.color = value
            invalidateSelf()
        }

    fun setCorners(top: Float, bottom: Float) {
        if (this.top == top && this.bottom == bottom) return
        this.top = top
        this.bottom = bottom
        rebuild()
        invalidateSelf()
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        spring.to(if (android.R.attr.state_pressed in state) 1f else 0f)
        return true
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) = rebuild()

    private fun rebuild() {
        val t = (top + (maxOf(top, pressedRadius) - top) * press).coerceAtLeast(0f)
        val b = (bottom + (maxOf(bottom, pressedRadius) - bottom) * press).coerceAtLeast(0f)
        radii.fill(t, 0, 4)
        radii.fill(b, 4, 8)
        rect.set(bounds)
        path.rewind()
        path.addRoundRect(rect, radii, Path.Direction.CW)
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)

    override fun getOutline(outline: Outline) {
        outline.alpha = 0f
        if (android.os.Build.VERSION.SDK_INT >= 30) outline.setPath(path)
        else outline.setRoundRect(bounds, minOf(top, bottom))
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    override fun setTintList(tint: ColorStateList?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
