package com.omersusin.geckorium.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.TrestleImportState
import com.omersusin.geckorium.core.TrestleImporter
import com.omersusin.geckorium.databinding.SheetTrestleBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone
import kotlinx.coroutines.launch

/** Copies settings, history and backups of the old Trestle app. Reads only. */
class TrestleSheet : KitSheet<SheetTrestleBinding>(SheetTrestleBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        title = getString(R.string.set_trestle)
        text = getString(R.string.trestle_import_desc)
        frame.sheetIcon.isVisible = true
        draw(TrestleImportState.Checking)
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch { draw(TrestleImporter.inspect(app)) }
        binding.trestleImport.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            draw(TrestleImportState.Importing)
            viewLifecycleOwner.lifecycleScope.launch {
                val state = TrestleImporter.importNow(app)
                draw(state)
                if (state is TrestleImportState.Success) {
                    app.graph.records.refresh()
                    app.graph.backups.refresh()
                }
            }
        }
    }

    private fun draw(state: TrestleImportState) {
        val (text, tone, icon) = when (state) {
            TrestleImportState.Checking -> look(R.string.trestle_status_checking, Tone.NEUTRAL, R.drawable.sym_pending)
            TrestleImportState.OldAppMissing -> look(R.string.trestle_status_missing, Tone.NEUTRAL, R.drawable.sym_info)
            TrestleImportState.RootRequired -> look(R.string.trestle_status_root, Tone.CITRINE, R.drawable.sym_gpp_maybe)
            TrestleImportState.Ready -> look(R.string.trestle_status_ready, Tone.AZURITE, R.drawable.sym_download)
            TrestleImportState.Importing -> look(R.string.trestle_status_importing, Tone.AZURITE, R.drawable.sym_hourglass_top)
            is TrestleImportState.Success -> look(0, Tone.MALACHITE, R.drawable.sym_check)
            is TrestleImportState.Failed -> look(R.string.trestle_status_failed, Tone.DANGER, R.drawable.sym_error)
            TrestleImportState.Skipped -> look(R.string.trestle_status_skipped, Tone.NEUTRAL, R.drawable.sym_info)
        }
        frame.sheetIcon.set(icon, if (tone == Tone.MALACHITE) KitShape.SUNNY else KitShape.COOKIE_6, tone, animate = true)
        binding.trestleState.text = if (state is TrestleImportState.Success) summary(state) else getString(text)
        val can = state is TrestleImportState.Ready || state is TrestleImportState.Failed ||
            state is TrestleImportState.Skipped || state is TrestleImportState.Success
        binding.trestleImport.isVisible = can || state is TrestleImportState.Importing
        binding.trestleImport.isEnabled = can
        binding.trestleImport.setText(
            when (state) {
                is TrestleImportState.Failed -> R.string.trestle_retry_button
                is TrestleImportState.Success -> R.string.trestle_reimport_button
                else -> R.string.trestle_import_button
            }
        )
    }

    private fun look(text: Int, tone: Tone, icon: Int) = Triple(text, tone, icon)

    private fun summary(state: TrestleImportState.Success): String {
        val s = state.summary
        val main = getString(
            if (state.alreadyImported) R.string.trestle_status_success_repeat else R.string.trestle_status_success,
            s.settings, s.history, s.prefsHistory, s.backupsAdopted
        )
        return if (s.backupsSkipped == 0) main
        else main + getString(R.string.trestle_status_backups_skipped, s.backupsSkipped)
    }
}
