package com.omersusin.geckorium.ui.home

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.content.withStyledAttributes
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.ViewBrowserNodeBinding
import com.omersusin.geckorium.ui.kit.Motion

/** One end of the route on Home. The whole row is the button that changes the browser. */
class BrowserNodeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val binding = ViewBrowserNodeBinding.inflate(LayoutInflater.from(context), this)
    private var shownPackage: String? = null
    private var describe = 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        context.withStyledAttributes(attrs, R.styleable.BrowserNodeView) {
            binding.nodeLabel.text = getString(R.styleable.BrowserNodeView_nodeLabel)
            describe = getResourceId(R.styleable.BrowserNodeView_nodeDescription, 0)
        }
    }

    /** [packageName] is null when nothing is chosen. */
    fun show(packageName: String?, name: String?, drawable: Drawable?, animate: Boolean) {
        val text = name ?: context.getString(R.string.home_choose)
        contentDescription = if (describe != 0) context.getString(describe, text) else text
        if (shownPackage == packageName && binding.nodeName.text == text) return
        val changed = animate && shownPackage != null
        shownPackage = packageName
        val change = {
            binding.nodeName.text = text
            binding.nodeIcon.setIcon(drawable)
        }
        if (changed) Motion.swap(binding.nodeBody, change) else change()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.addAction(
            AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.home_change_cd)
            )
        )
    }
}
