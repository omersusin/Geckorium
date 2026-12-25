package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.BackupManifest
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

/** One backup folder. [usable] is false when it has no COMPLETE marker. */
data class BackupInfo(
    val path: String,
    val targetPackage: String,
    val createdAt: Long,
    val bytes: Long,
    val usable: Boolean,
    /** Made automatically before a restore. */
    val safety: Boolean
) {
    val name: String get() = path.substringAfterLast('/')
    val label: String get() = if (targetPackage.isEmpty()) "" else BrowserCatalog.labelFor(targetPackage)
}

/** [items] is null until the list was read once. */
data class BackupState(val items: List<BackupInfo>? = null) {
    val totalBytes: Long get() = items.orEmpty().sumOf { it.bytes }
}

/** Backups of target profiles. Nothing here is ever deleted without a tap. */
class BackupStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        job = graph.scope.launch { load() }
    }

    suspend fun delete(path: String): Boolean {
        if (!PATH.matches(path) || graph.transfers.isBusy) return false
        val ok = withContext(Dispatchers.IO) { RootHelper.exec("rm -rf ${BrowserPaths.q(path)}").success }
        load()
        return ok
    }

    /** Keeps the newest [keep] backups. Returns how many were deleted. */
    suspend fun prune(keep: Int): Int = remove { all -> all.filter { it.usable }.drop(keep) }

    suspend fun clear(): Int = remove { it }

    private suspend fun remove(choose: (List<BackupInfo>) -> List<BackupInfo>): Int {
        load()
        if (graph.transfers.isBusy) return 0
        val paths = choose(_state.value.items.orEmpty()).map { it.path }.filter(PATH::matches)
        val deleted = withContext(Dispatchers.IO) {
            paths.count { RootHelper.exec("rm -rf ${BrowserPaths.q(it)}").success }
        }
        load()
        return deleted
    }

    private suspend fun load() {
        val found = withContext(Dispatchers.IO) {
            runCatching { parse(RootHelper.exec(LIST_COMMAND).stdout) }.getOrNull()
        } ?: return
        _state.value = BackupState(found)
    }

    internal companion object {
        private val PATH = Regex("""^/data/local/tmp/geckorium/backup_(\d{8}_\d{6})(_safety)?$""")

        /** One root shell for the whole list instead of several per backup. */
        private const val LIST_COMMAND =
            "for d in /data/local/tmp/geckorium/backup_*; do [ -d \"\$d\" ] || continue; " +
                "c=0; [ -f \"\$d/COMPLETE\" ] && [ -f \"\$d/manifest.txt\" ] && c=1; " +
                "printf 'BACKUP\\t%s\\t%s\\n' \"\$d\" \"\$c\"; " +
                "grep -E '^(TARGET_PACKAGE|TOTAL_BYTES|PAYLOAD_BYTES|CREATED_AT_MS|DATE_MS)=' " +
                "\"\$d/manifest.txt\" 2>/dev/null; done"

        /** Newest first. Pure, so the format is covered by a unit test. */
        fun parse(output: String): List<BackupInfo> {
            val result = ArrayList<BackupInfo>()
            for (raw in output.lineSequence()) {
                val line = raw.trim('\r', ' ')
                if (line.startsWith("BACKUP\t")) {
                    val parts = line.split('\t')
                    val match = parts.getOrNull(1)?.let(PATH::matchEntire)
                    if (match == null) {
                        // Values below belong to a folder we do not manage.
                        result.add(BackupInfo("", "", 0, 0, usable = false, safety = false))
                        continue
                    }
                    result.add(
                        BackupInfo(
                            path = parts[1],
                            targetPackage = "",
                            createdAt = stamp(match.groupValues[1]),
                            bytes = 0,
                            usable = parts.getOrNull(2) == "1",
                            safety = match.groupValues[2].isNotEmpty()
                        )
                    )
                    continue
                }
                val current = result.lastOrNull() ?: continue
                val value = line.substringAfter('=', "")
                result[result.lastIndex] = when (line.substringBefore('=')) {
                    "TARGET_PACKAGE" ->
                        if (BackupManifest.isValidPackage(value)) current.copy(targetPackage = value) else current
                    "TOTAL_BYTES", "PAYLOAD_BYTES" ->
                        value.toLongOrNull()?.let { current.copy(bytes = it) } ?: current
                    "CREATED_AT_MS", "DATE_MS" ->
                        value.toLongOrNull()?.takeIf { it > 0 }?.let { current.copy(createdAt = it) } ?: current
                    else -> current
                }
            }
            return result.filter { it.path.isNotEmpty() }.sortedByDescending { it.createdAt }
        }

        private fun stamp(text: String): Long = runCatching {
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(text)?.time
        }.getOrNull() ?: 0L
    }
}
