package com.omersusin.geckorium.ui.home

import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.databinding.FragmentHomeBinding
import com.omersusin.geckorium.root.RootHelper
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.transfer.BrowserState
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.device.ReceiveFragment
import com.omersusin.geckorium.ui.device.SendFragment
import com.omersusin.geckorium.ui.history.HistoryDetailFragment
import com.omersusin.geckorium.ui.history.HistoryLook
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.picker.BrowserPickerSheet
import com.omersusin.geckorium.ui.shell.AccessSheet
import com.omersusin.geckorium.ui.shell.RecoverySheet
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.flow.combine

/**
 * Home answers one question: from where to where? The gecko on the line
 * waits at the source until everything is ready, and one button leads on.
 */
class HomeFragment : ScreenFragment<FragmentHomeBinding>(FragmentHomeBinding::inflate) {

    private enum class Action { ACCESS, PICK, NEXT, PROGRESS, RESULT }

    private data class Model(val access: AccessState, val browsers: BrowserState, val work: WorkState)

    private var action = Action.NEXT
    private var drawn = false

    override fun onReady(binding: FragmentHomeBinding, first: Boolean) {
        drawn = false
        binding.root.insetPadding(top = true)
        binding.homeScroll.insetPadding(bottom = true, sides = false)
        binding.homeAccess.setOnClickListener { AccessSheet().open(childFragmentManager) }
        binding.homeSource.setOnClickListener { pick(Role.SOURCE) }
        binding.homeTarget.setOnClickListener { pick(Role.TARGET) }
        binding.homeRoute.setOnClickListener { binding.homeRoute.flick() }
        binding.homeSwap.setOnClickListener { swap() }
        binding.homeAction.setOnClickListener { act() }
        binding.homeSend.setAction { shell.push(SendFragment()) }
        binding.homeReceive.setAction { shell.push(ReceiveFragment()) }
        binding.homeRecovery.setAction { RecoverySheet().open(childFragmentManager) }

        collect(
            combine(graph.access.state, graph.browsers.state, graph.transfers.state, ::Model)
        ) { render(it) }
        collect(graph.transfers.interrupted) {
            binding.homeRecovery.isVisible = it != null
            if (it != null) binding.homeRecovery.text = getString(R.string.home_recovery_text, it.label)
        }
        collect(graph.records.state) { records ->
            val last = records?.firstOrNull()
            binding.homeLast.isVisible = last != null
            if (last != null) bindLast(last)
        }
    }

    override fun onReselected() {
        binding.homeScroll.smoothScrollTo(0, 0)
        binding.homeRoute.flick()
    }

    private fun render(model: Model) {
        val animate = drawn
        drawn = true
        renderAccess(model.access)
        val route = model.browsers.route
        val installed = model.browsers.installed
        val noSource = model.browsers.loaded && model.browsers.candidates(Role.SOURCE).isEmpty()
        val noTarget = model.browsers.loaded && !noSource && route.target == null &&
            model.browsers.candidates(Role.TARGET).none { it.packageName != route.source?.packageName }

        binding.homeSource.isVisible = !noSource
        binding.homeTarget.isVisible = !noSource && !noTarget
        binding.homeSwap.isEnabled = graph.browsers.canSwap()
        binding.homeSource.show(route.source?.packageName, route.source?.label, route.source?.icon, animate)
        binding.homeTarget.show(route.target?.packageName, route.target?.label, route.target?.icon, animate)
        binding.homeBetween.isVisible = !noSource && !noTarget
        binding.homeNotice.isVisible = noSource || noTarget
        if (noSource) {
            binding.homeNoticeTitle.setText(R.string.home_none_title)
            binding.homeNoticeText.setText(R.string.home_none_text)
        } else if (noTarget) {
            binding.homeNoticeTitle.setText(R.string.home_one_title)
            val only = installed.singleOrNull()?.takeIf { !it.canBeTarget }
            binding.homeNoticeText.text =
                if (only != null) getString(R.string.home_no_target, only.label)
                else getString(R.string.home_one_text)
        }

        val work = model.work
        val ready = when {
            work is WorkState.Transferring -> (work.percent / 100f).coerceIn(0f, 0.96f)
            work is WorkState.Transferred -> 1f
            !model.access.ready -> 0f
            !route.isValid -> 0f
            else -> 0.5f
        }
        binding.homeRoute.walkTo(ready, animate)
        setAction(
            when {
                work is WorkState.Active -> Action.PROGRESS
                work !is WorkState.Idle -> Action.RESULT
                !model.access.ready && !model.access.checking -> Action.ACCESS
                model.browsers.loaded && !route.isValid -> Action.PICK
                else -> Action.NEXT
            },
            animate
        )
        binding.homeAction.isEnabled = !(noSource || noTarget) || action != Action.PICK
    }

