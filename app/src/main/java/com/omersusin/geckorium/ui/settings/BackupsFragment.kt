package com.omersusin.geckorium.ui.settings

import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.slider.Slider
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentBackupsBinding
import com.omersusin.geckorium.transfer.BackupInfo
import com.omersusin.geckorium.transfer.BackupState
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatSize
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.kit.BrowserIcons
import com.omersusin.geckorium.ui.kit.ChoiceSheet
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.GroupedList
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ListEntry
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.formatCount
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Every saved copy of a target browser: restore it, or free the space. */
class BackupsFragment : ScreenFragment<FragmentBackupsBinding>(FragmentBackupsBinding::inflate) {

    override fun onReady(binding: FragmentBackupsBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.backupList.insetPadding(bottom = true, sides = false)
        binding.backupHeader.onBack { shell.pop() }
        bindKeep()
        bindCheck()
        val list = GroupedList(binding.backupList)
        collect(combine(graph.backups.state, graph.access.state) { backups, access -> backups to access }) { (state, access) ->
            draw(list, state, access.ready || access.checking)
        }
        onSheet(KEY_ROW) { onRowChoice(it.getInt("index")) }
        onSheet(KEY_RESTORE) { answer ->
            val info = find(answer.getString("extra")) ?: return@onSheet
            if (answer.getBoolean("yes")) shell.restore(info.path, info.targetPackage)
        }
        onSheet(KEY_DELETE) { answer ->
            val path = answer.getString("extra") ?: return@onSheet
            if (answer.getBoolean("yes")) work { if (graph.backups.delete(path)) 1 else 0 }
        }
        onSheet(KEY_OLD) { if (it.getBoolean("yes")) work { graph.backups.prune(keep()) } }
        onSheet(KEY_ALL) { if (it.getBoolean("yes")) work { graph.backups.clear() } }
        if (graph.access.state.value.ready) graph.backups.refresh()
    }

    private fun keep() = graph.settings.get(SettingsSchema.BACKUP_RETENTION)

    private fun find(path: String?): BackupInfo? = graph.backups.state.value.items?.firstOrNull { it.path == path }

    private fun bindKeep() {
        binding.keepSlider.valueFrom = SettingsSchema.BACKUP_RETENTION_MIN.toFloat()
        binding.keepSlider.valueTo = SettingsSchema.BACKUP_RETENTION_MAX.toFloat()
        binding.keepSlider.value = keep().toFloat()
        binding.keepValue.text = keep().toString()
        binding.keepSlider.addOnChangeListener(Slider.OnChangeListener { slider, value, fromUser ->
            if (!fromUser) return@OnChangeListener
            Haptics.play(slider, Haptics.Event.SELECT)
            graph.settings.put(SettingsSchema.BACKUP_RETENTION, value.toInt())
            binding.keepValue.text = value.toInt().toString()
            drawOld(graph.backups.state.value)
        })
    }

    private fun bindCheck() {
        binding.backupCheck.setToggle(graph.settings.get(SettingsSchema.BACKUP_CHECK)) { on ->
            graph.settings.put(SettingsSchema.BACKUP_CHECK, on)
        }
    }

    private fun draw(list: GroupedList, state: BackupState, access: Boolean) {
        val items = state.items.orEmpty()
        binding.backupLoading.isVisible = state.items == null && access
        binding.backupTools.isVisible = items.isNotEmpty()
        binding.backupEmpty.root.isVisible = items.isEmpty() && (state.items != null || !access)
        binding.backupEmpty.emptyIcon.set(
            if (access) R.drawable.sym_archive else R.drawable.sym_shield_lock,
            if (access) KitShape.SQUARE else KitShape.COOKIE_4,
            if (access) Tone.NEUTRAL else Tone.CITRINE
        )
        binding.backupEmpty.emptyTitle.setText(if (access) R.string.bk_empty else R.string.access_pill_none)
        binding.backupEmpty.emptyText.setText(if (access) R.string.bk_empty_text else R.string.bk_need_access)
        binding.backupTotal.text = getString(R.string.bk_total, count(items.size), requireContext().formatSize(state.totalBytes))
        list.submit(items.map { info -> ListEntry.Row(info.path, info) { bind(this, info) } })
        drawOld(state)
    }

