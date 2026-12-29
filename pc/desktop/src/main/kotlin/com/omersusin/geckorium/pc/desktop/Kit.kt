package com.omersusin.geckorium.pc.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/*
 * The parts that every screen is made of. Rules:
 * - all distances are multiples of 4 dp
 * - one filled button per screen, the others are quiet
 * - no text style, colour or duration outside of Look.kt
 */

@Composable
fun Words(
    text: String, style: TextStyle = Type.body, color: Color = LocalLook.current.ink, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE
) = BasicText(text, modifier, style.copy(color = color, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Symbol(name: String, color: Color = LocalLook.current.ink2, size: Dp = 20.dp, modifier: Modifier = Modifier) =
    Image(Icons[name], null, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Hover, press and keyboard focus for everything that can be clicked. */
fun Modifier.pressable(shape: Shape, enabled: Boolean = true, role: Role = Role.Button, rest: Color = Color.Transparent, onClick: () -> Unit): Modifier = composed {
    val look = LocalLook.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill by animateColorAsState(
        when {
            pressed && enabled -> look.ink.copy(alpha = 0.10f)
            hovered && enabled -> look.ink.copy(alpha = 0.05f)
            else -> rest
        }, look.press()
    )
    this.clip(shape).background(fill, shape)
        .then(if (focused) Modifier.border(2.dp, look.accent, shape) else Modifier)
        .hoverable(source).clickable(source, null, enabled, role = role, onClick = onClick)
}

enum class Weight { FILLED, QUIET, PLAIN, DANGER }

@Composable
fun Action(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, weight: Weight = Weight.QUIET, icon: String? = null, enabled: Boolean = true) {
    val look = LocalLook.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.98f else 1f, look.press())
    val base = when (weight) {
        Weight.FILLED -> if (enabled) look.ink else look.sunken
        Weight.QUIET -> look.sunken
        Weight.DANGER -> look.dangerSoft
        Weight.PLAIN -> Color.Transparent
    }
    val fill by animateColorAsState(
        when {
            !enabled -> base
            weight == Weight.FILLED -> base.copy(alpha = if (pressed) 0.80f else if (hovered) 0.88f else 1f)
            hovered -> look.ink.copy(alpha = if (pressed) 0.16f else 0.11f)
            else -> base
        }, look.press()
    )
    val ink = when {
        !enabled -> look.ink3
        weight == Weight.FILLED -> look.canvas
        weight == Weight.DANGER -> look.danger
        else -> look.ink
    }
    val shape = RoundedCornerShape(look.radiusControl)
    Row(
        modifier.scale(scale).heightIn(min = 36.dp).clip(shape).background(fill, shape)
            .then(if (focused) Modifier.border(2.dp, look.accent, shape) else Modifier)
            .hoverable(source).clickable(source, null, enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically
    ) {
        if (icon != null) Symbol(icon, ink, 18.dp)
        Words(text, Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), ink, lines = 1)
    }
}

@Composable
fun IconAction(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, rest: Color = Color.Transparent) = Box(
    modifier.size(36.dp).pressable(RoundedCornerShape(LocalLook.current.radiusControl), enabled, rest = rest, onClick = onClick)
        .semantics { contentDescription = label },
    Alignment.Center
) { Symbol(icon, if (enabled) LocalLook.current.ink2 else LocalLook.current.hairline) }

@Composable
fun Check(on: Boolean, enabled: Boolean = true) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(6.dp)
    val fill by animateColorAsState(if (on) look.accent else Color.Transparent, look.press())
    val mark by animateFloatAsState(if (on) 1f else 0f, look.press())
    Box(
        Modifier.size(20.dp).background(if (enabled) fill else fill.copy(alpha = fill.alpha * 0.4f), shape)
            .then(if (on) Modifier else Modifier.border(1.5.dp, if (enabled) look.ink3 else look.hairline, shape)),
        Alignment.Center
    ) { if (mark > 0f) Symbol("check", look.onAccent, 16.dp, Modifier.scale(0.6f + 0.4f * mark)) }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radiusCard)
    Column(modifier.clip(shape).background(look.surface, shape).border(1.dp, look.hairline, shape), content = content)
}

@Composable
fun Line(start: Dp = 0.dp) = Box(Modifier.padding(start = start).fillMaxWidth().height(1.dp).background(LocalLook.current.hairline))

