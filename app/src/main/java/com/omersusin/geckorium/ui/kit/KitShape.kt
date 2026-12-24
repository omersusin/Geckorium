package com.omersusin.geckorium.ui.kit

import android.graphics.Matrix
import android.graphics.Path
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.google.android.material.shape.MaterialShapes

/**
 * Shape vocabulary. The polygons come from Material 3; this enum gives them
 * stable names, so layouts, code and docs talk about the same thing.
 *
 * Keep the order in sync with the `kitShape` enum in res/values/attrs.xml.
 */
enum class KitShape(private val source: () -> RoundedPolygon) {
    CIRCLE({ MaterialShapes.CIRCLE }),
    SQUARE({ MaterialShapes.SQUARE }),
    SLANTED({ MaterialShapes.SLANTED_SQUARE }),
    PILL({ MaterialShapes.PILL }),
    COOKIE_4({ MaterialShapes.COOKIE_4 }),
    COOKIE_6({ MaterialShapes.COOKIE_6 }),
    COOKIE_7({ MaterialShapes.COOKIE_7 }),
    COOKIE_9({ MaterialShapes.COOKIE_9 }),
    COOKIE_12({ MaterialShapes.COOKIE_12 }),
    CLOVER_4({ MaterialShapes.CLOVER_4 }),
    CLOVER_8({ MaterialShapes.CLOVER_8 }),
    SUNNY({ MaterialShapes.SUNNY }),
    SOFT_BURST({ MaterialShapes.SOFT_BURST }),
    SOFT_BOOM({ MaterialShapes.SOFT_BOOM }),
    PENTAGON({ MaterialShapes.PENTAGON }),
    GEM({ MaterialShapes.GEM }),
    DIAMOND({ MaterialShapes.DIAMOND }),
    ARCH({ MaterialShapes.ARCH }),
    PUFFY({ MaterialShapes.PUFFY }),
    GHOSTISH({ MaterialShapes.GHOSTISH }),
    CLAM_SHELL({ MaterialShapes.CLAM_SHELL }),
    FLOWER({ MaterialShapes.FLOWER }),
    BUN({ MaterialShapes.BUN }),
    HEART({ MaterialShapes.HEART });

    val polygon: RoundedPolygon by lazy { source() }

    companion object {
        fun of(index: Int): KitShape = entries.getOrElse(index) { CIRCLE }

        private val morphs = HashMap<Pair<KitShape, KitShape>, Morph>()

        /** Morphs are costly to build and cheap to draw, so they are cached. */
        fun morph(from: KitShape, to: KitShape): Morph = synchronized(morphs) {
            morphs.getOrPut(from to to) { Morph(from.polygon, to.polygon) }
        }
    }
}

/**
 * Writes the morph at [progress] into [out], centred on ([cx], [cy]) with the
 * given [size]. Material polygons live in a 1×1 box, so scaling is enough.
 */
fun Morph.writeTo(
    out: Path,
    progress: Float,
    cx: Float,
    cy: Float,
    size: Float,
    rotation: Float = 0f,
    scratch: Matrix = Matrix()
) {
    out.rewind()
    toPath(progress.coerceIn(-0.2f, 1.2f), out)
    scratch.reset()
    scratch.postTranslate(-0.5f, -0.5f)
    if (rotation != 0f) scratch.postRotate(rotation)
    scratch.postScale(size, size)
    scratch.postTranslate(cx, cy)
    out.transform(scratch)
}
