package com.omersusin.geckorium.ui.run

import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.dynamicanimation.animation.DynamicAnimation
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentRunBinding
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.transfer.HistoryRecorder
import com.omersusin.geckorium.transfer.HistoryRecorder.toHistory
import com.omersusin.geckorium.transfer.Outcome
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.ui.CoreText
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatDuration
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.kit.BrowserIcons
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.ShadeDrawable
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.TransferMapView
import com.omersusin.geckorium.ui.kit.attrColor
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.openApp
import com.omersusin.geckorium.ui.shell.shell
import com.omersusin.geckorium.ui.transfer.ExtensionsFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

/**
 * Work in progress and its result on one screen, so the end of the way is the
 * same place where the gecko was walking.
 */
class RunFragment : ScreenFragment<FragmentRunBinding>(FragmentRunBinding::inflate) {

    private var sawWork = false
    private var resultShown = false
    private val twoColumns by lazy(LazyThreadSafetyMode.NONE) { resources.getBoolean(R.bool.nav_rail) }

    override fun onReady(binding: FragmentRunBinding, first: Boolean) {
        sawWork = false
        resultShown = false
        binding.head.root.insetPadding(top = true)
        binding.runFoot.insetPadding(bottom = true)
        binding.runPanel.insetPadding(top = twoColumns, bottom = true)
        if (!twoColumns) {
            binding.runPanel.fade.color = binding.root.attrColor(M.attr.colorSurfaceContainerLow)
            // The route scrolls behind both bars, so they need a ground.
            val ground = binding.root.attrColor(android.R.attr.colorBackground)
            binding.head.root.background = ShadeDrawable(ground, binding.root.dp(24f), fadeAtTop = false)
            binding.runFoot.background = ShadeDrawable(ground, binding.root.dp(24f), fadeAtTop = true)
        }
        binding.head.runPercent.setPattern(getString(R.string.progress_percent, 0))
        binding.head.runHide.setOnClickListener { leave() }
        binding.head.runLog.setOnClickListener { shell.push(LogFragment()) }
        binding.runStop.setOnClickListener { askToStop() }
        onSheet(KEY_STOP) { if (it.getBoolean("yes")) graph.transfers.cancel() }
        onSheet(KEY_RESTORE) { answer ->
            val work = graph.transfers.state.value as? WorkState.Transferred ?: return@onSheet
            if (answer.getBoolean("yes")) shell.restore(work.backupPath, work.request.target.packageName)
        }
        binding.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeMap() }
        collect(graph.transfers.state) { draw(it) }
        collect(flow { while (true) { emit(Unit); delay(1000) } }) {
            (graph.transfers.state.value as? WorkState.Active)?.let { tick(it) }
        }
    }

    /** Leaving a result means it was seen. Leaving running work hides it. */
    override fun onBack(): Boolean {
        graph.transfers.dismiss()
        return false
    }

    private fun leave() {
        when (val work = graph.transfers.state.value) {
            is WorkState.Active -> shell.pop()
            is WorkState.Transferred -> shell.resultClosed(work.outcome == Outcome.COMPLETE)
            else -> shell.resultClosed(false)
        }
    }

    // ---------------------------------------------------------------- running

    private fun draw(work: WorkState) {
        when (work) {
            // Android restored this screen, but the work ended long ago.
            is WorkState.Idle -> if (!sawWork) binding.root.post { if (isAdded) shell.pop() }
            is WorkState.Active -> drawActive(work)
            is WorkState.Transferred -> {
                setMapEnds(work.request.source.packageName, work.request.target.packageName)
                val back = work.outcome == Outcome.FAILED || work.outcome == Outcome.CANCELLED
                drawTransferred(work)
                finish(back)
            }
            is WorkState.Restored -> {
                drawRestored(work)
                finish(back = !work.ok)
            }
        }
        if (work !is WorkState.Idle) sawWork = true
        binding.root.keepScreenOn =
            work is WorkState.Active && graph.settings.get(SettingsSchema.KEEP_SCREEN_ON)
    }

    private fun drawActive(work: WorkState.Active) {
        if (resultShown) hideResult()
        val transfer = work as? WorkState.Transferring
        if (transfer != null) {
            setMapEnds(transfer.request.source.packageName, transfer.request.target.packageName)
        } else {
            setRestoreEnds((work as WorkState.Restoring).targetPackage)
        }
        binding.runMap.render(transfer?.tallies.orEmpty(), TransferMapView.Mode.RUNNING, animate = sawWork)
        binding.runMap.contentDescription = binding.runMap.describe()
        val now = RunText.now(requireContext(), work)
        if (binding.head.runNow.text.toString() != now) Motion.swap(binding.head.runNow) { binding.head.runNow.text = now }
        val known = work.percent >= 0
        binding.head.runPercent.isVisible = known
        binding.head.runBusy.isVisible = !known
        if (known) {
            binding.head.runPercent.setNumber(work.percent.toLong(), animate = sawWork)
            binding.head.runPercent.contentDescription = getString(R.string.run_percent_cd, work.percent)
        }
        binding.runStop.isInvisible = transfer == null
        binding.runStop.isEnabled = transfer?.cancelling == false
        tick(work)
    }

    private fun tick(work: WorkState.Active) {
        binding.head.runTime.text = requireContext().formatDuration(System.currentTimeMillis() - work.startedAt)
    }

    private fun setMapEnds(source: String, target: String) {
        val key = "$source>$target"
        if (binding.runMap.tag == key) return
        binding.runMap.tag = key
        binding.runMap.setEnds(
            BrowserIcons.load(requireContext(), source), BrowserIcons.load(requireContext(), target)
        )
    }

    /** The source of a restore is a saved copy, so it gets the archive tile. */
    private fun setRestoreEnds(target: String) {
        val key = "archive>$target"
        if (binding.runMap.tag == key) return
        binding.runMap.tag = key
        binding.runMap.setEnds(archiveIcon(), BrowserIcons.load(requireContext(), target))
    }

    private fun archiveIcon() = ContextCompat.getDrawable(requireContext(), R.drawable.kit_archive_tile)

    /** On a phone the head and the Stop button lie on top of the map. */
    private fun placeMap() {
        if (!isBound || resultShown) return
        if (twoColumns) binding.runMap.setInsets(0f, 0f)
        else binding.runMap.setInsets(
            binding.head.root.bottom.toFloat(),
            (binding.root.height - binding.runFoot.top).toFloat()
        )
    }

    private fun askToStop() {
        val work = graph.transfers.state.value as? WorkState.Transferring ?: return
        ConfirmSheet.open(
            this, KEY_STOP,
            ConfirmSheet.Spec(
                title = getString(R.string.run_stop_title),
                text = getString(R.string.run_stop_text, work.request.target.label),
                yes = getString(R.string.run_stop_yes),
                no = getString(R.string.run_stop_no),
                icon = R.drawable.sym_undo,
                shape = KitShape.SOFT_BOOM,
                danger = true
            )
        )
    }

    // ----------------------------------------------------------------- result

    /** The gecko finishes its walk first; then the result slides in. */
    private fun finish(back: Boolean) {
        if (resultShown) return
        val live = sawWork && Motion.enabled(requireContext())
        resultShown = true
        val map = binding.runMap
        val tallies = (graph.transfers.state.value as? WorkState.Transferred)?.tallies.orEmpty()
        val mode = if (back) TransferMapView.Mode.RETURNED else TransferMapView.Mode.ARRIVED
        binding.runFoot.isVisible = false
        binding.head.runHide.setIconResource(R.drawable.sym_close)
        binding.head.runHide.contentDescription = getString(R.string.action_close)
        if (!live) {
            map.render(tallies, mode, animate = false)
            showPanel(animate = false)
            if (sawWork) Haptics.play(map, if (back) Haptics.Event.REJECT else Haptics.Event.CONFIRM)
            return
        }
        var done = false
        val show = {
            if (!done && isBound) {
                done = true
                if (back) Haptics.play(map, Haptics.Event.REJECT) else Haptics.landing(map)
                showPanel(animate = true)
            }
        }
        map.onArrived = show
        map.render(tallies, mode, animate = true)
        // The walk back has no arrival, and a hidden window draws no frames.
        map.postDelayed(show, if (back) 700L else 2600L)
    }

    private fun showPanel(animate: Boolean) {
        val panel = binding.runPanel
        val head = listOf(binding.head.runPercent, binding.head.runBusy, binding.head.runNow, binding.head.runTime)
        if (animate) head.filter { it.isVisible }.forEach { view ->
            view.animate().alpha(0f).setDuration(Motion.FADE_FAST).withEndAction { view.isVisible = false }.start()
        } else head.forEach { it.isVisible = false }
        panel.isVisible = true
        panel.scrollTo(0, 0)
        panel.post {
            if (!isBound) return@post
            if (!twoColumns) {
                val top = (binding.root.height * PANEL_TOP).toInt()
                (panel.layoutParams as ViewGroup.MarginLayoutParams).let {
                    if (it.topMargin != top) {
                        it.topMargin = top
                        panel.requestLayout()
                    }
                }
                val bar = binding.head.runHide.bottom + binding.head.root.paddingTop
                binding.runMap.setFreeArea(bar.toFloat() * 0.6f, top.toFloat(), animate)
            }
            if (!animate) return@post
            panel.translationY = if (twoColumns) panel.dp(48f) else binding.root.height * (1f - PANEL_TOP)
            panel.alpha = if (twoColumns) 0f else 1f
            panel.animate().alpha(1f).setDuration(Motion.FADE).start()
            Motion.spring(panel, DynamicAnimation.TRANSLATION_Y, 0f, Motion.Spatial.SLOW)
            Motion.enter(binding.result.resultColumn.children, riseDp = 28f)
        }
        binding.result.resultTitle.post {
            if (isBound) binding.result.resultTitle.sendAccessibilityEvent(
                android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED
            )
        }
    }

    /** A restore started from the result: the screen turns back into a run. */
    private fun hideResult() {
        resultShown = false
        sawWork = false
        binding.runPanel.isVisible = false
        binding.runFoot.isVisible = true
        binding.runMap.setFreeArea(0f, 0f, animate = false)
        binding.runMap.tag = null
        binding.head.runHide.setIconResource(R.drawable.sym_expand_more)
        binding.head.runHide.contentDescription = getString(R.string.run_hide)
        for (view in listOf(binding.head.runNow, binding.head.runTime, binding.head.runPercent, binding.head.runBusy)) view.alpha = 1f
        binding.head.runNow.isVisible = true
        binding.head.runTime.isVisible = true
        binding.root.requestLayout()
    }

    private fun drawTransferred(work: WorkState.Transferred) {
        val r = binding.result
        val context = requireContext()
        val target = work.request.target
        val moved = work.outcome == Outcome.COMPLETE || work.outcome == Outcome.PARTIAL
        val route = getString(R.string.route_a_to_b, work.request.source.label, target.label)
        r.resultTitle.text = RunText.headline(context, work)
        r.resultText.text = RunText.aftermath(context, work)
            ?: getString(R.string.done_sub, route, context.formatDuration(work.duration))

        val failure = work.result as? MigrationResult.Failure
        val broken = failure?.aftermath == Aftermath.ROLLBACK_INCOMPLETE ||
            failure?.aftermath == Aftermath.CANCELLED_INCOMPLETE || failure?.aftermath == Aftermath.UNKNOWN
        val canRestore = work.backupPath.isNotEmpty()
        when {
            moved -> primary(getString(R.string.done_open, target.label), R.drawable.sym_open_in_new) {
                if (!openApp(target.packageName)) shell.message(getString(R.string.picker_missing))
            }
            broken && canRestore ->
                primary(getString(R.string.done_restore), R.drawable.sym_settings_backup_restore) { askToRestore(work) }
            else -> primary(getString(R.string.action_retry), R.drawable.sym_replay) { again() }
        }

        r.resultTallies.isVisible = moved
        if (moved) ResultRows.tallies(r.resultTallies, work.tallies.map { it.toHistory() })
        val raw = if (failure == null) HistoryRecorder.warnings(work.result) else listOf(CoreText.error(context, failure.error))
        val notes = CoreText.notes(context, raw)
        r.resultNotesTitle.isVisible = notes.main.isNotEmpty()
        ResultRows.notes(r.resultNotes, notes.main)

        val links = moved && TransferCategory.EXTENSIONS in work.request.categories &&
            work.request.extensionDecisions.any { it.decision == "STORE_LINKS_ONLY" || it.decision == "BRIDGE" }
        r.resultExtensions.isVisible = links
        r.resultExtensions.setAction { shell.push(ExtensionsFragment()) }
        r.resultRestore.isVisible = moved && canRestore
        r.resultRestore.text = getString(R.string.done_restore_text, target.label)
        r.resultRestore.setAction { askToRestore(work) }
        r.resultAgain.isVisible = moved
        r.resultAgain.setAction { again() }
        r.resultLog.setAction { shell.push(LogFragment()) }
        r.resultDone.setOnClickListener { leave() }
    }

    private fun drawRestored(work: WorkState.Restored) {
        val r = binding.result
        setRestoreEnds(work.targetPackage)
        r.resultTitle.text = RunText.headline(requireContext(), work)
        r.resultText.setText(if (work.ok) R.string.done_restored_text else R.string.done_restore_failed_text)
        if (work.ok && work.targetLabel.isNotBlank()) {
            primary(getString(R.string.done_open, work.targetLabel), R.drawable.sym_open_in_new) {
                if (!openApp(work.targetPackage)) shell.message(getString(R.string.picker_missing))
            }
        } else if (!work.ok) {
            primary(getString(R.string.action_retry), R.drawable.sym_replay) {
                shell.restore(work.backupPath, work.targetPackage)
            }
        } else {
            r.resultAction.isVisible = false
        }
        for (view in listOf<View>(r.resultTallies, r.resultNotesTitle, r.resultNotes, r.resultExtensions, r.resultRestore, r.resultAgain)) {
            view.isVisible = false
        }
        r.resultLog.setAction { shell.push(LogFragment()) }
        r.resultDone.setOnClickListener { leave() }
    }

    private fun primary(text: String, icon: Int, action: () -> Unit) {
        val button = binding.result.resultAction
        button.isVisible = true
        button.text = text
        button.setIconResource(icon)
        button.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            action()
        }
    }

    private fun again() {
        graph.transfers.dismiss()
        shell.openTab(R.id.tab_transfer)
    }

    private fun askToRestore(work: WorkState.Transferred) = ConfirmSheet.open(
        this, KEY_RESTORE,
        ConfirmSheet.Spec(
            title = getString(R.string.restore_q, work.request.target.label),
            text = getString(R.string.restore_q_text, requireContext().formatWhen(work.startedAt)),
            yes = getString(R.string.action_restore),
            no = getString(R.string.action_cancel),
            icon = R.drawable.sym_settings_backup_restore,
            shape = KitShape.COOKIE_9,
            tone = Tone.CITRINE
        )
    )

    private companion object {
        const val KEY_STOP = "stop"
        const val KEY_RESTORE = "restore"

        /** The result covers the screen from here down. */
        const val PANEL_TOP = 0.36f
    }
}
