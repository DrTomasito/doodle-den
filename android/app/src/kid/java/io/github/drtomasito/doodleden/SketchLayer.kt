package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.ui.CanvasSpace
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Milestone 8, the Sketch layer: a coloring picture's fourth layer, for rough guide lines in light
// blue, under the Outline's lines and over the colour. The rules are in ColoringRules (Coloring.kt),
// the engine calls in KidColoring, the button in ColoringBar; here: the picture saved for Photos
// without it, the button's picture, and the note over the colours while sketching.

/** The Sketch's blue, as Compose draws it. */
internal val SketchBlue = Color(0xFF000000 or ColoringRules.SKETCH_BLUE.toLong())

/**
 * The picture Save to Photos (and the copy made on leaving) writes when the Sketch shows: the
 * whole picture without it. The engine's time-lapse frame is the picture without its private
 * layers (the Sketch is one), made on the GPU under the canvas's lock, so the screen never shows it
 * hidden and nothing goes in the undo history. At most 2048 pixels on its longer side (the engine's
 * limit for such a picture), in the canvas's colours.
 */
internal object SketchPhoto {
    private const val TAG = "kid-sketch"
    private const val TRIES = 4
    private const val WAIT_MS = 150L

    /** The picture of [s] without the Sketch written to [file] as a PNG: whether it was. Off the main thread. */
    fun write(s: CanvasSession, file: File): Boolean = try {
        val info = s.info()
        val side = if (info.width > info.height) info.width else info.height
        var frame = s.timeLapseFrame(side)
        // (none while the frames still lay a stroke's end: a moment later)
        var tries = 1
        while (frame == null && tries < TRIES) {
            Thread.sleep(WAIT_MS)
            frame = s.timeLapseFrame(side)
            tries++
        }
        if (frame == null) {
            AppLog.i(TAG, "the picture without the Sketch couldn't be read: saved with it")
            false
        } else {
            val bitmap = CanvasSpace.tag(Bitmap.createBitmap(frame.width.toInt(), frame.height.toInt(), Bitmap.Config.ARGB_8888))
            try {
                // (premultiplied, as the bitmap keeps its pixels)
                bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(frame.rgba))
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
            file.isFile && file.length() > 0
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "the picture without the Sketch couldn't be written", e)
        false
    }
}

/** The Sketch button's picture: a star roughed out in light blue pencil, twice over (in [ink] when chosen). */
internal fun DrawScope.drawSketchIcon(ink: Color, chosen: Boolean) {
    val lines = if (chosen) ink else SketchBlue
    val c = Offset(size.width / 2f, size.height * 0.54f)
    val outer = size.minDimension * 0.44f
    fun star(turn: Double, grow: Float, dx: Float, dy: Float): Path = Path().apply {
        for (i in 0 until 10) {
            val r = (if (i % 2 == 0) outer else outer * 0.45f) * grow
            val a = -PI / 2 + i * PI / 5 + turn
            val x = c.x + dx + (r * cos(a)).toFloat()
            val y = c.y + dy + (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val thin = Stroke(width = size.width * 0.05f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(star(0.0, 1f, 0f, 0f), lines, style = thin)
    drawPath(star(0.06, 0.93f, size.width * 0.03f, size.height * 0.02f), lines.copy(alpha = 0.7f), style = thin)
}

/**
 * Over the colours, dimmed, while the Sketch is the layer: its blue shown as the chosen colour,
 * with why. Tapping it is as tapping a colour ([onTap]: the Sketch keeps its blue, and says so).
 */
@Composable
internal fun SketchColorsNote(onTap: () -> Unit, modifier: Modifier = Modifier) {
    val words = "Sketch lines are light blue"
    Row(
        modifier.clip(RoundedCornerShape(30.dp)).background(Color.White).border(2.dp, Kid.Line, RoundedCornerShape(30.dp))
            .clickable(role = Role.Button, onClickLabel = words, onClick = onTap)
            .semantics { contentDescription = words }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the blue as a chosen swatch: ringed
        Box(Modifier.size(44.dp).border(3.dp, Kid.Accent, CircleShape).padding(5.dp).clip(CircleShape).background(SketchBlue))
        Text(words, color = Kid.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The colours shown dimmed while the Sketch is the layer (its own blue is the one it paints in). */
internal const val SKETCH_DIMMED = 0.35f

/** [content] (the colours), dimmed with the Sketch's note over it if [sketching]. */
@Composable
internal fun SketchColors(sketching: Boolean, onNote: () -> Unit, content: @Composable () -> Unit) {
    if (!sketching) return content()
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.alpha(SKETCH_DIMMED)) { content() }
        SketchColorsNote(onTap = onNote)
    }
}

// ---- the coloring bar's sizes (polish: four layer buttons fit) ----

internal object ColoringBarSizes {
    /** The tallest and shortest a button of the bar's column is (the kid screens' least touch target). */
    const val TALLEST = 72f
    const val SHORTEST = 56f

    /** The space between the column's buttons, and what the panel round it takes (padding and border). */
    const val GAP = 6f
    const val PANEL = 20f

    /** The divider between the layers and the tools, with its gap. */
    const val DIVIDER = 2f + GAP

    /**
     * How tall each of the column's [rows] buttons is in [height] dp: as tall as they fit, from
     * [SHORTEST] to [TALLEST] (shorter than that, the column scrolls).
     */
    fun buttonHeight(height: Float, rows: Int): Float {
        if (rows <= 0) return TALLEST
        val room = height - PANEL - DIVIDER - GAP * (rows - 1)
        return (room / rows).coerceIn(SHORTEST, TALLEST)
    }

    /** One layer's button on the strip with its eye, and the gap after it. */
    const val STRIP_LAYER = 108f
    const val STRIP_EYE = 56f
    const val STRIP_INNER_GAP = 4f

    /**
     * Whether the strip (the tablet upright) has its [layers] buttons and its tools ([toolWidths],
     * dp each) on one row in [width] dp; else the tools go on a second row under the layers.
     */
    fun stripOneRow(width: Float, layers: Int, toolWidths: List<Float>): Boolean {
        val items = layers + (if (toolWidths.isEmpty()) 0 else 1 + toolWidths.size)
        val need = layers * (STRIP_LAYER + STRIP_INNER_GAP + STRIP_EYE) + (if (toolWidths.isEmpty()) 0f else 2f) +
            toolWidths.sum() + GAP * (items - 1).coerceAtLeast(0) + PANEL
        return need <= width
    }
}
