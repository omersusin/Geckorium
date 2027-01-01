package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.R as M
import com.omersusin.geckorium.R

/**
 * One card with rows in it: a hairline around the card and a hairline between
 * the rows. Cards never contain cards.
 *
 * Just add rows. Every visible child gets its slice of the card, also when
 * rows appear or disappear.
 */
class GroupLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    init {
        orientation = VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val shown = children.filter { it.visibility != View.GONE }
        shown.forEachIndexed { i, child -> CardSlice.apply(child, first = i == 0, last = i == shown.lastIndex) }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/**
 * The part of a card that belongs to one row. [GroupLayout] and [GroupedList]
 * both use it, so a short group and a long list look the same.
 */
class CardSlice private constructor(view: View, private val mask: Boolean) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = view.attrColor(M.attr.colorSurfaceContainer) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = view.attrColor(M.attr.colorOutlineVariant)
        style = Paint.Style.STROKE
        strokeWidth = view.dp(1f).coerceAtLeast(1f)
    }
    private val radius = view.resources.getDimension(R.dimen.gk_radius_card)
    private val area = Path()
    private val edge = Path()
    private var first = false
    private var last = false
    private var inset = 0f
    private var rtl = false

    private fun update(first: Boolean, last: Boolean, inset: Float, rtl: Boolean) {
        if (this.first == first && this.last == last && this.inset == inset && this.rtl == rtl) return
        this.first = first
        this.last = last
        this.inset = inset
        this.rtl = rtl
        rebuild()
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) = rebuild()

    private fun rebuild() {
        val h = line.strokeWidth / 2
        val l = bounds.left + h
        val r = bounds.right - h
        val t = bounds.top + if (first) h else 0f
        val b = bounds.bottom - if (last) h else 0f
        val top = if (first) radius else 0f
        val bottom = if (last) radius else 0f
        area.rewind()
        area.addRoundRect(l, t, r, b, floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom), Path.Direction.CW)
        edge.rewind()
        if (first && last) {
            edge.addPath(area)
            return
        }
        // Open at the side where the next row continues.
        if (first) {
            edge.moveTo(l, b)
            edge.lineTo(l, t + top)
            edge.arcTo(l, t, l + 2 * top, t + 2 * top, 180f, 90f, false)
            edge.lineTo(r - top, t)
            edge.arcTo(r - 2 * top, t, r, t + 2 * top, 270f, 90f, false)
            edge.lineTo(r, b)
        } else if (last) {
            edge.moveTo(r, t)
            edge.lineTo(r, b - bottom)
            edge.arcTo(r - 2 * bottom, b - 2 * bottom, r, b, 0f, 90f, false)
            edge.lineTo(l + bottom, b)
            edge.arcTo(l, b - 2 * bottom, l + 2 * bottom, b, 90f, 90f, false)
            edge.lineTo(l, t)
        } else {
            edge.moveTo(l, t)
            edge.lineTo(l, b)
            edge.moveTo(r, t)
            edge.lineTo(r, b)
        }
        if (last) return
        edge.moveTo(if (rtl) l else l + inset, b - h)
        edge.lineTo(if (rtl) r - inset else r, b - h)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(area, fill)
        if (!mask) canvas.drawPath(edge, line)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        fill.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        fun apply(view: View, first: Boolean, last: Boolean) {
            @Suppress("UNCHECKED_CAST")
            val parts = view.getTag(R.id.tag_segment) as? Pair<CardSlice, CardSlice> ?: run {
                val made = CardSlice(view, mask = false) to CardSlice(view, mask = true)
                view.setTag(R.id.tag_segment, made)
                // The mask keeps the press colour inside the round corners.
                view.background = RippleDrawable(rippleColor(view.attrColor(M.attr.colorOnSurface)), made.first, made.second)
                made
            }
            // The divider starts under the words, not under the icon.
            val inset = (view as? RowView)?.textStart ?: view.dp(16)
            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
            parts.first.update(first, last, inset.toFloat(), rtl)
            parts.second.update(first, last, inset.toFloat(), rtl)
        }
    }
}
