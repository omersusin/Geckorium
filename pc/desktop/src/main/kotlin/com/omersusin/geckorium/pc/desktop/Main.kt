package com.omersusin.geckorium.pc.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.omersusin.geckorium.pc.Machine
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.awt.Dimension
import java.io.File
import javax.imageio.ImageIO

/**
 * Geckorium for Windows, macOS and Linux.
 * --home <folder>: look at the browsers in another home folder, for tests.
 * --lang en|tr
 */
fun main(args: Array<String>) {
    fun option(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    val machine = Machine.current(option("--home")?.let(::File))
    application {
        val icon = remember { BitmapPainter(ImageIO.read(Desk::class.java.getResourceAsStream("/geckorium.png")).toComposeImageBitmap()) }
        Window(::exitApplication, rememberWindowState(size = DpSize(1080.dp, 780.dp)), title = "Geckorium", icon = icon) {
            window.minimumSize = Dimension(860, 600)
            val scope = rememberCoroutineScope()
            val desk = remember { Desk(machine, scope, option("--lang")) }
            LaunchedEffect(Unit) {
                desk.look()
                desk.watch()
            }
            val dark = isDark(desk, isSystemInDarkTheme())
            LaunchedEffect(dark) { darkTitleBar(window.windowHandle, dark) }
            App(desk)
        }
    }
}

private fun isDark(desk: Desk, systemDark: Boolean) = desk.theme == "dark" || desk.theme == "system" && systemDark

/** Windows draws the title bar and keeps it white unless it is asked. macOS and Linux follow the system. */
private fun darkTitleBar(window: Long, dark: Boolean) {
    if (!Platform.isWindows()) return
    val useImmersiveDarkMode = 20
    runCatching {
        NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute")
            .invokeInt(arrayOf(Pointer(window), useImmersiveDarkMode, IntByReference(if (dark) 1 else 0), 4))
    }
}

@Composable
fun App(desk: Desk, systemDark: Boolean = isSystemInDarkTheme()) {
    val look = if (isDark(desk, systemDark)) Look.DARK else Look.LIGHT
    CompositionLocalProvider(LocalLook provides look, LocalTextSelectionColors provides TextSelectionColors(look.accent, look.accent.copy(alpha = 0.25f))) {
        Row(Modifier.fillMaxSize().background(look.canvas)) {
            Sidebar(desk)
            Box(Modifier.width(1.dp).fillMaxHeight().background(look.hairline))
            AnimatedContent(desk.tab, Modifier.weight(1f), transitionSpec = { fadeIn(look.move()) togetherWith fadeOut(look.press()) }) { tab ->
                when (tab) {
                    Tab.MOVE -> MoveScreen(desk)
                    Tab.RECEIVE -> ReceiveScreen(desk)
                    Tab.HISTORY -> HistoryScreen(desk)
                    Tab.SETTINGS -> SettingsScreen(desk)
                }
            }
        }
    }
}

@Composable
private fun Sidebar(desk: Desk) {
    val t = desk.texts
    val look = LocalLook.current
    Column(Modifier.width(216.dp).fillMaxHeight().padding(horizontal = 12.dp, vertical = 28.dp), Arrangement.spacedBy(4.dp)) {
        Words("Geckorium", Type.name, modifier = Modifier.padding(start = 12.dp, bottom = 20.dp))
        for ((tab, icon) in listOf(Tab.MOVE to "swap_horiz", Tab.RECEIVE to "devices", Tab.HISTORY to "schedule", Tab.SETTINGS to "settings")) {
            val on = desk.tab == tab
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp)
                    .pressable(RoundedCornerShape(look.radiusControl), role = Role.Tab, rest = if (on) look.sunken else Color.Transparent) { desk.go(tab) }
                    .semantics { selected = on }.padding(horizontal = 12.dp, vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically
            ) {
                Symbol(icon, if (on) look.ink else look.ink2)
                Words(t["ui.${tab.name.lowercase()}"], Type.body, if (on) look.ink else look.ink2, lines = 1)
            }
        }
    }
}
