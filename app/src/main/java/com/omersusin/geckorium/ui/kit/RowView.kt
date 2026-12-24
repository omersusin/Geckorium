package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import androidx.annotation.DrawableRes
import androidx.core.content.withStyledAttributes
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.ViewRowBinding

/**
 * The one list row of the app: shape icon, title, supporting text, value and an
 * optional trailing control. Use it inside [GroupLayout].
 *
 * The whole row is the touch target. For [Trailing.TOGGLE] the row behaves as a
 * switch for TalkBack as well.
 */
class RowView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    enum class Trailing { NONE, CHEVRON, TOGGLE, EXTERNAL, CHECK }

    val binding = ViewRowBinding.inflate(LayoutInflater.from(context), this)
    private var onToggle: ((Boolean) -> Unit)? = null

    var trailing = Trailing.NONE
        set(value) {
            field = value
            binding.rowSwitch.isVisible = value == Trailing.TOGGLE
            binding.rowTrailingIcon.isVisible =
                value == Trailing.CHEVRON || value == Trailing.EXTERNAL || value == Trailing.CHECK
            when (value) {
                Trailing.CHEVRON -> binding.rowTrailingIcon.setImageResource(R.drawable.sym_chevron_right)
                Trailing.EXTERNAL -> binding.rowTrailingIcon.setImageResource(R.drawable.sym_open_in_new)
                Trailing.CHECK -> binding.rowTrailingIcon.setImageResource(R.drawable.sym_check)
                else -> Unit
            }
        }

    var title: CharSequence
        get() = binding.rowTitle.text
        set(value) {
            binding.rowTitle.text = value
        }

    var text: CharSequence?
        get() = binding.rowText.text
        set(value) {
            if (binding.rowText.text.toString() != value?.toString().orEmpty()) binding.rowText.text = value
            binding.rowText.isVisible = !value.isNullOrBlank()
        }

    var value: CharSequence?
        get() = binding.rowValue.text
        set(value) {
            binding.rowValue.text = value
            binding.rowValue.isVisible = !value.isNullOrBlank()
        }

    var isChecked: Boolean
        get() = binding.rowSwitch.isChecked
        set(value) {
            binding.rowSwitch.isChecked = value
        }

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        if (minimumHeight == 0) minimumHeight = dp(72)
        setPaddingRelative(dp(16), dp(12), dp(16), dp(12))
        isBaselineAligned = false
        context.withStyledAttributes(attrs, R.styleable.RowView) {
            title = getString(R.styleable.RowView_rowTitle).orEmpty()
            text = getString(R.styleable.RowView_rowText)
            value = getString(R.styleable.RowView_rowValue)
            trailing = Trailing.entries[getInt(R.styleable.RowView_rowTrailing, 0)]
            val icon = getResourceId(R.styleable.RowView_rowIcon, 0)
            if (icon != 0) {
                setIcon(
                    icon,
                    KitShape.of(getInt(R.styleable.RowView_kitShape, 0)),
                    Tone.of(getInt(R.styleable.RowView_tone, Tone.NEUTRAL.ordinal))
                )
            }
        }
    }

    fun setIcon(@DrawableRes icon: Int, shape: KitShape, tone: Tone, animate: Boolean = false) {
        showLeading(binding.rowIcon)
        binding.rowIcon.set(icon, shape, tone, animate)
    }

    fun setIcon(look: CategoryLook) = setIcon(look.icon, look.shape, look.tone)

    /** Shows a browser icon in a mineral shape instead of a symbol. */
    fun setBrowser(icon: Drawable?, shape: KitShape = KitShape.COOKIE_4) {
        showLeading(binding.rowBrowser)
        binding.rowBrowser.setIcon(icon)
        binding.rowBrowser.morphTo(shape, animate = false)
    }

    /** Shows source and target of a transfer as one overlapping pair. */
    fun setPair(source: Drawable?, target: Drawable?) {
        showLeading(binding.rowPair)
        binding.rowPair.set(source, target)
    }

    /** Removes the leading icon, for example in a recycled list row. */
    fun clearLeading() = showLeading(null)

    private fun showLeading(view: View?) {
        for (leading in listOf(binding.rowIcon, binding.rowBrowser, binding.rowPair)) {
            leading.isVisible = leading === view
        }
    }

    /** Small status mark at the end of the row. 0 removes it. */
    fun setBadge(@DrawableRes icon: Int, shape: KitShape = KitShape.CIRCLE, tone: Tone = Tone.NEUTRAL) {
        binding.rowBadge.isVisible = icon != 0
        if (icon != 0) binding.rowBadge.set(icon, shape, tone)
    }

    /** Turns the row into a switch. [listener] runs only for user changes. */
    fun setToggle(checked: Boolean, listener: (Boolean) -> Unit) {
        trailing = Trailing.TOGGLE
        binding.rowSwitch.isChecked = checked
        onToggle = listener
        setOnClickListener {
            val next = !binding.rowSwitch.isChecked
            binding.rowSwitch.isChecked = next
            Haptics.toggle(this, next)
            onToggle?.invoke(next)
        }
    }

    fun setAction(listener: (View) -> Unit) {
        setOnClickListener {
            Haptics.play(this, Haptics.Event.SELECT)
            listener(it)
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        binding.rowSwitch.isEnabled = enabled
        val alpha = if (enabled) 1f else 0.5f
        binding.rowIcon.alpha = alpha
        binding.rowBrowser.alpha = alpha
        binding.rowPair.alpha = alpha
        binding.rowTexts.alpha = alpha
        binding.rowValue.alpha = alpha
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (trailing == Trailing.TOGGLE) {
            info.className = Switch::class.java.name
            info.isCheckable = true
            @Suppress("DEPRECATION")
            info.isChecked = binding.rowSwitch.isChecked
        } else if (hasOnClickListeners()) {
            info.className = android.widget.Button::class.java.name
        }
    }
}
