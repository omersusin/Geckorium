package com.omersusin.geckorium.ui.picker

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.databinding.SheetPickerBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.transfer.BrowserState
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.ui.kit.GroupedList
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ListEntry
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.openLink

/** Chooses the source or the target. Changes the shared route directly. */
class BrowserPickerSheet : KitSheet<SheetPickerBinding>(SheetPickerBinding::inflate) {

    private val role get() = Role.entries[requireArguments().getInt("role")]

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        title = getString(if (role == Role.SOURCE) R.string.picker_from else R.string.picker_to)
        val browsers = requireContext().graph.browsers
        val list = GroupedList(binding.pickerList, M.attr.colorSurfaceContainerHigh)
        val draw = { submit(list, browsers.state.value) }
        binding.pickerSearch.doAfterTextChanged { draw() }
        collect(browsers.state) { draw() }
        browsers.refresh()
    }

    private fun submit(list: GroupedList, state: BrowserState) {
        val all = state.candidates(role)
        // Search only helps when the list does not fit on one screen.
        binding.pickerSearch.isVisible = all.size > 7
        val query = binding.pickerSearch.text?.toString()?.trim().orEmpty()
        val shown = all.filter { query.isEmpty() || it.label.contains(query, true) || it.packageName.contains(query, true) }
        val current = if (role == Role.SOURCE) state.route.source else state.route.target
        val entries = ArrayList<ListEntry>()
        shown.mapTo(entries) { browser ->
            val selected = browser.packageName == current?.packageName
            ListEntry.Row(browser.packageName, selected to browser.label) { bind(this, browser, selected) }
        }
        if (shown.isEmpty() && state.loaded) {
            entries += ListEntry.Row("empty", query) {
                setIcon(R.drawable.sym_search, KitShape.CIRCLE, Tone.NEUTRAL)
                title = getString(if (all.isEmpty()) R.string.home_none_title else R.string.picker_empty)
                text = if (all.isEmpty()) getString(R.string.home_none_text) else null
                trailing = RowView.Trailing.NONE
                isClickable = false
            }
        }
        entries += ListEntry.Row("manual", role) {
            setIcon(R.drawable.sym_add, KitShape.COOKIE_4, Tone.NEUTRAL)
            title = getString(R.string.picker_other)
            text = getString(R.string.picker_other_text)
            trailing = RowView.Trailing.CHEVRON
            setAction {
                PackageSheet.open(parentFragmentManager, role)
                dismiss()
            }
        }
        entries += ListEntry.Row("request", role) {
            setIcon(R.drawable.sym_campaign, KitShape.SUNNY, Tone.NEUTRAL)
            title = getString(R.string.picker_request)
            text = null
            trailing = RowView.Trailing.EXTERNAL
            setAction { openLink(SupportLinks.browserSupportUrl()) }
        }
        list.submit(entries)
    }

    private fun bind(row: RowView, browser: InstalledBrowser, selected: Boolean) {
        row.setBrowser(browser.icon, if (selected) KitShape.SUNNY else KitShape.COOKIE_4)
        row.title = browser.label
        val engine = getString(engineName(browser.engine))
        val lines = mutableListOf(engine)
        if (browser.engine == EngineKind.WEBVIEW) lines += getString(R.string.picker_source_only)
        // A browser the app does not know by name also shows its package.
        if (!browser.isKnown) lines += browser.packageName
        row.text = lines.joinToString("\n")
        row.trailing = if (selected) RowView.Trailing.CHECK else RowView.Trailing.NONE
        row.isSelected = selected
        row.setOnClickListener {
            val error = requireContext().graph.browsers.choose(role, browser)
            Haptics.play(it, if (error == null) Haptics.Event.CONFIRM else Haptics.Event.REJECT)
            if (error == null) dismiss() else row.text = getString(PackageSheet.message(error))
        }
    }

    companion object {
        fun open(owner: Fragment, role: Role) {
            BrowserPickerSheet().apply { arguments = bundleOf("role" to role.ordinal) }.open(owner.childFragmentManager)
        }

        fun engineName(engine: EngineKind): Int = when (engine) {
            EngineKind.GECKO -> R.string.engine_gecko
            EngineKind.CHROMIUM -> R.string.engine_chromium
            EngineKind.WEBVIEW -> R.string.engine_webview
            EngineKind.UNKNOWN -> R.string.engine_unknown
        }
    }
}
