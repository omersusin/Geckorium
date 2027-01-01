package com.omersusin.geckorium.pc.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.link.Discovery
import com.omersusin.geckorium.pc.NoticeId
import com.omersusin.geckorium.pc.PcProfile
import java.text.NumberFormat
import java.util.Locale

fun iconOf(category: TransferCategory): String = when (category) {
    TransferCategory.HISTORY -> "history"
    TransferCategory.BOOKMARKS -> "bookmark"
    TransferCategory.OPEN_TABS -> "tab_group"
    TransferCategory.COOKIES -> "cookie"
    TransferCategory.PASSWORDS -> "key"
    TransferCategory.ADDRESSES -> "contact_page"
    TransferCategory.EXTENSIONS -> "extension"
    TransferCategory.SETTINGS -> "tune"
    TransferCategory.FIREFOX_ACCOUNT -> "account"
}

fun Desk.number(value: Int): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag(texts.language)).format(value)

/** The one screen of a transfer: choose, check the numbers, move, see the result. */
@Composable
fun MoveScreen(desk: Desk) {
    val t = desk.texts
    Page(t["ui.move"], footer = { MoveFooter(desk) }, trailing = {
        IconAction("refresh", t["ui.look_again"], { desk.refresh() }, enabled = !desk.busy)
    }) {
        if (!desk.looking && desk.browsers.isEmpty() && desk.from == null) NoBrowsers(desk)
        else {
            RouteCard(desk)
            desk.problem?.let { Remark(it, danger = desk.stage != Stage.REVIEW || desk.from !is Spot.Box) }
            if (desk.lockedFile != null) FilePassword(desk)
            if (desk.askPrimary != null) PrimaryPassword(desk)
            when (val done = desk.outcome) {
                is Outcome.Saved -> SavedCard(desk, done)
                is Outcome.Sent -> Remark(t["ui.sent", done.device])
                else -> if (desk.to is Spot.Device && desk.stage != Stage.CHOOSE && desk.stage != Stage.READING) SendCard(desk)
            }
            Ledger(desk)
        }
    }
}

@Composable
private fun NoBrowsers(desk: Desk) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(32.dp), Arrangement.spacedBy(12.dp)) {
        Words(desk.texts["cli.no_browsers"], Type.name)
        Words(desk.texts["ui.no_browsers_help"], color = LocalLook.current.ink2)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            Action(desk.texts["ui.receive"], { desk.go(Tab.RECEIVE) }, weight = Weight.FILLED)
            Action(desk.texts["ui.open_file"], { chooseToOpen(desk) })
        }
    }
}

// ---- From and to -------------------------------------------------------------------------

@Composable
private fun RouteCard(desk: Desk) = Card(Modifier.fillMaxWidth()) {
    val t = desk.texts
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        End(desk, desk.from, t["ui.from"], Modifier.weight(1.5f)) { close -> FromMenu(desk, close) }
        RouteLine(desk.progress, Modifier.weight(1f).padding(horizontal = 8.dp))
        if (desk.stage != Stage.DONE && !desk.busy) IconAction("swap_horiz", t["ui.swap"], { desk.swap() }, enabled = desk.canSwap)
        End(desk, desk.to, t["ui.to"], Modifier.weight(1.5f), alignEnd = true) { close -> ToMenu(desk, close) }
    }
}

/** One of the two ends: icon, name, what is known about it. Opens the list of choices. */
@Composable
private fun End(desk: Desk, spot: Spot?, label: String, modifier: Modifier, alignEnd: Boolean = false, menu: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val look = LocalLook.current
    val t = desk.texts
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().pressable(RoundedCornerShape(look.radiusControl), !desk.busy, Role.DropdownList) { open = true }.padding(12.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically
        ) {
            SpotIcon(desk, spot)
            Column(Modifier.weight(1f)) {
                Words(label, Type.small, look.ink3, lines = 1)
                Words(title(desk, spot), Type.name, lines = 2)
                val running = desk.isRunning(spot)
                Words(
                    if (running) t["ui.is_open"] else detail(desk, spot), Type.small,
                    if (running) look.warn else look.ink2, lines = 1
                )
            }
            if (!desk.busy) Symbol("expand_more", look.ink3)
        }
        Menu(open, { open = false }, alignEnd = alignEnd, top = 84.dp) { menu { open = false } }
    }
}

