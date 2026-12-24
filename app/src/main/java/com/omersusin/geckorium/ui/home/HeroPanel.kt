package com.omersusin.geckorium.ui.home

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.kit.RouteHeroView

/**
 * Hosts the two browser nodes and draws the route between their icons. Kept as
 * a layout, because the route has to follow the icons after every measure:
 * long names, big fonts and tablets all move them.
 */
class HeroPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val route = findViewById<RouteHeroView>(R.id.homeRoute) ?: return
        val source = findViewById<BrowserNodeView>(R.id.homeSource) ?: return
        val target = findViewById<BrowserNodeView>(R.id.homeTarget) ?: return
        route.setAnchors(
            source.left + source.icon.left + source.icon.width / 2f,
            source.top + source.icon.top + source.icon.height / 2f,
            target.left + target.icon.left + target.icon.width / 2f,
            target.top + target.icon.top + target.icon.height / 2f
        )
    }
}