    private fun renderAccess(access: AccessState) {
        val (text, icon) = when {
            access.checking -> R.string.access_pill_checking to R.drawable.sym_pending
            access.mode == RootHelper.AccessMode.SU_ROOT ->
                R.string.access_pill_root to R.drawable.sym_verified_user
            access.mode == RootHelper.AccessMode.SHIZUKU_ROOT ->
                R.string.access_pill_shizuku to R.drawable.sym_verified_user
            else -> R.string.access_pill_none to R.drawable.sym_gpp_maybe
        }
        binding.homeAccess.setText(text)
        binding.homeAccess.setIconResource(icon)
    }

    private fun setAction(next: Action, animate: Boolean) {
        val text = when (next) {
            Action.ACCESS -> R.string.home_allow
            Action.PICK -> R.string.home_pick
            Action.NEXT -> R.string.home_next
            Action.PROGRESS -> R.string.home_show_progress
            Action.RESULT -> R.string.home_show_result
        }
        if (next == action && binding.homeAction.text == getString(text)) return
        action = next
        binding.homeAction.setText(text)
        binding.homeAction.setIconResource(
            when (next) {
                Action.ACCESS -> R.drawable.sym_lock_open
                Action.PICK -> R.drawable.sym_apps
                else -> R.drawable.sym_arrow_forward
            }
        )
        if (animate) Motion.enter(listOf(binding.homeAction), riseDp = 8f)
    }

    private fun act() {
        Haptics.play(binding.homeAction, Haptics.Event.SELECT)
        when (action) {
            Action.ACCESS -> AccessSheet().open(childFragmentManager)
            Action.PICK -> pick(if (graph.browsers.state.value.route.source == null) Role.SOURCE else Role.TARGET)
            Action.NEXT -> shell.openTab(R.id.tab_transfer)
            Action.PROGRESS, Action.RESULT -> shell.openRun()
        }
    }

    private fun pick(role: Role) {
        binding.homeRoute.look(if (role == Role.SOURCE) -1f else 1f)
        BrowserPickerSheet.open(this, role)
    }

    private fun swap() {
        if (!graph.browsers.swap()) {
            Haptics.play(binding.homeSwap, Haptics.Event.REJECT)
            return
        }
        Haptics.play(binding.homeSwap, Haptics.Event.SELECT)
        if (Motion.enabled(requireContext())) {
            binding.homeSwap.animate().rotationBy(180f).setDuration(Motion.ENTER)
                .setInterpolator(Motion.CURVE).start()
        }
    }

    private fun bindLast(last: HistoryRecord) {
        val row = binding.homeLast
        val look = HistoryLook.of(last.status)
        row.setIcon(look.icon, look.tone)
        row.title = getString(R.string.route_a_to_b, last.sourceLabel, last.targetLabel)
        val whenText = requireContext().formatWhen(last.createdAt)
        row.text = if (last.status == HistoryStatus.UNKNOWN) whenText
        else getString(R.string.day_time, getString(look.label), whenText)
        row.setAction { shell.push(HistoryDetailFragment.of(last.id)) }
    }
}
