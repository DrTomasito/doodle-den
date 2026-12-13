package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** A colour from hue (0..1), saturation and brightness, as 0xRRGGBB. */
internal fun hsvRgb(h: Float, s: Float, v: Float): Int {
    val hh = ((h % 1f + 1f) % 1f) * 6f
    val i = hh.toInt().coerceIn(0, 5)
    val f = hh - i
    val p = v * (1f - s)
    val q = v * (1f - s * f)
    val t = v * (1f - s * (1f - f))
    val (r, g, b) = when (i) {
        0 -> Triple(v, t, p)
        1 -> Triple(q, v, p)
        2 -> Triple(p, v, t)
        3 -> Triple(p, q, v)
        4 -> Triple(t, p, v)
        else -> Triple(v, p, q)
    }
    fun ch(x: Float) = (x * 255f).roundToInt().coerceIn(0, 255)
    return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** The shades shown for hue [hue], light to dark. */
internal fun shadesOf(hue: Float): List<Int> =
    listOf(0.15f to 1f, 0.35f to 1f, 0.6f to 1f, 0.85f to 1f, 1f to 0.85f, 1f to 0.65f, 1f to 0.45f, 1f to 0.28f)
        .map { (s, v) -> hsvRgb(hue, s, v) }

/** The greys, white to black. */
internal val Greys: List<Int> = listOf(0xFFFFFF, 0xE0E0E0, 0xBDBDBD, 0x9E9E9E, 0x757575, 0x545454, 0x333333, 0x111111)

/** More colors: a rainbow to slide along, the shades of the colour picked there, and the greys. Tapping a shade picks it. */
@Composable
internal fun MoreColors(onPick: (Int) -> Unit, onClose: () -> Unit) {
    var hue by remember { mutableFloatStateOf(0f) }
    KidSheet(onDismiss = onClose) {
        Text("More colors", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        HueStrip(hue, { hue = it }, Modifier.width(480.dp).height(64.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shadesOf(hue).forEachIndexed { i, rgb -> Swatch(rgb, "shade ${i + 1}", false, 52.dp, onPick) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Greys.forEachIndexed { i, rgb -> Swatch(rgb, "grey ${i + 1}", false, 52.dp, onPick) }
        }
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), onClick = onClose)
    }
}

/** A rainbow strip: tap or slide along it to choose a hue. */
@Composable
private fun HueStrip(hue: Float, onHue: (Float) -> Unit, modifier: Modifier) {
    val rainbow = remember { (0..12).map { rgbColor(hsvRgb(it / 12f, 1f, 1f)) } }
    Canvas(
        modifier.fillMaxWidth().semantics { contentDescription = "Rainbow" }.pointerInput(Unit) {
            fun at(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 0.999f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                onHue(at(down.position.x))
                drag(down.id) { c ->
                    c.consume()
                    onHue(at(c.position.x))
                }
            }
        },
    ) {
        val r = 18.dp.toPx()
        drawRoundRect(Brush.horizontalGradient(rainbow), cornerRadius = CornerRadius(r))
        val x = hue * size.width
        drawRoundRect(Color.White, Offset(x - 8.dp.toPx(), 0f), Size(16.dp.toPx(), size.height), CornerRadius(8.dp.toPx()), style = Stroke(5.dp.toPx()))
        drawRoundRect(Kid.Ink, Offset(x - 8.dp.toPx(), 0f), Size(16.dp.toPx(), size.height), CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
}
