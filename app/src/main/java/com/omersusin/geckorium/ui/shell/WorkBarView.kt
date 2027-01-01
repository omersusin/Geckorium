package com.omersusin.geckorium.ui.shell

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.databinding.ViewWorkBarBinding
import com.omersusin.geckorium.transfer.Outcome
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.run.RunText

/**
 * Running work above the navigation bar. It appears when the user leaves the
 * Run screen and stays until the result was seen.
 */
class WorkBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val binding = ViewWorkBarBinding.inflate(LayoutInflater.from(context), this)
    private var shown = false

    fun onOpen(action: () -> Unit) {
        binding.workBarBody.setOnClickListener {
            Haptics.play(it, Haptics.Event.SELECT)
            action()
        }
    }

    /** [covered] is true while the Run screen itself is open. */
    fun render(work: WorkState, covered: Boolean) {
        val visible = work !is WorkState.Idle && !covered
        when (work) {
            is WorkState.Idle -> Unit
            is WorkState.Active -> active(work)
            is WorkState.Transferred -> finished(
                RunText.headline(context, work),
                when (work.outcome) {
                    Outcome.COMPLETE -> R.drawable.sym_check
                    Outcome.PARTIAL -> R.drawable.sym_info
                    else -> R.drawable.sym_error
                },
                when (work.outcome) {
                    Outcome.COMPLETE -> Tone.ACCENT
                    Outcome.PARTIAL -> Tone.WARN
                    else -> Tone.DANGER
                }
            )
            is WorkState.Restored -> finished(
                RunText.headline(context, work),
                if (work.ok) R.drawable.sym_check else R.drawable.sym_error,
                if (work.ok) Tone.ACCENT else Tone.DANGER
            )
        }
        setShown(visible)
    }

    private fun active(work: WorkState.Active) {
        val percent = work.percent
        val title = RunText.now(context, work)
        val category = (work as? WorkState.Transferring)?.tallies
            ?.firstOrNull { it.state == StepState.ACTIVE }?.category
        if (category != null) binding.workBarIcon.set(CategoryLook.of(category).icon, animate = true)
        else binding.workBarIcon.set(R.drawable.sym_route, animate = true)
        binding.workBarTitle.text = title
        binding.workBarProgress.isVisible = true
        binding.workBarProgress.isIndeterminate = percent < 0
        if (percent >= 0) binding.workBarProgress.setProgressCompat(percent, Motion.enabled(context))
        binding.workBarValue.text = if (percent >= 0) context.getString(R.string.progress_percent, percent) else ""
        binding.workBarBody.contentDescription =
            context.getString(R.string.run_bar_cd, title, percent.coerceAtLeast(0))
    }

    private fun finished(title: String, icon: Int, tone: Tone) {
        binding.workBarIcon.set(icon, tone, animate = true)
        binding.workBarTitle.text = title
        binding.workBarProgress.isVisible = false
        binding.workBarValue.text = ""
        binding.workBarBody.contentDescription = title + ". " + context.getString(R.string.home_show_result)
    }

    private fun setShown(next: Boolean) {
        if (next == shown && isVisible == next) return
        shown = next
        animate().cancel()
        if (!next) {
            isVisible = false
            return
        }
        isVisible = true
        if (!Motion.enabled(context)) {
            translationY = 0f
            alpha = 1f
            return
        }
        translationY = dp(40f)
        alpha = 0f
        animate().translationY(0f).alpha(1f).setDuration(Motion.ENTER).setInterpolator(Motion.CURVE).start()
    }
}
