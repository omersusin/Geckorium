package com.omersusin.geckorium.ui.run

import android.graphics.drawable.Drawable
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentRunBinding
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.transfer.BrowserRef
import com.omersusin.geckorium.transfer.HistoryRecorder
import com.omersusin.geckorium.transfer.HistoryRecorder.toHistory
import com.omersusin.geckorium.transfer.Outcome
import com.omersusin.geckorium.transfer.PasswordFiles
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.ui.CoreText
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatDuration
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.kit.BrowserIcons
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.openApp
import com.omersusin.geckorium.ui.shell.shell
import com.omersusin.geckorium.ui.transfer.StoreList
import com.omersusin.geckorium.ui.transfer.StoreListFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Work in progress and its result on one screen, so the end of the way is the
 * same place where the gecko was walking.
 */
class RunFragment : ScreenFragment<FragmentRunBinding>(FragmentRunBinding::inflate) {

    private var sawWork = false
    private var resultShown = false
    private var ends = ""

    override fun onReady(binding: FragmentRunBinding, first: Boolean) {
        sawWork = false
        resultShown = false
        ends = ""
        binding.root.insetPadding(top = true, bottom = true)
        binding.runPercent.setPattern(getString(R.string.progress_percent, 0))
        binding.runHide.setOnClickListener { leave() }
        binding.runLog.setOnClickListener { shell.push(LogFragment()) }
        binding.runStop.setOnClickListener { askToStop() }
        onSheet(KEY_STOP) { if (it.getBoolean("yes")) graph.transfers.cancel() }
        onSheet(KEY_RESTORE) { answer ->
            val work = graph.transfers.state.value as? WorkState.Transferred ?: return@onSheet
            if (answer.getBoolean("yes")) shell.restore(work.backupPath, work.request.target.packageName)
        }
        onSheet(KEY_LEAVE) { answer ->
            if (!answer.getBoolean("yes")) return@onSheet
            graph.passwordFiles.forget()
            leave()
        }
        collect(combine(graph.passwordFiles.waiting, graph.passwordFiles.exposed) { waiting, file -> waiting to file }) {
            (waiting, file) -> drawPasswordFile(waiting, file)
        }
        collect(graph.transfers.state) { draw(it) }
        collect(flow { while (true) { emit(Unit); delay(1000) } }) {
            (graph.transfers.state.value as? WorkState.Active)?.let { tick(it) }
        }
    }

    /** Leaving a result means it was seen. Leaving running work hides it. */
    override fun onBack(): Boolean {
        if (askToLeave()) return true
        graph.transfers.dismiss()
        return false
    }

    /** Passwords that wait for a file are gone when the result is. True when the user has to decide. */
    private fun askToLeave(): Boolean {
        val waiting = graph.passwordFiles.waiting.value ?: return false
        if (graph.transfers.isBusy) return false
        ConfirmSheet.open(
            this, KEY_LEAVE,
            ConfirmSheet.Spec(
                title = getString(R.string.pwfile_leave_q),
                text = getString(R.string.pwfile_leave_text, waiting.targetLabel),
                yes = getString(R.string.pwfile_leave_yes),
                no = getString(R.string.pwfile_leave_no),
                icon = R.drawable.sym_key,
                tone = Tone.NEUTRAL
            )
        )
        return true
    }

    private fun leave() {
        if (askToLeave()) return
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
                showRoute(work.request.source, work.request.target)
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
        if (work !is WorkState.Active) ConfirmSheet.close(this, KEY_STOP)
        binding.root.keepScreenOn =
            work is WorkState.Active && graph.settings.get(SettingsSchema.KEEP_SCREEN_ON)
    }