@Composable
private fun SpotIcon(desk: Desk, spot: Spot?) = when (spot) {
    is Spot.Browser -> Logo(desk.logos, spot.profile.browser, 48.dp)
    is Spot.Box -> sameBrowser(spot.title, desk.browsers)?.let { Logo(desk.logos, it, 48.dp) } ?: Letter(spot.title, 48.dp)
    Spot.NewFile -> Letter("", 48.dp, "encrypted")
    Spot.Device -> Letter("", 48.dp, "devices")
    null -> Letter("", 48.dp, "public")
}

private fun title(desk: Desk, spot: Spot?): String = when (spot) {
    is Spot.Browser -> spot.profile.browser.label
    is Spot.Box -> spot.title
    Spot.NewFile -> desk.texts["ui.file"]
    Spot.Device -> desk.texts["ui.device"]
    null -> desk.texts["ui.choose"]
}

private fun detail(desk: Desk, spot: Spot?): String = when (spot) {
    is Spot.Browser -> listOfNotNull(spot.profile.name.takeIf { spot.profile.browser.profiles.size > 1 }, spot.profile.browser.version.substringBefore('.').takeIf { it.isNotEmpty() }?.let { desk.texts["ui.version", it] }).joinToString(", ")
    is Spot.Box -> desk.texts["ui.from_device", spot.parcel.source.system]
    Spot.NewFile -> desk.texts["ui.file_detail"]
    Spot.Device -> desk.texts["ui.device_detail"]
    null -> ""
}

@Composable
private fun MenuRow(title: String, detail: String, selected: Boolean, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val look = LocalLook.current
    Row(
        Modifier.fillMaxWidth().pressable(RoundedCornerShape(look.radiusControl), role = Role.DropdownList, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Words(title, Type.row, lines = 1)
            if (detail.isNotEmpty()) Words(detail, Type.small, look.ink2, lines = 1)
        }
        if (selected) Symbol("check", look.accent)
    }
}

@Composable
private fun ProfileRows(desk: Desk, chosen: Spot?, onChoose: (PcProfile) -> Unit) {
    for (profile in desk.profiles) {
        val spot = Spot.Browser(profile)
        MenuRow(
            profile.browser.label, if (desk.isRunning(spot)) desk.texts["ui.is_open"] else detail(desk, spot),
            (chosen as? Spot.Browser)?.profile?.folder == profile.folder, { Logo(desk.logos, profile.browser, 32.dp) }
        ) { onChoose(profile) }
    }
}

@Composable
private fun FromMenu(desk: Desk, close: () -> Unit) {
    val t = desk.texts
    ProfileRows(desk, desk.from) { desk.chooseFrom(Spot.Browser(it)); close() }
    if (desk.profiles.isNotEmpty()) Box(Modifier.padding(vertical = 8.dp)) { Line() }
    MenuRow(t["ui.device"], t["ui.receive_detail"], false, { Letter("", 32.dp, "devices") }) { close(); desk.go(Tab.RECEIVE) }
    MenuRow(t["ui.open_file"], t["ui.open_file_detail"], false, { Letter("", 32.dp, "folder") }) { close(); chooseToOpen(desk) }
}

@Composable
private fun ToMenu(desk: Desk, close: () -> Unit) {
    val t = desk.texts
    ProfileRows(desk, desk.to) { desk.chooseTo(Spot.Browser(it)); close() }
    if (desk.profiles.isNotEmpty()) Box(Modifier.padding(vertical = 8.dp)) { Line() }
    MenuRow(t["ui.device"], t["ui.device_detail"], desk.to is Spot.Device, { Letter("", 32.dp, "devices") }) { desk.chooseTo(Spot.Device); close() }
    MenuRow(t["ui.file"], t["ui.file_detail"], desk.to is Spot.NewFile, { Letter("", 32.dp, "encrypted") }) { desk.chooseTo(Spot.NewFile); close() }
}

// ---- The ledger ----------------------------------------------------------------------------

