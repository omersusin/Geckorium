package com.omersusin.geckorium.pc.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.pc.Run
import com.omersusin.geckorium.pc.Version
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// ---- Small helpers of the system ------------------------------------------------------------

fun copy(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

/** The file window of the system. Null when the user closed it. */
private fun fileDialog(title: String, mode: Int, name: String): File? {
    val dialog = FileDialog(null as Frame?, title, mode)
    dialog.file = name
    dialog.isVisible = true
    return dialog.files.firstOrNull()
}

fun chooseToSave(title: String, name: String): File? = fileDialog(title, FileDialog.SAVE, name)
    ?.let { if (it.extension.isEmpty()) File(it.path + "." + name.substringAfterLast('.')) else it }

fun chooseToOpen(desk: Desk) {
    fileDialog(desk.texts["ui.open_file"], FileDialog.LOAD, if (System.getProperty("os.name").startsWith("Windows")) "*.geckorium;*.csv" else "")
        ?.let(desk::openFile)
}

private fun browse(url: String) {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(url))
    else ProcessBuilder("xdg-open", url).start()
}

private fun Desk.time(millis: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withLocale(Locale.forLanguageTag(texts.language)).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

// ---- Receive ----------------------------------------------------------------------------------

@Composable
fun ReceiveScreen(desk: Desk) {
    val t = desk.texts
    val look = LocalLook.current
    val talk = desk.receiving
    var name by remember { mutableStateOf(desk.deviceName) }
    Page(t["ui.receive"]) {
        desk.problem?.let { Remark(it, danger = true) }
        Card(Modifier.fillMaxWidth()) {
            // The code has to be here before the phone sends its offer: both persons compare it now.
            AnimatedContent(talk.code.isNotEmpty() to talk.offer, transitionSpec = { fadeIn(look.move()) togetherWith fadeOut(look.press()) }) { (code, offer) ->
                if (!code) Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(20.dp)) {
                    Words(t["ui.receive_title"], Type.name)
                    for (step in 1..3) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Words("$step", Type.number, look.ink3, Modifier.width(16.dp))
                        Words(if (step == 2) t["ui.receive_step2", desk.deviceName] else t["ui.receive_step$step"], Type.body)
                    }
                } else Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(16.dp)) {
                    CodeView(desk, talk, t["ui.code_receive", talk.peer])
                    if (offer == null) {
                        Words(t["ui.confirm_there", talk.peer], Type.row, modifier = Modifier.padding(top = 8.dp))
                        Row { Action(t["ui.code_different"], { desk.restartReceiving() }) }
                        return@Column
                    }
                    Words(t["ui.offer", talk.peer, offer.browser], Type.row, modifier = Modifier.padding(top = 8.dp))
                    Column(Modifier.background(look.canvas, RoundedCornerShape(look.radiusControl)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                        offer.counts.forEach { (category, count) ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                Symbol(iconOf(category))
                                Words(t.category(category), modifier = Modifier.weight(1f))
                                Words(desk.number(count), Type.number)
                            }
                        }
                    }
                    if (talk.agreed) Words(t["ui.bytes_received", megabytes(talk.bytes)], color = look.ink2)
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action(t["ui.accept"], { talk.say(true) }, weight = Weight.FILLED)
                        Action(t["ui.refuse"], { talk.say(false) })
                    }
                }
            }
        }
        if (talk.code.isEmpty()) Card(Modifier.fillMaxWidth()) {
            Setting(t["ui.device_name"], t["ui.device_name_help"]) {
                Field(name, { name = it }, t["ui.device_name"], Modifier.width(220.dp), onDone = { desk.nameDevice(name); desk.restartReceiving() })
                if (name != desk.deviceName) Action(t["ui.apply"], { desk.nameDevice(name); desk.restartReceiving() }, enabled = name.isNotBlank())
            }
            Line(24.dp)
            Setting(t["ui.address"], if (desk.canBeFound) t["ui.address_help"] else t["ui.address_needed"]) {
                SelectionContainer { Column(horizontalAlignment = Alignment.End) { desk.ownAddresses.forEach { Words(it, Type.number, look.ink2) } } }
            }
        }
    }
}

// ---- History -------------------------------------------------------------------------------------

@Composable
fun HistoryScreen(desk: Desk) {
    val run = desk.opened
    if (run != null) return RunScreen(desk, run)
    val t = desk.texts
    val look = LocalLook.current
    Page(t["ui.history"]) {
        desk.problem?.let { Remark(it, danger = true) }
        if (desk.runs.isEmpty()) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(32.dp), Arrangement.spacedBy(12.dp)) {
                Words(t["ui.history_empty"], Type.name)
                Words(t["ui.history_empty_help"], color = look.ink2)
            }
        } else Card(Modifier.fillMaxWidth()) {
            desk.runs.forEachIndexed { index, item ->
                if (index > 0) Line(24.dp)
                Row(
                    Modifier.fillMaxWidth().pressable(RoundedCornerShape(0.dp)) { desk.opened = item }.padding(horizontal = 24.dp, vertical = 14.dp),
                    Arrangement.spacedBy(16.dp), Alignment.CenterVertically
                ) {
                    Pair(desk, item)
                    Column(Modifier.weight(1f)) {
                        Words(t["ui.route", item.source, item.target], Type.row, lines = 1)
                        Words(desk.time(item.createdMillis), Type.small, look.ink2, lines = 1)
                    }
                    Status(desk, item)
                    Symbol("chevron_right", look.ink3)
                }
            }
        }
    }
}

