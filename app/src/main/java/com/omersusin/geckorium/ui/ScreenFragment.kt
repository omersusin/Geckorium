package com.omersusin.geckorium.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.CallSuper
import androidx.fragment.app.Fragment
import androidx.viewbinding.ViewBinding
import com.google.android.material.R as M
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.R
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.kit.attrColor

/**
 * Base of every screen. A new screen is one layout plus one subclass:
 *
 * ```
 * class DemoFragment : ScreenFragment<FragmentDemoBinding>(FragmentDemoBinding::inflate) {
 *     override fun onReady(binding: FragmentDemoBinding, first: Boolean) { … }
 * }
 * ```
 *
 * Rules: read state with `collect(flow) { … }`, never keep a View in a field
 * outside the binding, and never start long work in a screen.
 */
abstract class ScreenFragment<B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup?, Boolean) -> B
) : Fragment() {

    private var bound: B? = null

    /** Valid between onReady and onDestroyView. */
    protected val binding: B get() = checkNotNull(bound) { "The view of $this is gone" }
    protected val isBound: Boolean get() = bound != null
    protected val graph: AppGraph get() = requireContext().graph

    /** True when the screen was opened with Shell.push and covers the tabs. */
    protected val isOverlay: Boolean get() = id == R.id.overlay

    /** Called once per view. [first] is false after rotation or recreation. */
    protected abstract fun onReady(binding: B, first: Boolean)

    /** The user tapped the tab of the visible screen: scroll to the top. */
    open fun onReselected() = Unit

    /** Return true when the screen used the back action itself. */
    open fun onBack(): Boolean = false

    final override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflate(inflater, container, false).also { bound = it }.root

    @CallSuper
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (isOverlay) {
            // An overlay is opaque and swallows touches, or the tabs below react.
            view.setBackgroundColor(view.attrColor(M.attr.colorSurface))
            view.isClickable = true
        }
        onReady(binding, savedInstanceState == null)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bound = null
    }
}
