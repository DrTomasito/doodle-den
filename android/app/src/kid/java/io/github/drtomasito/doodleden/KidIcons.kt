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

// The kid edition's own little pictures, drawn in code: simple shapes, thick outlines.

/** Every picture a kid button shows. */
enum class KidGlyph { HOME, UNDO, REDO, PHOTO, ERASER, NEW, MORE_COLORS, DOTS, COPY, TRASH, CLOSE, PENCIL, MARKER, PAINT, CRAYON, PEN, SPRAY }

fun KidBrushIcon.glyph(): KidGlyph = when (this) {
    KidBrushIcon.PENCIL -> KidGlyph.PENCIL
    KidBrushIcon.MARKER -> KidGlyph.MARKER
    KidBrushIcon.PAINT -> KidGlyph.PAINT
    KidBrushIcon.CRAYON -> KidGlyph.CRAYON
    KidBrushIcon.PEN -> KidGlyph.PEN
    KidBrushIcon.SPRAY -> KidGlyph.SPRAY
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
    fun poly(vararg pts: Offset) = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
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
            shape(poly(p(0.12f, 0.50f), p(0.50f, 0.14f), p(0.88f, 0.50f)), Color.Transparent)
            box(0.22f, 0.48f, 0.78f, 0.88f, Color.Transparent, 0.03f)
            drawRoundRect(ink, p(0.42f, 0.62f), Size(0.16f * w, 0.26f * h), CornerRadius(0.03f * w))
        }
        KidGlyph.UNDO -> undoArrow(ink, line)
        KidGlyph.REDO -> scale(-1f, 1f) { undoArrow(ink, line) }
        KidGlyph.PHOTO -> {
            box(0.10f, 0.18f, 0.90f, 0.82f, Color.White, 0.08f)
            drawPath(poly(p(0.16f, 0.76f), p(0.38f, 0.44f), p(0.56f, 0.66f), p(0.68f, 0.52f), p(0.84f, 0.76f)), paint)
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
            shape(poly(p(0.68f, 0.38f), p(0.92f, 0.50f), p(0.68f, 0.62f)), Wood)
            drawPath(poly(p(0.84f, 0.46f), p(0.92f, 0.50f), p(0.84f, 0.54f)), paint)
        }
        KidGlyph.MARKER -> rotate(-45f) {
            box(0.10f, 0.34f, 0.62f, 0.66f, Color.White, 0.08f)
            drawRect(paint, p(0.40f, 0.36f), Size(0.10f * w, 0.28f * h))
            shape(poly(p(0.62f, 0.38f), p(0.80f, 0.42f), p(0.92f, 0.50f), p(0.80f, 0.58f), p(0.62f, 0.62f)), paint)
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
            shape(poly(p(0.70f, 0.40f), p(0.90f, 0.46f), p(0.90f, 0.54f), p(0.70f, 0.60f)), paint)
        }
        KidGlyph.PEN -> rotate(-45f) {
            box(0.06f, 0.42f, 0.60f, 0.58f, Color(0xFF3B3F4A), 0.06f)
            box(0.60f, 0.40f, 0.72f, 0.60f, Metal, 0.02f)
            shape(poly(p(0.72f, 0.42f), p(0.94f, 0.50f), p(0.72f, 0.58f)), paint)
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