/** A sentence with an icon. For problems and for things that the user has to do. */
@Composable
fun Remark(text: String, danger: Boolean = false, modifier: Modifier = Modifier, action: (@Composable RowScope.() -> Unit)? = null) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radiusControl)
    Row(
        modifier.fillMaxWidth().background(if (danger) look.dangerSoft else look.warnSoft, shape).padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically
    ) {
        Symbol(if (danger) "error" else "info", if (danger) look.danger else look.warn)
        Words(text, Type.body, look.ink, Modifier.weight(1f))
        action?.invoke(this)
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, secret: Boolean = false, onDone: () -> Unit = {}
) {
    val look = LocalLook.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(look.radiusControl)
    BasicTextField(
        value, onChange,
        modifier.heightIn(min = 40.dp).background(look.surface, shape).border(if (focused) 2.dp else 1.dp, if (focused) look.accent else look.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp).semantics { contentDescription = hint },
        textStyle = Type.body.copy(color = look.ink), singleLine = true, interactionSource = source, cursorBrush = SolidColor(look.accent),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardActions = KeyboardActions(onAny = { onDone() }),
        decorationBox = { inner ->
            Box { if (value.isEmpty()) Words(hint, color = look.ink3, lines = 1); inner() }
        }
    )
}

/** Two or three choices next to each other. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    val look = LocalLook.current
    Row(Modifier.background(look.sunken, RoundedCornerShape(look.radiusControl)).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        for ((value, text) in options) {
            val on = value == chosen
            val shape = RoundedCornerShape(look.radiusControl - 4.dp)
            Box(
                Modifier.then(if (on && !look.dark) Modifier.shadow(1.dp, shape) else Modifier)
                    .pressable(shape, role = Role.RadioButton, rest = if (!on) Color.Transparent else if (look.dark) look.ink.copy(alpha = 0.14f) else look.surface) { onChoose(value) }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) { Words(text, Type.body, if (on) look.ink else look.ink2, lines = 1) }
        }
    }
}

/** A menu that opens below its parent. It fades and moves down a little. */
@Composable
fun Menu(open: Boolean, onClose: () -> Unit, width: Dp = 320.dp, alignEnd: Boolean = false, top: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (!state.currentState && !state.targetState) return
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radiusCard)
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { top.roundToPx() }
    Popup(
        if (alignEnd) Alignment.TopEnd else Alignment.TopStart, androidx.compose.ui.unit.IntOffset(0, offset), onClose,
        PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(state, enter = fadeIn(look.press()) + slideInVertically(look.move()) { -it / 24 }, exit = fadeOut(look.press())) {
            Box(Modifier.padding(12.dp)) {
                Scroll(
                    Modifier.shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.4f))
                        .background(look.surface, shape).border(1.dp, look.hairline, shape).width(width).heightIn(max = 420.dp),
                    PaddingValues(8.dp), content = content
                )
            }
        }
    }
}

@Composable
fun Scroll(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(0.dp), gap: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) = Box(modifier) {
    val look = LocalLook.current
    val state = rememberScrollState()
    Column(Modifier.fillMaxWidth().verticalScroll(state).padding(padding), Arrangement.spacedBy(gap), content = content)
    if (state.canScrollBackward || state.canScrollForward) VerticalScrollbar(
        rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(2.dp),
        style = defaultScrollbarStyle().copy(unhoverColor = look.ink.copy(alpha = 0.12f), hoverColor = look.ink.copy(alpha = 0.3f), thickness = 6.dp)
    )
}

/** Page with a title and a column of readable width. */
@Composable
fun Page(title: String, trailing: @Composable RowScope.() -> Unit = {}, footer: (@Composable BoxScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize()) {
    Scroll(Modifier.weight(1f).fillMaxWidth(), PaddingValues(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 32.dp)) {
        Column(Modifier.widthIn(max = 860.dp).fillMaxWidth().align(Alignment.CenterHorizontally), Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Words(title, Type.screen)
                Spacer(Modifier.weight(1f))
                trailing()
            }
            content()
        }
    }
    if (footer != null) {
        Line()
        Box(Modifier.fillMaxWidth().background(LocalLook.current.canvas).padding(horizontal = 32.dp, vertical = 16.dp), Alignment.Center) {
            Box(Modifier.widthIn(max = 860.dp).fillMaxWidth(), content = footer)
        }
    }
}
