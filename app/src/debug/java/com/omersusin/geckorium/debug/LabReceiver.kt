package com.omersusin.geckorium.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.CoreMessages
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.TransferPlan
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.transfer.HistoryRecorder
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.transfer.toRef
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Runs the real engine without tapping. For tests on a phone or an emulator.
 * Open Geckorium first, then as root:
 *
 *   am broadcast -n com.omersusin.geckorium.debug/com.omersusin.geckorium.debug.LabReceiver \
 *     --es source org.mozilla.firefox --es target org.cromite.cromite \
 *     --es items HISTORY,BOOKMARKS,COOKIES
 *
 * Leave "items" out to move everything that the pair supports. Other calls:
 *   --es restore /data/local/tmp/geckorium/backup_...    puts a backup back
 *   --ez stop true                                       presses Stop
 *
 * Read the answer with "logcat -s GeckoriumLab". It holds counts, states and
 * note ids, and never a page, a name or a password.
 */
class LabReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        val transfers = graph.transfers
        if (intent.getBooleanExtra("stop", false)) return transfers.cancel()
        val restore = intent.getStringExtra("restore")
        val started = when {
            restore != null -> transfers.restore(restore, "")
            else -> transfers.start(request(context, intent) ?: return say("Pair not found"))
        }
        if (!started) return say("Busy")
        say("STARTED")
        graph.scope.launch {
            when (val end = transfers.state.first { it !is WorkState.Active }) {
                is WorkState.Transferred -> report(end)
                is WorkState.Restored -> say("RESTORED ok=${end.ok}")
                else -> say("ENDED without a result")
            }
        }
    }

    private fun request(context: Context, intent: Intent): TransferRequest? {
        fun find(key: String, webView: Boolean) =
            BrowserCatalog.findByPackage(context, intent.getStringExtra(key).orEmpty(), webView)?.toRef()
        val source = find("source", true) ?: return null
        val target = find("target", false) ?: return null
        val names = intent.getStringExtra("items")?.split(',')
        val chosen = TransferCategory.entries.filter { names == null || it.name in names }
        return TransferRequest(
            source, target,
            MigrationOptions(
                copyFirefoxAccount = TransferCategory.FIREFOX_ACCOUNT in chosen,
                includeHistory = TransferCategory.HISTORY in chosen,
                includeBookmarks = TransferCategory.BOOKMARKS in chosen,
                includeCookies = TransferCategory.COOKIES in chosen,
                includePasswords = TransferCategory.PASSWORDS in chosen,
                includeExtensions = TransferCategory.EXTENSIONS in chosen,
                includeOpenTabs = TransferCategory.OPEN_TABS in chosen
            ),
            TransferPlan.sort(chosen, source.engine, target.engine)
        )
    }

    private fun report(end: WorkState.Transferred) {
        say("RESULT ${end.outcome} in ${end.duration / 1000.0} s")
        for (row in end.tallies) say("  ${row.category} ${row.state} moved=${row.moved} skipped=${row.skipped} ${row.note}")
        for (note in HistoryRecorder.warnings(end.result)) say("  note ${CoreMessages.idsIn(note).ifEmpty { "UNKNOWN" }}")
        (end.result as? MigrationResult.Failure)?.let { say("  error ${CoreMessages.idsIn(it.error)} ${it.aftermath}") }
        say("DONE")
    }

    private fun say(text: String) {
        Log.i("GeckoriumLab", text)
    }
}
