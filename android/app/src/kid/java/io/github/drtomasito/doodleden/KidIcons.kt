package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.cos // M6
import kotlin.math.sin // M6

// The kid edition's own little pictures, drawn in code: simple shapes, thick outlines.

/** Every picture a kid button shows. */
enum class KidGlyph {
    HOME, UNDO, REDO, PHOTO, ERASER, NEW, MORE_COLORS, DOTS, COPY, TRASH, CLOSE,
    PENCIL, MARKER, PAINT, CRAYON, PEN, SPRAY,
    WATERCOLOR, SPLATTER, AIRBRUSH, CHARCOAL, CHALK, OIL, BRUSH_PEN, SPARKLE, FLOWER,
    MORE_BRUSHES, EYE, EYE_HIDDEN,
    // polish: the home screen's own pictures (a new drawing, a new flip book, a scanned drawing)
    DRAWING, FLIP_BOOK, SCAN,
    HISTORY, // M6: a clock with an arrow going back round it
    COMIC, // M11: a page of panels with a speech bubble
    CHARACTER, // M12: a little mannequin (CharacterScreens.kt)
    TOGETHER, // M13: two pencils drawing on one sheet (GameScreens.kt)
}

fun KidBrushIcon.glyph(): KidGlyph = when (this) {
    KidBrushIcon.PENCIL -> KidGlyph.PENCIL
    KidBrushIcon.MARKER -> KidGlyph.MARKER
    KidBrushIcon.PAINT -> KidGlyph.PAINT
    KidBrushIcon.CRAYON -> KidGlyph.CRAYON
    KidBrushIcon.PEN -> KidGlyph.PEN
    KidBrushIcon.SPRAY -> KidGlyph.SPRAY
    KidBrushIcon.WATERCOLOR -> KidGlyph.WATERCOLOR
    KidBrushIcon.SPLATTER -> KidGlyph.SPLATTER
    KidBrushIcon.AIRBRUSH -> KidGlyph.AIRBRUSH
    KidBrushIcon.CHARCOAL -> KidGlyph.CHARCOAL
    KidBrushIcon.CHALK -> KidGlyph.CHALK
    KidBrushIcon.OIL -> KidGlyph.OIL
    KidBrushIcon.BRUSH_PEN -> KidGlyph.BRUSH_PEN
    KidBrushIcon.SPARKLE -> KidGlyph.SPARKLE
    KidBrushIcon.FLOWER -> KidGlyph.FLOWER
}

/** [glyph] drawn in [ink], its coloured part (a brush's tip) in [paint]. */
@Composable
fun KidIcon(glyph: KidGlyph, ink: Color, modifier: Modifier = Modifier, paint: Color = ink) {
    Canvas(modifier) { drawGlyph(glyph, ink, paint) }
}

private val Wood = Color(0xFFF2CC8F)
private val Metal = Color(0xFFB8BEC8)
private val Pink = Color(0xFFF48FB1)
private val Sleeve = Color(0xFF5C9DED)

