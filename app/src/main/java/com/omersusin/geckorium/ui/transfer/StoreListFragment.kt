package com.omersusin.geckorium.ui.transfer

import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.MigrationCacheCleaner
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionPlan
import com.omersusin.geckorium.core.extensions.ExtensionReader
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.databinding.FragmentListBinding
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.kit.GroupedList
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ListEntry
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.openLink
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * After a transfer: the extensions that the store has to deliver. Each row opens
 * the page in the new browser. What is installed there already gets a check mark,
 * so the list can be worked through one by one.
 */
class StoreListFragment : ScreenFragment<FragmentListBinding>(FragmentListBinding::inflate) {

    private val recordId: Long get() = arguments?.getLong(ARG_ID) ?: 0L

    /** What the target has now. Null while nobody has looked. */
    private val installed = MutableStateFlow<List<BrowserExtension>?>(null)

    override fun onReady(binding: FragmentListBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.list.insetPadding(bottom = true, sides = false)
        binding.listHeader.title = getString(R.string.done_ext)
        binding.listHeader.onBack { shell.pop() }
        binding.listBar.isVisible = false
        val list = GroupedList(binding.list)
        collect(combine(graph.records.state, installed) { records, there -> records to there }) { (records, there) ->
            draw(list, records?.firstOrNull { it.id == recordId } ?: return@collect, there)
        }
    }

    override fun onStart() {
        super.onStart()
        // The user comes back from the store here.
        look()
    }

    private fun draw(list: GroupedList, record: HistoryRecord, there: List<BrowserExtension>?) {
        val engine = EngineKind.entries.firstOrNull { it.name == record.targetEngine } ?: EngineKind.UNKNOWN
        val open = StoreList.of(record)
        binding.listLoading.isVisible = false
        binding.listEmpty.root.isVisible = open.isEmpty()
        if (open.isEmpty()) {
            binding.listEmpty.emptyIcon.set(R.drawable.sym_extension, KitShape.PUFFY, Tone.NEUTRAL)
            binding.listEmpty.emptyTitle.setText(R.string.ext_empty)
            binding.listEmpty.emptyText.text = null
        }
        list.submit(open.map { extension ->
            val done = there != null && ExtensionPlan.find(extension, there, graph.twins) != null
            ListEntry.Row(extension.id, done) {
                title = extension.name
                text = if (done) getString(R.string.ext_there, record.targetLabel) else getString(R.string.ext_store)
                if (done) setIcon(R.drawable.sym_check, KitShape.COOKIE_9, Tone.MALACHITE)
                else setIcon(R.drawable.sym_extension, KitShape.PUFFY, Tone.AQUAMARINE)
                trailing = RowView.Trailing.EXTERNAL
                setAction { openLink(graph.twins.storeUrl(extension.id, extension.name, engine), record.targetPackage) }
            }
        })
    }

    private fun look() {
        val record = graph.records.state.value?.firstOrNull { it.id == recordId } ?: return
        if (!graph.access.state.value.ready || graph.transfers.isBusy) return
        viewLifecycleOwner.lifecycleScope.launch {
            installed.value = withContext(Dispatchers.IO) {
                runCatching {
                    val map = BrowserPaths.scan(record.targetPackage) ?: return@runCatching null
                    RootFiles(graph.app.cacheDir, "${MigrationCacheCleaner.PREFLIGHT}/store").use { files ->
                        val reader = ExtensionReader(files)
                        if (record.targetEngine == EngineKind.GECKO.name) map.gecko()?.let { reader.gecko(it) }
                        else map.chromium()?.let { reader.chromium(it) }
                    }
                }.getOrNull()
            } ?: installed.value
        }
    }

    companion object {
        private const val ARG_ID = "id"

        fun of(recordId: Long) = StoreListFragment().apply { arguments = bundleOf(ARG_ID to recordId) }
    }
}
