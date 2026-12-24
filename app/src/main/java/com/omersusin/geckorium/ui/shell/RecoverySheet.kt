package com.omersusin.geckorium.ui.shell

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.SheetRecoveryBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.formatWhen
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone

/** Offered when the last transfer was killed half way and a backup exists. */
class RecoverySheet : KitSheet<SheetRecoveryBinding>(SheetRecoveryBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val transfers = requireContext().graph.transfers
        val found = transfers.interrupted.value ?: return dismiss()
        frame.sheetIcon.isVisible = true
        frame.sheetIcon.set(R.drawable.sym_warning, KitShape.SOFT_BOOM, Tone.CITRINE)
        title = getString(R.string.rec_title)
        text = getString(R.string.rec_text, found.label, requireContext().formatWhen(found.startedAt))
        binding.recoveryRestore.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            val shell = shell
            dismiss()
            shell.restore(found.backupPath, found.targetPackage)
        }
        binding.recoveryKeep.setOnClickListener {
            val shell = shell
            val done = getString(R.string.rec_kept)
            val failed = getString(R.string.recovery_archive_failed)
            transfers.keepInterrupted { ok -> shell.message(if (ok) done else failed) }
            dismiss()
        }
        binding.recoveryLater.setOnClickListener { dismiss() }
    }
}