/**
 * The signature of Geckorium. One row per kind of data: on the left what the
 * source has, on the right what has arrived. The same table is the choice,
 * the progress and the proof.
 */
@Composable
private fun Ledger(desk: Desk) = Card(Modifier.fillMaxWidth()) {
    val counts = desk.parcel?.counts
    Spacer(Modifier.height(4.dp))
    desk.categories.forEachIndexed { index, category ->
        if (index > 0) Line(start = 56.dp)
        LedgerRow(desk, category, counts?.get(category))
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun LedgerRow(desk: Desk, category: TransferCategory, count: Int?) {
    val look = LocalLook.current
    val t = desk.texts
    val on = desk.chosen[category] == true
    val editable = !desk.busy && desk.stage != Stage.DONE
    val notices = desk.notices(category)
    val state = desk.state(category)
    Column(
        Modifier.fillMaxWidth()
            .then(if (editable) Modifier.pressable(RoundedCornerShape(0.dp), role = Role.Checkbox) { desk.toggle(category) } else Modifier)
            .animateContentSize(look.move()).padding(horizontal = 24.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(20.dp), Alignment.Center) {
                when {
                    state == StepState.DONE -> Symbol("check", look.accent)
                    state == StepState.PARTIAL -> Symbol("info", look.warn)
                    state == StepState.FAILED -> Symbol("error", look.danger)
                    else -> Check(on, editable)
                }
            }
            Spacer(Modifier.width(12.dp))
            Symbol(iconOf(category), if (on) look.ink2 else look.ink3)
            Spacer(Modifier.width(12.dp))
            Words(t.category(category), Type.row, if (on) look.ink else look.ink2, Modifier.weight(1f), lines = 1)
            Amount(desk, if (on) count else null)
            Track(desk, category, on, count)
            Amount(desk, desk.arrived(category), strong = true)
        }
        if (on || desk.stage == Stage.CHOOSE && category == TransferCategory.PASSWORDS) {
            val known = desk.there(category).takeIf { it > 0 && notices.none { n -> n.id == NoticeId.EXTENSIONS_THERE } }
            val shown = (listOfNotNull(known?.let { t["ui.there", desk.number(it)] }) + notices.map { t.notice(it) }).ifEmpty { if (desk.stage == Stage.CHOOSE) listOf(t["ui.hint.${category.name}"]) else emptyList() }
            for (text in shown) Words(text, Type.small, look.ink2, Modifier.padding(start = 64.dp, end = 24.dp))
            Follow(desk, category)
        }
    }
}

/** A number that counts up to its value. */
@Composable
private fun Amount(desk: Desk, value: Int?, strong: Boolean = false) {
    val look = LocalLook.current
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(value) { target = (value ?: 0).toFloat() }
    val shown by animateFloatAsState(target, look.draw())
    Words(
        if (value == null) "" else desk.number(if (shown == target) value else shown.toInt()), Type.number,
        if (strong) look.ink else look.ink2, Modifier.width(72.dp), TextAlign.End, 1
    )
}

@Composable
private fun Track(desk: Desk, category: TransferCategory, on: Boolean, count: Int?) {
    val look = LocalLook.current
    val active = desk.active == category || category == TransferCategory.BOOKMARKS && desk.active == TransferCategory.HISTORY
    val fill by animateFloatAsState(
        when {
            !on || count == null || count == 0 || desk.stage == Stage.REVIEW -> 0f
            desk.stage == Stage.DONE -> desk.arrived(category)?.let { (it.toFloat() / count).coerceIn(0f, 1f) } ?: 1f
            desk.written[category] == true -> 1f
            active && desk.stage == Stage.WRITING -> 0.6f
            else -> 0f
        }, look.draw()
    )
    Box(Modifier.padding(horizontal = 16.dp).width(112.dp).height(20.dp).drawBehind {
        val y = size.height / 2
        if (on) drawLine(look.hairline, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), StrokeCap.Round)
        if (fill > 0f) drawLine(look.accent, Offset(0f, y), Offset(size.width * fill, y), 2.dp.toPx(), StrokeCap.Round)
        if (active && fill < 1f) drawCircle(look.accent, 4.dp.toPx(), Offset(size.width * fill, y))
    })
}

