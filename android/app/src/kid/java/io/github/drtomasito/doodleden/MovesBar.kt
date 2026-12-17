package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Animation A3: the Moves row. Big picture buttons for the ready-made moves (a stick figure doing
// the move, and a short label), scrolling sideways when they don't fit, then Loop and Save movie.
// It takes plain state and lambdas, so the Stage can show it and the tests can draw it with made-up
// values; it is not joined to the Stage here (a later, small step).

/** A move's button: its move [id] (what is played), its short [label], and the stick-figure [picture] on it (none: just the label). */
data class MoveChoice(val id: String, val label: String, val picture: StickFigure?, val kind: MoveKind? = MoveKind.byId(id))

/**
 * The buttons for the moves [puppet] can do, in order, each with its kind's picture for a character
 * like it. Idle (breathing) has no button: it is what a puppet does when no move is playing.
 */
fun moveChoices(puppet: Puppet): List<MoveChoice> {
    val rig = PuppetMoves.rigOf(puppet)
    return PuppetMoves.kindsFor(puppet).filter { it != MoveKind.IDLE }.map { MoveChoice(it.id, it.label, PuppetSticks.buttonFigure(it, rig), it) }
}

private val Near = Color(0xFF2F6FDE)
private val Far = Color(0xFFF08C1E)
private val Extra = Color(0xFF8A9A5B)
private val Piece = Color(0xFFF5C542)

/**
 * The Moves row: a button for each of [moves] ([playing] is the one playing, marked), [loop] on or
 * off, and Save movie; while [saving] (0..1 how far), how far it is and a Stop button instead.
 * Tapping a move calls [onMove] with its id; [onLoop], [onSave] and [onStopSaving] the others.
 * Save movie is faded and does nothing unless [canSave].
 */
@Composable
fun MovesBar(
    moves: List<MoveChoice>,
    playing: String?,
    loop: Boolean,
    saving: Float?,
    onMove: (String) -> Unit,
    onLoop: () -> Unit,
    onSave: () -> Unit,
    onStopSaving: () -> Unit,
    modifier: Modifier = Modifier,
    canSave: Boolean = true,
    buttonSize: Dp = 88.dp,
) {
    KidPanel(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (m in moves) {
                    MoveButton(m.label, selected = m.id == playing, size = buttonSize, onClick = { onMove(m.id) }) { ink ->
                        drawMovePicture(m, ink)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(2.dp).height(buttonSize * 0.7f).background(Kid.Line))
            Spacer(Modifier.width(10.dp))
            MoveButton("Loop", selected = loop, size = buttonSize, onClick = onLoop) { ink -> drawLoop(ink) }
            Spacer(Modifier.width(8.dp))
            if (saving == null) {
                MoveButton("Save movie", selected = false, size = buttonSize, width = buttonSize * 1.25f, enabled = canSave, onClick = onSave) { ink -> drawFilm(ink) }
            } else {
                SavingBox(saving, buttonSize, onStopSaving)
            }
        }
    }
}

/** A big square button: a picture drawn by [picture] over a short [label] (a long one on two lines if it must, the picture shrinking to make room), filled with the accent when [selected]. */
@Composable
private fun MoveButton(
    label: String,
    selected: Boolean,
    size: Dp,
    onClick: () -> Unit,
    width: Dp = size,
    enabled: Boolean = true,
    picture: DrawScope.(Color) -> Unit,
) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        Modifier.width(width).height(size).clip(RoundedCornerShape(20.dp)).background(fill)
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val long = label.length > 8
        // the picture takes what room the label leaves (a label on two lines, "Karate kick", gets a smaller one)
        Canvas(Modifier.weight(1f, fill = false).heightIn(max = size * 0.56f).aspectRatio(1f, matchHeightConstraintsFirst = true)) { picture(ink) }
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = ink, fontSize = if (long) 13.sp else 15.sp, lineHeight = if (long) 14.sp else 18.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center,
        )
    }
}

/** While a movie is being saved: how far it is, and Stop. */
@Composable
private fun SavingBox(saving: Float, size: Dp, onStop: () -> Unit) {
    val done = FilmPlans.done(saving)
    val percent = FilmPlans.percent(saving)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(size * 1.3f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Saving… $percent%", color = Kid.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(Kid.Button)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(Kid.Accent))
            }
        }
        Spacer(Modifier.width(8.dp))
        MoveButton("Stop", selected = false, size = size, onClick = onStop) { ink -> drawStop(ink) }
    }
}

// ---- the pictures ----