    private fun drawActive(work: WorkState.Active) {
        if (resultShown) hideResult()
        val transfer = work as? WorkState.Transferring
        if (transfer != null) {
            showRoute(transfer.request.source, transfer.request.target)
        } else {
            (work as WorkState.Restoring).let { showRestore(it.targetPackage, it.targetLabel) }
        }
        Ledger.draw(binding.runRows, transfer?.tallies.orEmpty().map { it.toHistory().copy(state = it.state.name) }, before(transfer?.request), animate = sawWork)
        binding.runWay.stepHaptics = true
        binding.runWay.walkTo(if (work.percent < 0) 0.5f else work.percent / 100f, animate = sawWork)
        val now = RunText.now(requireContext(), work)
        if (binding.runNow.text.toString() != now) Motion.swap(binding.runNow) { binding.runNow.text = now }
        val known = work.percent >= 0
        binding.runPercent.isVisible = known
        binding.runBusy.isVisible = !known
        if (!known) binding.runBusy.showBusy()
        if (known) {
            binding.runPercent.setNumber(work.percent.toLong(), animate = sawWork)
            binding.runPercent.contentDescription = getString(R.string.run_percent_cd, work.percent)
        }
        binding.runStop.isVisible = transfer != null
        binding.runStop.isEnabled = transfer?.cancelling == false
        tick(work)
    }

    private fun tick(work: WorkState.Active) {
        binding.runTime.text = requireContext().formatDuration(System.currentTimeMillis() - work.startedAt)
    }

    private fun before(request: TransferRequest?) = request?.counts.orEmpty().mapKeys { it.key.name }

    private fun showRoute(source: BrowserRef, target: BrowserRef) = showEnds(
        source.packageName, target.packageName, source.label, target.label
    ) { BrowserIcons.load(requireContext(), source.packageName) }

    /** The source of a restore is a saved copy, so it gets the archive tile. */
    private fun showRestore(target: String, label: String) = showEnds(
        "archive", target, getString(R.string.run_from_backup), label.ifBlank { BrowserCatalog.labelFor(target) }
    ) { ContextCompat.getDrawable(requireContext(), R.drawable.kit_archive_tile) }