/** What the user still has to do for one category. */
@Composable
private fun Follow(desk: Desk, category: TransferCategory) {
    val t = desk.texts
    val result = (desk.outcome as? Outcome.Moved)?.result
    Column(Modifier.padding(start = 64.dp), Arrangement.spacedBy(4.dp)) {
        if (category == TransferCategory.OPEN_TABS && result != null && result.tabsToOpen.isNotEmpty()) Box(Modifier.padding(top = 8.dp)) {
            Action(t["ui.open_tabs", result.tabsToOpen.size], { desk.openTabs() })
        }
        if (category == TransferCategory.EXTENSIONS && result != null && result.storeLinks.isNotEmpty()) Column(Modifier.padding(top = 8.dp)) {
            for (link in result.storeLinks) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Words(link.name, modifier = Modifier.weight(1f), lines = 1)
                Action(t["ui.open_store"], { desk.openStore(link.url) }, weight = Weight.PLAIN)
            }
        }
        if (desk.notices(category).any { it.id == NoticeId.PASSWORDS_APP_BOUND }) Box(Modifier.padding(top = 8.dp)) {
            Action(t["ui.open_csv"], { chooseToOpen(desk) }, enabled = !desk.busy)
        }
    }
}

// ---- Panels between the route and the ledger --------------------------------------------------

@Composable
private fun FilePassword(desk: Desk) {
    val t = desk.texts
    var password by remember { mutableStateOf("") }
    Ask(t["ui.file_password", desk.lockedFile?.name.orEmpty()], password, { password = it }, t["cli.ask_file_password"].removeSuffix(":"), secret = false, t["ui.open"], { desk.unlockFile(password) }) { desk.lockedFile = null }
}

@Composable
private fun PrimaryPassword(desk: Desk) {
    val t = desk.texts
    var password by remember { mutableStateOf("") }
    Ask(t["ui.primary_password"], password, { password = it }, t["ui.primary_password_hint"], secret = true, t["ui.continue"], { desk.givePrimary(password) }) { desk.askPrimary = null }
}

@Composable
private fun Ask(question: String, value: String, onChange: (String) -> Unit, hint: String, secret: Boolean, done: String, onDone: () -> Unit, onCancel: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Words(question)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(value, onChange, hint, Modifier.weight(1f), secret, onDone)
            Action(done, onDone, enabled = value.isNotEmpty())
            IconAction("close", "", onCancel)
        }
    }
}

@Composable
private fun SavedCard(desk: Desk, done: Outcome.Saved) = Card(Modifier.fillMaxWidth()) {
    val t = desk.texts
    val look = LocalLook.current
    Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Words(t["ui.saved", done.file.name], Type.name)
        Words(t["ui.saved_password"], color = look.ink2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f).background(look.sunken, RoundedCornerShape(look.radiusControl)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Words(done.password, Type.name)
            }
            Action(t["ui.copy"], { copy(done.password) }, icon = "content_copy")
        }
    }
}

/** Devices in this network, then the code that both sides compare. */
@Composable
private fun SendCard(desk: Desk) {
    val t = desk.texts
    val look = LocalLook.current
    val talk = desk.sending
    var address by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        desk.startSearch()
        onDispose { }
    }
    Card(Modifier.fillMaxWidth()) {
        AnimatedContent(talk.code.isNotEmpty(), transitionSpec = { fadeIn(look.move()) togetherWith fadeOut(look.press()) }) { talking ->
            Column(Modifier.padding(24.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                if (talking) {
                    CodeView(desk, talk, t["ui.code_send", talk.peer])
                    if (!talk.agreed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action(t["ui.code_same"], { talk.say(true) }, weight = Weight.FILLED)
                        Action(t["ui.code_different"], { desk.stopSending() })
                    } else Words(if (talk.bytes == 0L) t["ui.wait_for", talk.peer] else t["ui.bytes_sent", megabytes(talk.bytes)], color = look.ink2)
                } else {
                    Words(t["ui.choose_device"], Type.row)
                    Words(t["ui.choose_device_help"], color = look.ink2)
                    for (peer in talk.peers) MenuRow(peer.name, peer.system, false, { Letter("", 32.dp, if (peer.system == "Android") "smartphone" else "devices") }) {
                        desk.send(peer.address.hostAddress, peer.port)
                    }
                    if (talk.peers.isEmpty()) Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Symbol("travel_explore", look.ink3)
                        Words(t["ui.searching"], color = look.ink3)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val go = { desk.send(address.substringBefore(':').trim(), address.substringAfter(':', "").trim().toIntOrNull() ?: (Discovery.PORT + 1)) }
                        Field(address, { address = it }, t["ui.address_hint"], Modifier.weight(1f), onDone = go)
                        Action(t["ui.connect"], go, enabled = address.isNotBlank())
                    }
                }
            }
        }
    }
}

fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

/** Six digits, large enough to compare across a table. */
@Composable
fun CodeView(desk: Desk, talk: Talk, text: String) {
    Words(text, Type.row)
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { talk.code.chunked(3).forEach { Words(it, Type.code) } }
    Words(desk.texts["ui.code_why"], Type.small, LocalLook.current.ink2)
}

// ---- The bar at the bottom ----------------------------------------------------------------------

@Composable
private fun MoveFooter(desk: Desk) {
    val t = desk.texts
    val look = LocalLook.current
    val blocked = when (desk.stage) {
        Stage.CHOOSE -> desk.from.takeIf(desk::isRunning)
        Stage.REVIEW -> desk.to.takeIf(desk::isRunning)
        else -> null
    }
    val from = title(desk, desk.from)
    val to = title(desk, desk.to)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val text = when {
            blocked != null -> t["ui.close_first", title(desk, blocked)]
            desk.stopping -> t["ui.stopping"]
            desk.stage == Stage.CHOOSE -> t["ui.foot_choose"]
            desk.stage == Stage.READING -> t["ui.foot_reading", from]
            desk.stage == Stage.REVIEW && desk.to is Spot.Browser -> t["ui.foot_review", to]
            desk.stage == Stage.WRITING && desk.to is Spot.Browser -> t["ui.foot_writing", to]
            desk.stage == Stage.DONE -> (desk.outcome as? Outcome.Moved)?.let { if (desk.isUndone(it.run)) t["ui.foot_undone", to] else if (it.result.complete) t["ui.foot_done", to] else t["ui.foot_partial"] }.orEmpty()
            else -> ""
        }
        if (blocked != null) Box(Modifier.size(8.dp).background(look.warn, CircleShape))
        Words(text, color = look.ink2, modifier = Modifier.weight(1f))
        when (desk.stage) {
            Stage.CHOOSE -> Action(t["ui.read", from], { desk.startReading() }, weight = Weight.FILLED, enabled = desk.from is Spot.Browser && blocked == null && !desk.nothingChosen)
            Stage.READING -> Action(t["ui.stop"], { desk.stop() }, enabled = !desk.stopping)
            Stage.WRITING -> Action(t["ui.stop"], { if (desk.to is Spot.Device) desk.stopSending() else desk.stop() }, enabled = !desk.stopping && desk.to !is Spot.NewFile)
            Stage.REVIEW -> when (desk.to) {
                is Spot.Browser -> Action(t["ui.move_to", to], { desk.startWriting { null } }, weight = Weight.FILLED, enabled = blocked == null && !desk.nothingChosen)
                Spot.NewFile -> Action(t["ui.save_file"], { desk.startWriting { chooseToSave(t["ui.save_file"], "browser.geckorium") } }, weight = Weight.FILLED, enabled = !desk.nothingChosen)
                else -> Unit
            }
            Stage.DONE -> {
                (desk.outcome as? Outcome.Moved)?.run?.let { run ->
                    Action(t["ui.save_log"], { chooseToSave(t["ui.save_log"], "geckorium-log.txt")?.let { desk.saveLog(run, it) } })
                    if (desk.canUndo(run)) Action(t["ui.undo"], { desk.undo(run) })
                }
                Action(t["ui.done"], { desk.reset() }, weight = Weight.FILLED)
            }
        }
    }
}