/** [choice]'s picture: its stick figure, and a mark that says the move (speed lines, a wave, a note, stars). */
private fun DrawScope.drawMovePicture(choice: MoveChoice, ink: Color) {
    val w = size.width
    val line = w * 0.075f
    val f = choice.picture
    if (f != null) {
        val g = f.moved(w, 0f, 0f)
        drawLine(ink.copy(alpha = 0.35f), Offset(w * 0.05f, g.ground), Offset(w * 0.95f, g.ground), line * 0.6f, StrokeCap.Round)
        if (g.outline.size >= 3) {
            val p = Path().apply {
                moveTo(g.outline[0].x, g.outline[0].y)
                for (q in g.outline.drop(1)) lineTo(q.x, q.y)
                close()
            }
            drawPath(p, Piece)
            drawPath(p, ink, style = Stroke(line * 0.7f, join = StrokeJoin.Round))
        }
        for (side in listOf(StickSide.RIGHT, StickSide.MIDDLE, StickSide.LEFT)) {
            for (l in g.lines.filter { it.side == side }) {
                val extra = l.bone.startsWith("tail") || l.bone.startsWith("wing")
                val color = when {
                    extra -> Extra
                    side == StickSide.LEFT -> Near
                    side == StickSide.RIGHT -> Far
                    else -> ink
                }
                val width = if (l.bone == PuppetSkeletons.BODY) line * 1.4f else if (extra) line * 0.7f else line
                drawLine(color, Offset(l.x1, l.y1), Offset(l.x2, l.y2), width, StrokeCap.Round)
            }
        }
        g.head?.let { (x, y, r) ->
            drawCircle(Color.White, r, Offset(x, y))
            drawCircle(ink, r, Offset(x, y), style = Stroke(line * 0.7f))
        }
    }
    val mark = Stroke(line * 0.6f, cap = StrokeCap.Round)
    when (choice.kind) {
        MoveKind.RUN -> for (i in 0..2) {
            val y = w * (0.35f + i * 0.13f)
            drawLine(ink.copy(alpha = 0.6f), Offset(w * 0.0f, y), Offset(w * 0.16f, y), line * 0.5f, StrokeCap.Round)
        }
        MoveKind.WAVE -> for (i in 0..1) {
            val r = w * (0.1f + i * 0.08f)
            drawArc(ink.copy(alpha = 0.6f), -60f, 70f, false, Offset(w * 0.78f - r, w * 0.16f - r), Size(2 * r, 2 * r), style = mark)
        }
        MoveKind.DANCE -> {
            drawCircle(ink, w * 0.05f, Offset(w * 0.1f, w * 0.3f))
            drawLine(ink, Offset(w * 0.145f, w * 0.3f), Offset(w * 0.145f, w * 0.06f), line * 0.5f, StrokeCap.Round)
            drawLine(ink, Offset(w * 0.145f, w * 0.06f), Offset(w * 0.24f, w * 0.12f), line * 0.5f, StrokeCap.Round)
        }
        MoveKind.FALL_OVER -> for ((x, y) in listOf(0.55f to 0.12f, 0.72f to 0.2f, 0.88f to 0.1f)) {
            drawStar(Color(0xFFFFC107), Offset(w * x, w * y), w * 0.06f)
        }
        else -> {}
    }
}

private fun DrawScope.drawStar(color: Color, c: Offset, r: Float) {
    val p = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians(-90.0 + i * 36.0)
        val rr = if (i % 2 == 0) r else r * 0.45f
        val x = c.x + (rr * kotlin.math.cos(a)).toFloat()
        val y = c.y + (rr * kotlin.math.sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, color)
}

/** Loop: two arrows chasing round a circle. */
private fun DrawScope.drawLoop(ink: Color) {
    val w = size.width
    val line = w * 0.09f
    val r = w * 0.32f
    val c = Offset(w / 2f, w / 2f)
    val tl = Offset(c.x - r, c.y - r)
    val box = Size(2 * r, 2 * r)
    drawArc(ink, 200f, 140f, false, tl, box, style = Stroke(line, cap = StrokeCap.Round))
    drawArc(ink, 20f, 140f, false, tl, box, style = Stroke(line, cap = StrokeCap.Round))
    fun head(angle: Double, turn: Double) {
        val a = Math.toRadians(angle)
        val tip = Offset(c.x + (r * kotlin.math.cos(a)).toFloat(), c.y + (r * kotlin.math.sin(a)).toFloat())
        for (side in listOf(-1, 1)) {
            val b = a + Math.toRadians(turn) + side * Math.toRadians(40.0)
            drawLine(ink, tip, Offset(tip.x - (w * 0.16f * kotlin.math.cos(b)).toFloat(), tip.y - (w * 0.16f * kotlin.math.sin(b)).toFloat()), line, StrokeCap.Round)
        }
    }
    head(340.0, 90.0)
    head(160.0, 90.0)
}

/** Save movie: a film camera. */
private fun DrawScope.drawFilm(ink: Color) {
    val w = size.width
    val line = w * 0.07f
    val s = Stroke(line, join = StrokeJoin.Round)
    drawRoundRect(Color(0xFFE5484D), Offset(w * 0.08f, w * 0.38f), Size(w * 0.6f, w * 0.44f), androidx.compose.ui.geometry.CornerRadius(w * 0.06f))
    drawRoundRect(ink, Offset(w * 0.08f, w * 0.38f), Size(w * 0.6f, w * 0.44f), androidx.compose.ui.geometry.CornerRadius(w * 0.06f), style = s)
    val lens = Path().apply {
        moveTo(w * 0.68f, w * 0.52f); lineTo(w * 0.94f, w * 0.4f); lineTo(w * 0.94f, w * 0.8f); lineTo(w * 0.68f, w * 0.68f); close()
    }
    drawPath(lens, Color(0xFFB8BEC8))
    drawPath(lens, ink, style = s)
    for (x in listOf(0.24f, 0.52f)) {
        drawCircle(Color.White, w * 0.13f, Offset(w * x, w * 0.22f))
        drawCircle(ink, w * 0.13f, Offset(w * x, w * 0.22f), style = s)
    }
}

/** Stop: a square. */
private fun DrawScope.drawStop(ink: Color) {
    val w = size.width
    drawRoundRect(Color(0xFFE5484D), Offset(w * 0.22f, w * 0.22f), Size(w * 0.56f, w * 0.56f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f))
    drawRoundRect(ink, Offset(w * 0.22f, w * 0.22f), Size(w * 0.56f, w * 0.56f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = Stroke(w * 0.07f))
}