    private fun showEnds(source: String, target: String, from: String, to: String, icon: () -> Drawable?) {
        val key = "$source>$target"
        if (ends == key) return
        ends = key
        binding.runSource.setIcon(icon())
        binding.runTarget.setIcon(BrowserIcons.load(requireContext(), target))
        binding.runSourceName.text = from
        binding.runTargetName.text = to
        binding.runRoute.contentDescription = getString(R.string.route_a_to_b, from, to)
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
                danger = true
            )
        )
    }

    // ----------------------------------------------------------------- result

    /** The gecko finishes its walk first; then the words change. The rows stay. */
    private fun finish(back: Boolean) {
        if (resultShown) return
        val live = sawWork && Motion.enabled(requireContext())
        resultShown = true
        val way = binding.runWay
        way.stepHaptics = live
        binding.runFoot.isVisible = false
        binding.runHide.setIconResource(R.drawable.sym_close)
        binding.runHide.contentDescription = getString(R.string.action_close)
        if (!live) {
            way.walkTo(if (back) 0f else 1f, animate = false)
            showResult(animate = false)
            if (sawWork) Haptics.play(way, if (back) Haptics.Event.REJECT else Haptics.Event.CONFIRM)
            return
        }
        var done = false
        val show = {
            if (!done && isBound) {
                done = true
                way.onArrived = null
                if (back) Haptics.play(way, Haptics.Event.REJECT) else Haptics.landing(way)
                showResult(animate = true)
            }
        }
        way.onArrived = show
        way.walkTo(if (back) 0f else 1f)
        // A hidden window draws no frames, so the gecko may never arrive.
        way.postDelayed(show, 1600L)
    }

    private fun showResult(animate: Boolean) {
        binding.runHead.isVisible = false
        binding.resultHead.isVisible = true
        binding.resultMore.isVisible = true
        if (animate) Motion.enter(listOf(binding.resultHead, binding.resultMore))
        binding.resultTitle.post {
            if (isBound) binding.resultTitle.sendAccessibilityEvent(
                android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED
            )
        }
    }

    /** A restore started from the result: the screen turns back into a run. */
    private fun hideResult() {
        resultShown = false
        sawWork = false
        ends = ""
        binding.runHead.isVisible = true
        binding.resultHead.isVisible = false
        binding.resultMore.isVisible = false
        binding.runFoot.isVisible = true
        binding.runWay.onArrived = null
        binding.runScroll.scrollTo(0, 0)
        binding.runHide.setIconResource(R.drawable.sym_expand_more)
        binding.runHide.contentDescription = getString(R.string.run_hide)
    }

    private fun drawTransferred(work: WorkState.Transferred) {
        val r = binding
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

        // After a rollback nothing of this is in the target, so no numbers are shown.
        Ledger.draw(
            r.runRows, if (moved) work.tallies.map { it.toHistory() } else emptyList(), before(work.request), animate = sawWork
        )
        val raw = if (failure == null) HistoryRecorder.warnings(work.result) else listOf(CoreText.error(context, failure.error))
        val notes = CoreText.notes(context, raw)
        r.resultNotesTitle.isVisible = notes.main.isNotEmpty()
        ResultRows.notes(r.resultNotes, notes.main)

        val record = graph.records.state.value?.firstOrNull { it.id == work.historyId }
        r.resultExtensions.isVisible = record != null && StoreList.isUseful(record)
        r.resultExtensions.setAction { shell.push(StoreListFragment.of(work.historyId)) }
        r.resultRestore.isVisible = moved && canRestore
        r.resultRestore.text = getString(R.string.done_restore_text, target.label)
        r.resultRestore.setAction { askToRestore(work) }
        r.resultAgain.isVisible = moved
        r.resultAgain.setAction { again() }
        r.resultLog.setAction { shell.push(LogFragment()) }
        r.resultDone.setOnClickListener { leave() }
    }

    // ---- The way of passwords into a browser that wants a file ---------------------------

    private val createFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val resolver = requireContext().contentResolver
        if (uri != null) requireActivity().lifecycleScope.launch {
            val saved = graph.passwordFiles.save(resolver, uri)
            if (isBound) shell.message(getString(if (saved) R.string.pwfile_saved else R.string.pwfile_save_failed))
        }
    }

    /** Save the file, import it there, delete it. One row leads to the next. */
    private fun drawPasswordFile(waiting: PasswordFiles.Waiting?, file: PasswordFiles.Exposed?) {
        val row = binding.resultPasswords
        val work = graph.transfers.state.value as? WorkState.Transferred
        val target = file?.importInto.orEmpty().takeIf { it == work?.request?.target?.packageName }.orEmpty()
        row.isVisible = waiting != null || target.isNotEmpty()
        if (waiting != null) {
            row.title = getString(R.string.pwfile_save)
            row.text = getString(R.string.pwfile_save_text, waiting.targetLabel)
            row.trailing = RowView.Trailing.CHEVRON
            row.setAction {
                runCatching { createFile.launch(FILE_NAME) }
                    .onFailure { shell.message(getString(R.string.pwfile_save_failed)) }
            }
        } else if (target.isNotEmpty()) {
            row.title = getString(R.string.pwfile_import, BrowserCatalog.labelFor(target))
            row.text = getString(R.string.pwfile_import_text)
            row.trailing = RowView.Trailing.EXTERNAL
            row.setAction { if (!openApp(target)) shell.message(getString(R.string.picker_missing)) }
        }
        binding.resultFile.isVisible = file != null
        binding.resultFile.setAction {
            val resolver = requireContext().contentResolver
            viewLifecycleOwner.lifecycleScope.launch {
                val gone = graph.passwordFiles.delete(resolver)
                shell.message(getString(if (gone) R.string.pwfile_deleted else R.string.pwfile_delete_failed))
            }
        }
    }

    private fun drawRestored(work: WorkState.Restored) {
        val r = binding
        showRestore(work.targetPackage, work.targetLabel)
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
        for (view in listOf<View>(r.runRows, r.resultNotesTitle, r.resultNotes, r.resultExtensions, r.resultRestore, r.resultAgain)) {
            view.isVisible = false
        }
        r.resultLog.setAction { shell.push(LogFragment()) }
        r.resultDone.setOnClickListener { leave() }
    }

    private fun primary(text: String, icon: Int, action: () -> Unit) {
        val button = binding.resultAction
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
            tone = Tone.WARN
        )
    )

    private companion object {
        const val KEY_STOP = "stop"
        const val KEY_RESTORE = "restore"
        const val KEY_LEAVE = "leave"
        const val FILE_NAME = "passwords.csv"
    }
}
