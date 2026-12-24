package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView
import com.omersusin.geckorium.R

/** RecyclerView with the same margins and maximum width as [ColumnLayout]. */
class ColumnList @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    private val margin = resources.getDimensionPixelSize(R.dimen.screen_margin)
    private val maxContent = resources.getDimensionPixelSize(R.dimen.content_max)

    val fade = EdgeFade(this, attrs)

    init {
        clipToPadding = false
        setPadding(margin, paddingTop, margin, paddingBottom + margin)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val side = maxOf(margin, (MeasureSpec.getSize(widthSpec) - maxContent) / 2)
        if (paddingLeft != side) setPadding(side, paddingTop, side, paddingBottom)
        super.onMeasure(widthSpec, heightSpec)
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val offset = computeVerticalScrollOffset()
        fade.draw(canvas, offset, computeVerticalScrollRange() - computeVerticalScrollExtent() - offset)
    }
}