    private fun drawOld(state: BackupState) {
        val more = state.items.orEmpty().size > keep()
        binding.backupOld.text = getString(R.string.bk_old_text, keep())
        binding.backupOld.isEnabled = more
        binding.backupOld.setAction {
            ask(KEY_OLD, getString(R.string.bk_old_q), getString(R.string.bk_old_q_text, keep()), getString(R.string.action_delete))
        }
        binding.backupAll.setAction {
            ask(KEY_ALL, getString(R.string.bk_all_q), getString(R.string.bk_all_text), getString(R.string.bk_all))
        }
    }

    private fun bind(row: RowView, info: BackupInfo) {
        row.setBrowser(BrowserIcons.load(row.context, info.targetPackage))
        row.title = info.label.ifEmpty { getString(R.string.bk_unknown) }
        val facts = row.context.formatWhen(info.createdAt)
        val note = if (!info.usable) getString(R.string.bk_broken) else if (info.safety) getString(R.string.bk_safety) else null
        row.text = listOfNotNull(facts, note).joinToString("\n")
        row.value = if (info.bytes > 0) row.context.formatSize(info.bytes) else null
        row.setAction { open(info) }
    }

    private var opened: String? = null

    private fun open(info: BackupInfo) {
        opened = info.path
        if (!info.usable) return askToDelete(info)
        ChoiceSheet.open(
            this, KEY_ROW, info.label.ifEmpty { getString(R.string.bk_unknown) },
            listOf(getString(R.string.action_restore), getString(R.string.action_delete)), selected = -1
        )
    }

    private fun onRowChoice(index: Int) {
        val info = find(opened) ?: return
        // The first sheet has to be gone before the second one opens.
        binding.root.post {
            if (!isBound) return@post
            if (index == 0) askToRestore(info) else askToDelete(info)
        }
    }

    private fun askToRestore(info: BackupInfo) = ConfirmSheet.open(
        this, KEY_RESTORE,
        ConfirmSheet.Spec(
            title = getString(R.string.restore_q, info.label),
            text = getString(R.string.restore_q_text, requireContext().formatWhen(info.createdAt)),
            yes = getString(R.string.action_restore),
            no = getString(R.string.action_cancel),
            icon = R.drawable.sym_settings_backup_restore,
            tone = Tone.CITRINE,
            extra = info.path
        )
    )

    private fun askToDelete(info: BackupInfo) = ask(
        KEY_DELETE, getString(R.string.bk_delete_q),
        getString(
            R.string.bk_delete_text, info.label.ifEmpty { getString(R.string.bk_unknown) },
            requireContext().formatWhen(info.createdAt)
        ),
        getString(R.string.action_delete), info.path
    )

    private fun ask(key: String, title: String, text: String, yes: String, extra: String? = null) = ConfirmSheet.open(
        this, key,
        ConfirmSheet.Spec(
            title = title, text = text, yes = yes, no = getString(R.string.action_cancel),
            icon = R.drawable.sym_delete, shape = KitShape.SOFT_BOOM, danger = true, extra = extra
        )
    )

    /** Runs a deletion and says how many were removed. */
    private fun work(block: suspend () -> Int) {
        if (graph.transfers.isBusy) return shell.message(getString(R.string.set_busy))
        viewLifecycleOwner.lifecycleScope.launch {
            val removed = block()
            shell.message(
                if (removed > 0) getString(R.string.bk_deleted, count(removed)) else getString(R.string.bk_delete_failed)
            )
        }
    }

    private fun count(n: Int): String =
        resources.getQuantityString(R.plurals.n_backups, n, requireContext().formatCount(n.toLong()))

    private companion object {
        const val KEY_ROW = "row"
        const val KEY_RESTORE = "restore"
        const val KEY_DELETE = "delete"
        const val KEY_OLD = "old"
        const val KEY_ALL = "all"
    }
}
