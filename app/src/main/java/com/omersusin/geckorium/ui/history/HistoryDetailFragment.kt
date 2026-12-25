package com.omersusin.geckorium.ui.history

import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.core.storage.HistoryTally
import com.omersusin.geckorium.databinding.FragmentHistoryDetailBinding
import com.omersusin.geckorium.transfer.BackupState
import com.omersusin.geckorium.ui.CoreText
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatDuration
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.kit.BrowserIcons
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.attrColor
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.run.LogFragment
import com.omersusin.geckorium.ui.run.ResultRows
import com.omersusin.geckorium.ui.shell.shell
import com.omersusin.geckorium.ui.transfer.StoreList
import com.omersusin.geckorium.ui.transfer.StoreListFragment
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** One past transfer: what moved, what to know, and the ways back. */
class HistoryDetailFragment :
    ScreenFragment<FragmentHistoryDetailBinding>(FragmentHistoryDetailBinding::inflate) {

    val recordId: Long get() = arguments?.getLong(ARG_ID) ?: 0L
    private var drawnId = 0L

    override fun onReady(binding: FragmentHistoryDetailBinding, first: Boolean) {
        drawnId = 0L
        if (isOverlay) {
            binding.root.insetPadding(top = true)
            binding.detailScroll.insetPadding(bottom = true, sides = false)
            binding.detailHeader.onBack { shell.pop() }
        } else {
            binding.detailHeader.showBack(false)
            // Next to the list this screen lies on a panel, not on the window.
            binding.detailScroll.fade.color = binding.root.attrColor(M.attr.colorSurfaceContainer)
        }
        onSheet(KEY_DELETE) { if (it.getBoolean("yes")) delete() }
        onSheet(KEY_RESTORE) { answer ->
            val record = record() ?: return@onSheet
            if (answer.getBoolean("yes")) shell.restore(record.backupPath, record.targetPackage)
        }
        collect(combine(graph.records.state, graph.backups.state) { records, backups -> records to backups }) { (records, backups) ->
            val record = records?.firstOrNull { it.id == recordId } ?: return@collect
            draw(record, backups)
        }
        if (graph.access.state.value.ready) graph.backups.refresh()
    }

    private fun record(): HistoryRecord? = graph.records.state.value?.firstOrNull { it.id == recordId }

    private fun draw(record: HistoryRecord, backups: BackupState) {
        val b = binding
        val context = requireContext()
        val look = HistoryLook.of(record.status)
        b.detailPair.set(BrowserIcons.load(context, record.sourcePackage), BrowserIcons.load(context, record.targetPackage))
        b.detailTitle.text = getString(R.string.route_a_to_b, record.sourceLabel, record.targetLabel)
        b.detailBadge.set(look.icon, look.shape, look.tone)
        b.detailStatus.setText(look.label)
        b.detailWhen.isVisible = record.createdAt > 0 && !record.isLegacy
        b.detailWhen.value = if (record.createdAt > 0) context.formatWhen(record.createdAt) else null
        b.detailTook.isVisible = record.durationMs > 0
        b.detailTook.value = context.formatDuration(record.durationMs)
        b.detailFacts.isVisible = b.detailWhen.isVisible || b.detailTook.isVisible

        // Older rows know only which categories were chosen, not the numbers.
        val tallies = record.tallies.ifEmpty {
            record.selectedCategories.map { HistoryTally(it, state(record.status)) }
        }
        ResultRows.tallies(b.detailTallies, tallies)
        b.detailTalliesTitle.isVisible = b.detailTallies.isVisible

        val raw = record.warnings.ifEmpty {
            if (record.status == HistoryStatus.COMPLETE || record.status == HistoryStatus.UNKNOWN) emptyList()
            else listOf(CoreText.error(context, record.summary))
        }
        val notes = CoreText.notes(context, raw)
        b.detailNotesTitle.isVisible = !notes.isEmpty
        ResultRows.notes(b.detailNotes, notes.main + notes.technical)

        drawActions(record, backups)
        if (drawnId != record.id) {
            drawnId = record.id
            Motion.enter(b.detailColumn.children, riseDp = 16f)
        }
    }

    private fun drawActions(record: HistoryRecord, backups: BackupState) {
        val b = binding
        val installed = graph.browsers.state.value.installed.map { it.packageName }
        b.detailExtensions.isVisible = record.targetPackage in installed && StoreList.isUseful(record)
        b.detailExtensions.setAction { shell.push(StoreListFragment.of(record.id)) }
        b.detailAgain.isVisible = record.sourcePackage in installed && record.targetPackage in installed
        b.detailAgain.setAction {
            if (graph.browsers.selectPair(record.sourcePackage, record.targetPackage)) shell.openTab(R.id.tab_transfer)
        }
        val saved = backups.items?.firstOrNull { it.path == record.backupPath }
        val known = record.backupPath.isNotEmpty() && backups.items != null
        b.detailRestore.isVisible = known
        b.detailRestore.isEnabled = saved?.usable == true
        b.detailRestore.text = when {
            saved == null -> getString(R.string.hist_backup_gone)
            !saved.usable -> getString(R.string.bk_broken)
            else -> getString(R.string.done_restore_text, record.targetLabel)
        }
        b.detailRestore.setAction { askToRestore(record) }
        b.detailLog.isVisible = record.safeLog.isNotBlank()
        b.detailLog.setAction { shell.push(LogFragment.ofRecord(record.id)) }
        b.detailDelete.setAction { askToDelete() }
    }

    private fun state(status: HistoryStatus): String = when (status) {
        HistoryStatus.COMPLETE -> StepState.DONE.name
        HistoryStatus.PARTIAL -> StepState.PARTIAL.name
        HistoryStatus.FAILED -> StepState.FAILED.name
        else -> StepState.SKIPPED.name
    }

    private fun askToRestore(record: HistoryRecord) = ConfirmSheet.open(
        this, KEY_RESTORE,
        ConfirmSheet.Spec(
            title = getString(R.string.restore_q, record.targetLabel),
            text = getString(
                R.string.restore_q_text, requireContext().formatWhen(record.createdAt - record.durationMs)
            ),
            yes = getString(R.string.action_restore),
            no = getString(R.string.action_cancel),
            icon = R.drawable.sym_settings_backup_restore,
            tone = Tone.CITRINE
        )
    )

    private fun askToDelete() = ConfirmSheet.open(
        this, KEY_DELETE,
        ConfirmSheet.Spec(
            title = getString(R.string.hist_delete_q),
            text = getString(R.string.hist_delete_text),
            yes = getString(R.string.action_delete),
            no = getString(R.string.action_cancel),
            icon = R.drawable.sym_delete,
            shape = KitShape.SOFT_BOOM,
            danger = true
        )
    )

    private fun delete() {
        val overlay = isOverlay
        val shell = shell
        val records = graph.records
        val id = recordId
        Haptics.play(binding.root, Haptics.Event.CONFIRM)
        requireActivity().lifecycleScope.launch {
            records.delete(id)
            if (overlay) shell.pop()
        }
    }

    companion object {
        private const val ARG_ID = "id"
        private const val KEY_DELETE = "delete"
        private const val KEY_RESTORE = "restore"

        fun of(id: Long) = HistoryDetailFragment().apply { arguments = bundleOf(ARG_ID to id) }
    }
}
