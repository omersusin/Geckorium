package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.core.content.withStyledAttributes
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.ViewScreenHeaderBinding

/** Screen title with an optional back button and one optional action. */
class ScreenHeader @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    val binding = ViewScreenHeaderBinding.inflate(LayoutInflater.from(context), this)

    var title: CharSequence
        get() = binding.headerTitle.text
        set(value) {
            binding.headerTitle.text = value
        }

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        context.withStyledAttributes(attrs, R.styleable.ScreenHeader) {
            title = getString(R.styleable.ScreenHeader_headerTitle).orEmpty()
            showBack(getBoolean(R.styleable.ScreenHeader_headerBack, false))
        }
    }

    fun showBack(show: Boolean) {
        binding.headerBack.isVisible = show
        setPaddingRelative(dp(if (show) 4 else 20), dp(8), dp(8), dp(8))
    }

    fun onBack(action: () -> Unit) {
        showBack(true)
        binding.headerBack.setOnClickListener {
            Haptics.play(it, Haptics.Event.SELECT)
            action()
        }
    }

    fun action(iconRes: Int, description: Int, onClick: (android.view.View) -> Unit) {
        binding.headerAction.isVisible = true
        binding.headerAction.setIconResource(iconRes)
        binding.headerAction.contentDescription = context.getString(description)
        binding.headerAction.setOnClickListener(onClick)
    }

    /** Moves TalkBack to the title after a screen change. */
    fun focusTitle() {
        binding.headerTitle.sendAccessibilityEvent(
            android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED
        )
    }
}