@Composable
private fun Pair(desk: Desk, run: Run) = Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    for (name in listOf(run.source, run.target)) sameBrowser(name, desk.browsers)?.let { Logo(desk.logos, it, 28.dp) } ?: Letter(name, 28.dp)
}

@Composable
private fun Status(desk: Desk, run: Run) {
    val look = LocalLook.current
    val status = if (desk.isUndone(run)) "UNDONE" else run.status
    val color = when (status) {
        "COMPLETE" -> look.accent
        "PARTIAL" -> look.warn
        "UNDONE", "CANCELLED" -> look.ink2
        else -> look.danger
    }
    Words(desk.texts["run.$status"].takeUnless { it.startsWith("run.") } ?: desk.texts["run.FAILED"], Type.small, color, lines = 1)
}

/** One old transfer with its numbers and the whole log. */
@Composable
private fun RunScreen(desk: Desk, run: Run) {
    val t = desk.texts
    val look = LocalLook.current
    var sure by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf(false) }
    Page(t["ui.route", run.source, run.target], trailing = { Action(t["ui.back"], { desk.opened = null }, icon = "arrow_back", weight = Weight.PLAIN) }) {
        desk.problem?.let { Remark(it, danger = true) }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Status(desk, run)
            Words(desk.time(run.createdMillis), Type.small, look.ink2)
        }
        if (run.rows.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
            run.rows.forEachIndexed { index, row ->
                if (index > 0) Line(56.dp)
                val empty = row.offered == 0 && row.state == StepState.DONE
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Symbol(iconOf(row.category))
                    Words(t.category(row.category), Type.row, modifier = Modifier.weight(1f), lines = 1)
                    Words(if (empty) t["ui.none_found"] else t.state(row.state), Type.small, if (row.state == StepState.FAILED) look.danger else look.ink2)
                    Words(if (empty) desk.number(0) else t["ui.of", desk.number(row.moved), desk.number(row.offered)], Type.number, look.ink, Modifier.width(140.dp), TextAlign.End, 1)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (desk.canUndo(run)) Action(
                if (undo) t["ui.undo_sure"] else t["ui.undo"], { if (undo) desk.undo(run) else undo = true },
                icon = "undo", weight = if (undo) Weight.FILLED else Weight.QUIET
            )
            Action(t["ui.save_log"], { chooseToSave(t["ui.save_log"], "geckorium-log.txt")?.let { desk.saveLog(run, it) } }, icon = "file_save")
            Action(t["ui.save_report"], { chooseToSave(t["ui.save_report"], "geckorium-report.json")?.let { desk.saveLog(run, it) } }, icon = "code")
            Action(if (sure) t["ui.delete_sure"] else t["ui.delete"], { if (sure) desk.delete(run) else sure = true }, weight = if (sure) Weight.DANGER else Weight.PLAIN)
        }
        if (undo && desk.canUndo(run)) Words(t["ui.undo_help", run.target], Type.small, look.ink2)
        Words(t["ui.log"], Type.row, modifier = Modifier.padding(top = 8.dp))
        Words(t["ui.log_help"], Type.small, look.ink2)
        Card(Modifier.fillMaxWidth()) {
            SelectionContainer { Column(Modifier.padding(20.dp)) { run.log.forEach { Words(it, Type.log, look.ink2) } } }
        }
    }
}

// ---- Settings ---------------------------------------------------------------------------------------

@Composable
private fun Setting(title: String, detail: String, control: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 24.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Words(title, Type.row)
        if (detail.isNotEmpty()) Words(detail, Type.small, LocalLook.current.ink2)
    }
    control()
}

@Composable
fun SettingsScreen(desk: Desk) {
    val t = desk.texts
    Page(t["ui.settings"]) {
        desk.problem?.let { Remark(it, danger = true) }
        Card(Modifier.fillMaxWidth()) {
            Setting(t["ui.theme"], "") { Choice(listOf("system", "light", "dark").map { it to t["ui.theme_$it"] }, desk.theme, desk::chooseTheme) }
            Line(24.dp)
            Setting(t["ui.language"], "") { Choice(listOf("en" to "English", "tr" to "Türkçe"), t.language, desk::chooseLanguage) }
        }
        Card(Modifier.fillMaxWidth()) {
            Setting(t["ui.folder"], desk.machine.ownFolder.path) { Action(t["ui.open"], { desk.machine.ownFolder.mkdirs(); Desktop.getDesktop().open(desk.machine.ownFolder) }) }
            Line(24.dp)
            Setting(t["ui.source_code"], t["ui.licence"]) { Action(t["ui.open"], { browse("https://github.com/omersusin/Geckorium") }) }
            Line(24.dp)
            Setting("Geckorium ${Version.NAME}", "Ömer Süsin, 2026") { }
        }
    }
}