fun DrawScope.drawGlyph(glyph: KidGlyph, ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val line = w * 0.075f
    val thin = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * w, y * h)
    // (x, y pairs, as shares of the size)
    fun poly(vararg xy: Float) = Path().apply {
        moveTo(xy[0] * w, xy[1] * h)
        for (i in 2 until xy.size step 2) lineTo(xy[i] * w, xy[i + 1] * h)
        close()
    }
    fun box(l: Float, t: Float, r: Float, b: Float, fill: Color, round: Float = 0.04f) {
        drawRoundRect(fill, p(l, t), Size((r - l) * w, (b - t) * h), CornerRadius(round * w))
        drawRoundRect(ink, p(l, t), Size((r - l) * w, (b - t) * h), CornerRadius(round * w), style = thin)
    }
    fun shape(path: Path, fill: Color) {
        drawPath(path, fill)
        drawPath(path, ink, style = thin)
    }
    when (glyph) {
        KidGlyph.HOME -> {
            shape(poly(0.12f, 0.50f, 0.50f, 0.14f, 0.88f, 0.50f), Color.Transparent)
            box(0.22f, 0.48f, 0.78f, 0.88f, Color.Transparent, 0.03f)
            drawRoundRect(ink, p(0.42f, 0.62f), Size(0.16f * w, 0.26f * h), CornerRadius(0.03f * w))
        }
        KidGlyph.UNDO -> undoArrow(ink, line)
        KidGlyph.REDO -> scale(-1f, 1f) { undoArrow(ink, line) }
        KidGlyph.PHOTO -> {
            box(0.10f, 0.18f, 0.90f, 0.82f, Color.White, 0.08f)
            drawPath(poly(0.16f, 0.76f, 0.38f, 0.44f, 0.56f, 0.66f, 0.68f, 0.52f, 0.84f, 0.76f), paint)
            drawCircle(Color(0xFFFFC233), 0.08f * w, p(0.70f, 0.34f))
        }
        KidGlyph.ERASER -> rotate(-40f) {
            box(0.14f, 0.34f, 0.86f, 0.66f, Pink, 0.06f)
            box(0.14f, 0.34f, 0.40f, 0.66f, Sleeve, 0.06f)
        }
        KidGlyph.NEW -> {
            drawCircle(paint, 0.42f * w, p(0.5f, 0.5f))
            drawLine(ink, p(0.5f, 0.28f), p(0.5f, 0.72f), line * 1.4f, StrokeCap.Round)
            drawLine(ink, p(0.28f, 0.5f), p(0.72f, 0.5f), line * 1.4f, StrokeCap.Round)
        }
        KidGlyph.MORE_COLORS -> {
            val rainbow = listOf(
                Color(0xFFEF4444), Color(0xFFFF8A1F), Color(0xFFFFD43B), Color(0xFF37B24D),
                Color(0xFF339AF0), Color(0xFF8E5CE6), Color(0xFFF06595), Color(0xFFEF4444),
            )
            drawCircle(Brush.sweepGradient(rainbow, p(0.5f, 0.5f)), 0.42f * w, p(0.5f, 0.5f))
            drawCircle(Color.White, 0.16f * w, p(0.5f, 0.5f))
            drawCircle(ink, 0.42f * w, p(0.5f, 0.5f), style = thin)
        }
        KidGlyph.DOTS -> for (x in listOf(0.25f, 0.5f, 0.75f)) drawCircle(ink, 0.08f * w, p(x, 0.5f))
        KidGlyph.COPY -> {
            box(0.14f, 0.14f, 0.64f, 0.64f, Color.White, 0.06f)
            box(0.36f, 0.36f, 0.86f, 0.86f, Color.White, 0.06f)
        }
        KidGlyph.TRASH -> {
            box(0.24f, 0.30f, 0.76f, 0.88f, Color.Transparent, 0.05f)
            drawLine(ink, p(0.14f, 0.24f), p(0.86f, 0.24f), line, StrokeCap.Round)
            drawLine(ink, p(0.40f, 0.14f), p(0.60f, 0.14f), line, StrokeCap.Round)
            for (x in listOf(0.40f, 0.60f)) drawLine(ink, p(x, 0.42f), p(x, 0.76f), line * 0.8f, StrokeCap.Round)
        }
        KidGlyph.CLOSE -> {
            drawLine(ink, p(0.24f, 0.24f), p(0.76f, 0.76f), line * 1.3f, StrokeCap.Round)
            drawLine(ink, p(0.76f, 0.24f), p(0.24f, 0.76f), line * 1.3f, StrokeCap.Round)
        }
        KidGlyph.PENCIL -> rotate(-45f) {
            box(0.20f, 0.38f, 0.68f, 0.62f, paint, 0.02f)
            box(0.08f, 0.38f, 0.20f, 0.62f, Pink, 0.04f)
            shape(poly(0.68f, 0.38f, 0.92f, 0.50f, 0.68f, 0.62f), Wood)
            drawPath(poly(0.84f, 0.46f, 0.92f, 0.50f, 0.84f, 0.54f), paint)
        }
        KidGlyph.MARKER -> rotate(-45f) {
            box(0.10f, 0.34f, 0.62f, 0.66f, Color.White, 0.08f)
            drawRect(paint, p(0.40f, 0.36f), Size(0.10f * w, 0.28f * h))
            shape(poly(0.62f, 0.38f, 0.80f, 0.42f, 0.92f, 0.50f, 0.80f, 0.58f, 0.62f, 0.62f), paint)
        }
        KidGlyph.PAINT -> rotate(-45f) {
            box(0.06f, 0.45f, 0.52f, 0.55f, Color(0xFFB7794B), 0.05f)
            box(0.52f, 0.40f, 0.64f, 0.60f, Metal, 0.02f)
            val tip = Path().apply {
                moveTo(0.64f * w, 0.38f * h)
                cubicTo(0.80f * w, 0.36f * h, 0.90f * w, 0.46f * h, 0.96f * w, 0.50f * h)
                cubicTo(0.90f * w, 0.54f * h, 0.80f * w, 0.64f * h, 0.64f * w, 0.62f * h)
                close()
            }
            shape(tip, paint)
        }
        KidGlyph.CRAYON -> rotate(-45f) {
            box(0.10f, 0.36f, 0.70f, 0.64f, paint, 0.04f)
            drawLine(ink.copy(alpha = 0.55f), p(0.24f, 0.36f), p(0.24f, 0.64f), line * 0.7f)
            drawLine(ink.copy(alpha = 0.55f), p(0.56f, 0.36f), p(0.56f, 0.64f), line * 0.7f)
            shape(poly(0.70f, 0.40f, 0.90f, 0.46f, 0.90f, 0.54f, 0.70f, 0.60f), paint)
        }
        KidGlyph.PEN -> rotate(-45f) {
            box(0.06f, 0.42f, 0.60f, 0.58f, Color(0xFF3B3F4A), 0.06f)
            box(0.60f, 0.40f, 0.72f, 0.60f, Metal, 0.02f)
            shape(poly(0.72f, 0.42f, 0.94f, 0.50f, 0.72f, 0.58f), paint)
        }
        KidGlyph.SPRAY -> {
            box(0.20f, 0.36f, 0.58f, 0.90f, paint, 0.08f)
            box(0.28f, 0.22f, 0.50f, 0.36f, Metal, 0.03f)
            box(0.34f, 0.12f, 0.46f, 0.22f, Color.White, 0.02f)
            for ((x, y, r) in listOf(Triple(0.66f, 0.14f, 0.045f), Triple(0.78f, 0.22f, 0.04f), Triple(0.88f, 0.12f, 0.035f), Triple(0.72f, 0.32f, 0.035f), Triple(0.86f, 0.34f, 0.03f), Triple(0.92f, 0.24f, 0.025f))) {
                drawCircle(paint, r * w, p(x, y))
                drawCircle(ink, r * w, p(x, y), style = Stroke(width = line * 0.35f))
            }
        }
        KidGlyph.WATERCOLOR -> {
            // a drop of paint over a soft puddle
            drawOval(paint.copy(alpha = 0.35f), p(0.10f, 0.66f), Size(0.80f * w, 0.24f * h))
            val drop = Path().apply {
                moveTo(0.50f * w, 0.08f * h)
                cubicTo(0.62f * w, 0.30f * h, 0.78f * w, 0.42f * h, 0.78f * w, 0.56f * h)
                cubicTo(0.78f * w, 0.74f * h, 0.64f * w, 0.84f * h, 0.50f * w, 0.84f * h)
                cubicTo(0.36f * w, 0.84f * h, 0.22f * w, 0.74f * h, 0.22f * w, 0.56f * h)
                cubicTo(0.22f * w, 0.42f * h, 0.38f * w, 0.30f * h, 0.50f * w, 0.08f * h)
                close()
            }
            shape(drop, paint.copy(alpha = 0.75f))
            drawCircle(Color.White.copy(alpha = 0.8f), 0.06f * w, p(0.40f, 0.58f))
        }
        KidGlyph.SPLATTER -> {
            drawCircle(paint, 0.22f * w, p(0.44f, 0.52f))
            drawCircle(ink, 0.22f * w, p(0.44f, 0.52f), style = thin)
            for ((x, y, r) in listOf(Triple(0.80f, 0.24f, 0.07f), Triple(0.84f, 0.62f, 0.06f), Triple(0.16f, 0.20f, 0.05f), Triple(0.58f, 0.12f, 0.045f), Triple(0.18f, 0.84f, 0.06f), Triple(0.66f, 0.88f, 0.04f))) {
                drawCircle(paint, r * w, p(x, y))
                drawCircle(ink, r * w, p(x, y), style = Stroke(width = line * 0.35f))
            }
        }
        KidGlyph.AIRBRUSH -> {
            // a soft cloud of colour
            drawCircle(Brush.radialGradient(listOf(paint, paint.copy(alpha = 0f)), p(0.5f, 0.5f), 0.44f * w), 0.44f * w, p(0.5f, 0.5f))
            drawCircle(ink.copy(alpha = 0.3f), 0.44f * w, p(0.5f, 0.5f), style = Stroke(width = line * 0.4f))
        }
        KidGlyph.CHARCOAL -> rotate(-45f) {
            box(0.14f, 0.40f, 0.78f, 0.60f, Color(0xFF3A3A3A), 0.03f)
            shape(poly(0.78f, 0.40f, 0.92f, 0.47f, 0.92f, 0.53f, 0.78f, 0.60f), paint)
        }
        KidGlyph.CHALK -> rotate(-30f) {
            box(0.16f, 0.38f, 0.80f, 0.62f, paint, 0.10f)
            drawLine(ink.copy(alpha = 0.4f), p(0.30f, 0.46f), p(0.62f, 0.46f), line * 0.6f, StrokeCap.Round)
        }
        KidGlyph.OIL -> rotate(-45f) {
            // a squeezed paint tube
            box(0.10f, 0.32f, 0.62f, 0.68f, Color.White, 0.06f)
            drawRect(paint, p(0.22f, 0.38f), Size(0.30f * w, 0.24f * h))
            box(0.62f, 0.42f, 0.74f, 0.58f, Metal, 0.02f)
            drawCircle(paint, 0.09f * w, p(0.84f, 0.50f))
            drawCircle(ink, 0.09f * w, p(0.84f, 0.50f), style = thin)
        }
        KidGlyph.BRUSH_PEN -> rotate(-45f) {
            box(0.06f, 0.42f, 0.56f, 0.58f, Color(0xFF3B3F4A), 0.06f)
            val tip = Path().apply {
                moveTo(0.56f * w, 0.40f * h)
                cubicTo(0.74f * w, 0.40f * h, 0.88f * w, 0.48f * h, 0.96f * w, 0.50f * h)
                cubicTo(0.88f * w, 0.52f * h, 0.74f * w, 0.60f * h, 0.56f * w, 0.60f * h)
                close()
            }
            shape(tip, paint)
        }
        KidGlyph.SPARKLE -> {
            fun star(cx: Float, cy: Float, r: Float) = Path().apply {
                moveTo(cx * w, (cy - r) * h)
                quadraticTo(cx * w, cy * h, (cx + r) * w, cy * h)
                quadraticTo(cx * w, cy * h, cx * w, (cy + r) * h)
                quadraticTo(cx * w, cy * h, (cx - r) * w, cy * h)
                quadraticTo(cx * w, cy * h, cx * w, (cy - r) * h)
                close()
            }
            shape(star(0.42f, 0.56f, 0.36f), paint)
            shape(star(0.80f, 0.22f, 0.16f), paint)
            shape(star(0.82f, 0.80f, 0.10f), paint)
        }
        KidGlyph.FLOWER -> {
            for (i in 0 until 6) {
                val a = Math.toRadians(i * 60.0)
                val x = 0.5f + 0.24f * kotlin.math.cos(a).toFloat()
                val y = 0.5f + 0.24f * kotlin.math.sin(a).toFloat()
                drawCircle(paint, 0.17f * w, p(x, y))
                drawCircle(ink, 0.17f * w, p(x, y), style = thin)
            }
            drawCircle(Color(0xFFFFC233), 0.15f * w, p(0.5f, 0.5f))
            drawCircle(ink, 0.15f * w, p(0.5f, 0.5f), style = thin)
        }
        KidGlyph.MORE_BRUSHES -> {
            // three brush tips fanned out, with a plus
            for ((angle, color) in listOf(-30f to Color(0xFFEF4444), 0f to Color(0xFF37B24D), 30f to Color(0xFF4DABF7))) {
                rotate(angle, p(0.5f, 0.92f)) {
                    box(0.45f, 0.40f, 0.55f, 0.92f, Color(0xFFB7794B), 0.04f)
                    shape(poly(0.45f, 0.40f, 0.50f, 0.12f, 0.55f, 0.40f), color)
                }
            }
        }
        KidGlyph.DRAWING -> {
            // a sheet of paper with a squiggle and a sun on it
            box(0.20f, 0.12f, 0.80f, 0.88f, paint, 0.06f)
            val wave = Path().apply {
                moveTo(0.32f * w, 0.66f * h)
                cubicTo(0.42f * w, 0.42f * h, 0.52f * w, 0.84f * h, 0.68f * w, 0.50f * h)
            }
            drawPath(wave, ink, style = thin)
            drawCircle(ink, 0.07f * w, p(0.38f, 0.32f))
        }
        KidGlyph.FLIP_BOOK -> {
            // a stack of pages fanned out, a ball flying across the top one
            rotate(-14f, p(0.5f, 0.9f)) { box(0.22f, 0.18f, 0.74f, 0.86f, paint, 0.05f) }
            rotate(-6f, p(0.5f, 0.9f)) { box(0.24f, 0.16f, 0.76f, 0.84f, paint, 0.05f) }
            box(0.28f, 0.14f, 0.80f, 0.82f, paint, 0.05f)
            drawCircle(ink, 0.08f * w, p(0.64f, 0.42f))
            drawLine(ink, p(0.38f, 0.36f), p(0.50f, 0.36f), line * 0.8f, StrokeCap.Round)
            drawLine(ink, p(0.36f, 0.48f), p(0.50f, 0.48f), line * 0.8f, StrokeCap.Round)
        }
        KidGlyph.SCAN -> {
            // a sheet of paper inside the four corner marks of a scanner
            box(0.30f, 0.24f, 0.70f, 0.76f, paint, 0.03f)
            for ((x0, y0, x1) in listOf(Triple(0.38f, 0.40f, 0.62f), Triple(0.38f, 0.52f, 0.62f), Triple(0.38f, 0.64f, 0.54f))) {
                drawLine(ink, p(x0, y0), p(x1, y0), line * 0.7f, StrokeCap.Round)
            }
            for ((cx, cy) in listOf(0.10f to 0.10f, 0.90f to 0.10f, 0.10f to 0.90f, 0.90f to 0.90f)) {
                val dx = if (cx < 0.5f) 0.18f else -0.18f
                val dy = if (cy < 0.5f) 0.18f else -0.18f
                val corner = Path().apply {
                    moveTo(cx * w, (cy + dy) * h)
                    lineTo(cx * w, cy * h)
                    lineTo((cx + dx) * w, cy * h)
                }
                drawPath(corner, ink, style = thin)
            }
        }
        KidGlyph.HISTORY -> historyClock(ink, line) // M6
        KidGlyph.COMIC -> drawComicGlyph(ink, paint) // M11 (ComicScreens.kt)
        KidGlyph.CHARACTER -> drawCharacterGlyph(ink, paint) // M12
        KidGlyph.TOGETHER -> drawTogether(ink, paint, line) // M13
        KidGlyph.EYE, KidGlyph.EYE_HIDDEN -> {
            val eye = Path().apply {
                moveTo(0.08f * w, 0.50f * h)
                quadraticTo(0.50f * w, 0.08f * h, 0.92f * w, 0.50f * h)
                quadraticTo(0.50f * w, 0.92f * h, 0.08f * w, 0.50f * h)
                close()
            }
            shape(eye, Color.White)
            drawCircle(Color(0xFF4DABF7), 0.16f * w, p(0.5f, 0.5f))
            drawCircle(ink, 0.07f * w, p(0.5f, 0.5f))
            if (glyph == KidGlyph.EYE_HIDDEN) {
                drawLine(Color.White, p(0.16f, 0.16f), p(0.84f, 0.84f), line * 2.4f, StrokeCap.Round)
                drawLine(ink, p(0.16f, 0.16f), p(0.84f, 0.84f), line * 1.2f, StrokeCap.Round)
            }
        }
    }
}

