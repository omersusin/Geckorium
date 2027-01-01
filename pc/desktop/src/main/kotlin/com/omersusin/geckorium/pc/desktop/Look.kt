package com.omersusin.geckorium.pc.desktop

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Colours, sizes, fonts and icons. Nothing is defined here: it all comes from
 * app/src/main/res of the Android app (see processResources in build.gradle.kts).
 * To change the look, edit tokens.xml there.
 */
class Look private constructor(val dark: Boolean, colors: Map<String, String>, sizes: Map<String, String>) {

    private val palette = colors.mapValues { (_, hex) -> Color(0xFF000000 or hex.removePrefix("#").toLong(16)) }
    private fun color(name: String) = palette.getValue("gk_$name")

    val canvas = color("canvas")
    val surface = color("surface")
    val sunken = color("sunken")
    val hairline = color("hairline")
    val ink = color("ink")
    val ink2 = color("ink_2")
    val ink3 = color("ink_3")
    val accent = color("accent")
    val onAccent = color("on_accent")
    val accentSoft = color("accent_soft")
    val danger = color("danger")
    val dangerSoft = color("danger_soft")
    val warn = color("warn")
    val warnSoft = color("warn_soft")

    val radiusControl: Dp = sizes.getValue("gk_radius_control").removeSuffix("dp").toInt().dp
    val radiusCard: Dp = sizes.getValue("gk_radius_card").removeSuffix("dp").toInt().dp
    private val press = sizes.getValue("gk_press").toInt()
    private val move = sizes.getValue("gk_move").toInt()
    private val draw = sizes.getValue("gk_draw").toInt()

    fun <T> press(): TweenSpec<T> = tween(press, easing = EASE)
    fun <T> move(): TweenSpec<T> = tween(move, easing = EASE)
    fun <T> draw(): TweenSpec<T> = tween(draw, easing = EASE)

    companion object {
        /** Starts fast and lands softly. The only curve in the app. */
        private val EASE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

        val LIGHT by lazy { Look(false, read("light", "color"), read("light", "dimen") + read("light", "integer")) }
        val DARK by lazy { Look(true, read("light", "color") + read("dark", "color"), read("light", "dimen") + read("light", "integer")) }

        internal fun read(file: String, tag: String): Map<String, String> {
            val rows = xml("look/$file.xml").getElementsByTagName(tag)
            return (0 until rows.length).map { rows.item(it) as Element }.associate { it.getAttribute("name") to it.textContent.trim() }
        }

        internal fun xml(path: String): Element = Look::class.java.classLoader.getResourceAsStream(path)!!.use {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement
        }
    }
}

val LocalLook = staticCompositionLocalOf { Look.LIGHT }

/** Text styles. Same names and roles as the styles Text.* on Android. */
object Type {
    private fun font(name: String, weight: FontWeight): androidx.compose.ui.text.font.Font {
        val bytes = Type::class.java.classLoader.getResourceAsStream("look/font/instrument_sans_$name.ttf")!!.use { it.readBytes() }
        return Font("geckorium-$name", bytes, weight)
    }

    private val family = FontFamily(font("regular", FontWeight.Normal), font("medium", FontWeight.Medium), font("semibold", FontWeight.SemiBold))
    private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tight: Double = 0.0) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = (size * tight).sp)

    val screen = style(26, 32, FontWeight.SemiBold, -0.015)
    val name = style(20, 26, FontWeight.SemiBold, -0.01)
    val code = style(48, 56, FontWeight.Medium).copy(fontFeatureSettings = "tnum")
    val row = style(15, 20, FontWeight.Medium)
    val body = style(14, 20)
    val small = style(13, 18)
    val number = style(15, 20, FontWeight.Medium).copy(fontFeatureSettings = "tnum")
    val log = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp)
}

/** The Material Symbols of the Android app, as Compose vectors. */
object Icons {
    private val cache = HashMap<String, ImageVector>()

    operator fun get(name: String): ImageVector = cache.getOrPut(name) {
        val xml = Look.xml("look/icon/sym_$name.xml")
        val size = xml.getAttribute("android:viewportWidth").toFloat()
        val paths = xml.getElementsByTagName("path")
        ImageVector.Builder(name, 24.dp, 24.dp, size, size).apply {
            for (i in 0 until paths.length) {
                val data = (paths.item(i) as Element).getAttribute("android:pathData")
                addPath(PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color.Black))
            }
        }.build()
    }
}
