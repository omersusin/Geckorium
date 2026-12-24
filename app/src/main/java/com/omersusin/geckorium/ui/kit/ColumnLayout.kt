package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.omersusin.geckorium.R

/**
 * Vertical column with the screen margins built in. On a wide window the
 * content stays [R.dimen.content_max] wide and centred, so lines never get too
 * long to read. Use it as the only child of a scroll view.
 */
class ColumnLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val margin = resources.getDimensionPixelSize(R.dimen.screen_margin)
    private val maxContent = resources.getDimensionPixelSize(R.dimen.content_max)

    init {
        orientation = VERTICAL
        setPadding(margin, paddingTop, margin, paddingBottom)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val side = maxOf(margin, (width - maxContent) / 2)
        if (paddingLeft != side) setPadding(side, paddingTop, side, paddingBottom)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