/** A curved arrow pointing back to the left. */
private fun DrawScope.undoArrow(ink: Color, line: Float) {
    val w = size.width
    val h = size.height
    val curve = Path().apply {
        moveTo(0.80f * w, 0.78f * h)
        cubicTo(0.86f * w, 0.42f * h, 0.56f * w, 0.30f * h, 0.30f * w, 0.42f * h)
    }
    drawPath(curve, ink, style = Stroke(width = line * 1.3f, cap = StrokeCap.Round))
    val head = Path().apply {
        moveTo(0.14f * w, 0.48f * h)
        lineTo(0.38f * w, 0.24f * h)
        lineTo(0.42f * w, 0.60f * h)
        close()
    }
    drawPath(head, ink)
}

/** M6: a clock face, with an arrow going back (anticlockwise) round its top. */
private fun DrawScope.historyClock(ink: Color, line: Float) {
    val w = size.width
    val c = Offset(0.54f * w, 0.56f * size.height)
    val thin = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawCircle(Color.White, 0.25f * w, c)
    drawCircle(ink, 0.25f * w, c, style = thin)
    drawLine(ink, c, Offset(c.x, c.y - 0.15f * w), line, StrokeCap.Round)
    drawLine(ink, c, Offset(c.x + 0.11f * w, c.y + 0.05f * w), line, StrokeCap.Round)
    // the arrow: round the top from the right, its head on the left pointing down and back
    val r = 0.40f * w
    drawArc(ink, START_DEGREES, 135f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(width = line * 1.2f, cap = StrokeCap.Round))
    val a = Math.toRadians(START_DEGREES.toDouble())
    val tip = Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
    // (going back round the circle: the way the angle gets smaller)
    val along = Offset(sin(a).toFloat(), -cos(a).toFloat())
    val across = Offset(-along.y, along.x)
    val head = Path().apply {
        moveTo(tip.x + along.x * 0.17f * w, tip.y + along.y * 0.17f * w)
        lineTo(tip.x + across.x * 0.12f * w, tip.y + across.y * 0.12f * w)
        lineTo(tip.x - across.x * 0.12f * w, tip.y - across.y * 0.12f * w)
        close()
    }
    drawPath(head, ink)
}

/** M6: where the clock's arrow starts (its head), degrees clockwise from three o'clock. */
private const val START_DEGREES = 195f
