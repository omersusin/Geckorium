package com.omersusin.geckorium.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.DiagnosticSummary
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.databinding.SheetDiagnosticsBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.copyText
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.openLink
import kotlinx.coroutines.flow.combine

/** Shows exactly what a bug report would contain before anything is opened. */
class DiagnosticsSheet : KitSheet<SheetDiagnosticsBinding>(SheetDiagnosticsBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val graph = requireContext().graph
        title = getString(R.string.set_bug)
        text = getString(R.string.set_diag_text)
        frame.sheetIcon.isVisible = true
        frame.sheetIcon.set(R.drawable.sym_bug_report, KitShape.COOKIE_7, Tone.AZURITE)
        collect(combine(graph.access.state, graph.records.state) { access, records -> access.mode to records }) { (mode, records) ->
            val info = AppInfo.diagnostics(requireContext(), mode, records?.firstOrNull { !it.isLegacy })
            val summary = DiagnosticSummary.render(info)
            binding.diagnosticsText.text = summary
            binding.diagnosticsIssue.setOnClickListener {
                Haptics.play(it, Haptics.Event.CONFIRM)
                openLink(DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, info))
                dismiss()
            }
            binding.diagnosticsCopy.setOnClickListener {
                Haptics.play(it, Haptics.Event.SELECT)
                requireContext().copyText(getString(R.string.set_diag), summary)
                binding.diagnosticsCopy.setText(R.string.set_diag_copied)
            }
        }
    }
}
