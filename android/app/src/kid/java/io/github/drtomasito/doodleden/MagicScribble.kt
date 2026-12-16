package io.github.drtomasito.doodleden

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Milestone 7, Magic scribble: he scribbles a little colour inside each shape on the Color layer
// and taps Magic!, and every shape holding a scribble fills up to the Outline's lines with the
// colour scribbled most in it, as one undo step. The working-out is the engine's
// (CanvasSession.magicScribble); the rules are in ColoringRules (magicOffered, magicSaid), the
// call in KidColoring.magic, and the button in ColoringPanel. This file draws the button's picture.

/** Magic!: a wand, a star in the paint colour at its tip, and two sparkles. */
internal fun DrawScope.drawMagicWand(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    drawLine(ink, Offset(w * 0.14f, h * 0.90f), Offset(w * 0.56f, h * 0.48f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    val tip = Offset(w * 0.68f, h * 0.34f)
    val star = sparkleStar(tip, outer = w * 0.28f, inner = w * 0.12f)
    drawPath(star, paint)
    drawCircle(ink, w * 0.06f, Offset(w * 0.22f, h * 0.24f))
    drawCircle(ink, w * 0.05f, Offset(w * 0.90f, h * 0.74f))
}

/** A five-pointed star about [c], its points [outer] out and its dips [inner] out. */
private fun sparkleStar(c: Offset, outer: Float, inner: Float): Path = Path().apply {
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) outer else inner
        val a = -PI / 2 + i * PI / 5
        val p = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}
