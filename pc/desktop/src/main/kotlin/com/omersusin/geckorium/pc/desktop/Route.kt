package com.omersusin.geckorium.pc.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.omersusin.geckorium.core.art.GeckoRig
import com.omersusin.geckorium.core.art.Sketch
import com.omersusin.geckorium.core.art.Track
import kotlinx.coroutines.delay

/**
 * The line between the two browsers. The gecko walks along it, and its place
 * is the real progress: [progress] 0 is the source, 1 is the target.
 */
@Composable
fun RouteLine(progress: Float, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val density = LocalDensity.current.density
    val length = 84 * density
    val rig = remember(density) { GeckoRig(length) }
    var width by remember { mutableStateOf(0f) }
    var frame by remember { mutableLongStateOf(0L) }
    val height = 56.dp

    fun target() = length + (width - length) * progress.coerceIn(0f, 1f)

    LaunchedEffect(width, rig) {
        if (width <= length) return@LaunchedEffect
        val middle = height.value * density / 2
        rig.setTrack(Track(floatArrayOf(0f, middle, width, middle)))
        rig.place(target())
        frame++
    }
    LaunchedEffect(width, progress, rig) {
        if (width <= length) return@LaunchedEffect
        while (true) {
            var last = withFrameNanos { it }
            var busy = true
            while (busy) withFrameNanos { now ->
                busy = rig.advance(target(), ((now - last) / 1e9f).coerceIn(0.001f, 0.05f))
                last = now
                frame = now
            }
            // It rests without costing anything, and blinks from time to time.
            delay(3_200)
            rig.advance(target(), 3f)
        }
    }
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (width != size.width) width = size.width
        frame
        val middle = size.height / 2
        drawLine(look.hairline, Offset(0f, middle), Offset(size.width, middle), 2.dp.toPx(), StrokeCap.Round)
        if (width <= length) return@Canvas
        val tail = rig.head - length * 0.9f
        if (tail > 0f) drawLine(look.accent, Offset(0f, middle), Offset(tail, middle), 2.dp.toPx(), StrokeCap.Round)
        rig.draw(ComposeSketch(this), look.accent.toArgb(), look.accentSoft.toArgb(), look.surface.toArgb(), look.ink.toArgb(), look.danger.toArgb())
    }
}

private class ComposeSketch(private val on: DrawScope) : Sketch {
    override fun circle(x: Float, y: Float, radius: Float, color: Int) = on.drawCircle(Color(color), radius, Offset(x, y))

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) =
        on.drawLine(Color(color), Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)

    override fun curve(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float, width: Float, color: Int) {
        val path = Path().apply { moveTo(x1, y1); quadraticTo(cx, cy, x2, y2) }
        on.drawPath(path, Color(color), style = Stroke(width, cap = StrokeCap.Round))
    }

    override fun shape(corners: FloatArray, color: Int) {
        val path = Path().apply { moveTo(corners[0], corners[1]) }
        for (i in 2 until corners.size step 2) {
            val x = corners[i - 2]
            val y = corners[i - 1]
            path.quadraticTo(x, y, (x + corners[i]) / 2, (y + corners[i + 1]) / 2)
        }
        path.close()
        on.drawPath(path, Color(color))
    }
}
