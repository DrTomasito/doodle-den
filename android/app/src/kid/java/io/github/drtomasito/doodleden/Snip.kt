package io.github.drtomasito.doodleden

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.canvas.samsungPenAction

// Milestone 14, Snip: on a coloring picture's Outline he chooses Snip (the scissors) and swipes
// the pen over the leftover bit of a line where it crosses or overshoots another, and that bit
// goes, exactly back to where it meets the other line, as one undo step. The working-out is the
// engine's (CanvasSession.snip); the rules are in ColoringRules (snipOffered, snipOn, snipSaid),
// the call in KidColoring (the Snip section), and the button in ColoringPanel. This file catches
// the pen's swipe before the canvas draws it, shows it as it goes, and draws the button's picture.

/**
 * One pen swipe while Snip is at work, as plain logic: its points (the canvas view's pixels), from
 * the pen touching down to lifting. Only the pen's: a finger's touch is left to the canvas (it
 * moves and zooms the picture).
 */
class SnipGesture {
    private val points = ArrayList<Float>()

    /** A swipe is going on (the pen down, Snip at work as it touched). */
    var active = false
        private set

    /** The swipe so far, x then y for each point. */
    val sofar: List<Float> get() = points.toList()

    /** A touch down at ([x], [y]): taken if it is the [pen]'s while Snip is at work ([on]). Whether it was. */
    fun down(pen: Boolean, on: Boolean, x: Float, y: Float): Boolean {
        points.clear()
        active = pen && on
        if (active) add(x, y)
        return active
    }

    /** The pen moved on to ([x], [y]). */
    fun move(x: Float, y: Float) {
        if (active) add(x, y)
    }

    /** The pen lifted at ([x], [y]): the swipe's points (one point for a tap), or none if no swipe was going on. */
    fun up(x: Float, y: Float): List<Float>? {
        if (!active) return null
        add(x, y)
        active = false
        return points.toList()
    }

    /** The touch was called off (the system took it): nothing snipped. */
    fun cancel() {
        active = false
        points.clear()
    }

    /** A point added, unless it is within [MIN_STEP] pixels of the one before (a tap that drifts a little is one point). */
    private fun add(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        val n = points.size
        if (n >= 2 && kotlin.math.hypot(x - points[n - 2], y - points[n - 1]) < MIN_STEP) return
        points += x
        points += y
    }

    companion object {
        /** Points closer than this (pixels) to the one before are left out. */
        const val MIN_STEP = 1.5f

        /** Whether a pointer of [toolType] is the pen (its tip, or an eraser end). */
        fun isPen(toolType: Int): Boolean = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
    }
}

/**
 * The canvas view's touches while Snip is at work ([on]): the pen's swipe is taken here (the canvas
 * draws nothing) and handed to [done] as it lifts; fingers go on to the canvas as ever. A pen
 * touching down while a finger rests on the glass takes over from it. [trail]: the swipe so far
 * (window pixels, x then y), empty once it ends.
 */
@SuppressLint("ClickableViewAccessibility")
internal class SnipTouch(
    private val on: () -> Boolean,
    private val trail: (List<Float>) -> Unit,
    private val done: (List<Float>) -> Unit,
) : View.OnTouchListener {
    private val gesture = SnipGesture()

    /** The pen's pointer in the swipe going on. */
    private var penId = -1

    /** Where the view is in the window, as the swipe began. */
    private val at = IntArray(2)

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        // (a Samsung pen with its button held says its own actions)
        val what = samsungPenAction(e.actionMasked) ?: e.actionMasked
        when (what) {
            MotionEvent.ACTION_DOWN -> {
                penId = e.getPointerId(0)
                v.getLocationInWindow(at)
                if (!gesture.down(SnipGesture.isPen(e.getToolType(0)), on(), e.x, e.y)) return false
                shown()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (gesture.active) return true
                val i = e.actionIndex
                if (!on() || !SnipGesture.isPen(e.getToolType(i))) return false
                // the pen came down beside a resting finger: the canvas lets go of the touch, and the pen snips
                penId = e.getPointerId(i)
                v.getLocationInWindow(at)
                val cancel = MotionEvent.obtain(e).apply { setAction(MotionEvent.ACTION_CANCEL) }
                v.onTouchEvent(cancel)
                cancel.recycle()
                gesture.down(pen = true, on = true, e.getX(i), e.getY(i))
                shown()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gesture.active) return false
                val i = e.findPointerIndex(penId)
                if (i < 0) return true
                for (h in 0 until e.historySize) gesture.move(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                gesture.move(e.getX(i), e.getY(i))
                shown()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (!gesture.active) return false
                if (e.getPointerId(e.actionIndex) == penId) finish(e.getX(e.actionIndex), e.getY(e.actionIndex))
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!gesture.active) return false
                val i = e.findPointerIndex(penId).coerceAtLeast(0)
                finish(e.getX(i), e.getY(i))
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!gesture.active) return false
                gesture.cancel()
                trail(emptyList())
                return true
            }
            else -> return gesture.active
        }
    }

    private fun finish(x: Float, y: Float) {
        val points = gesture.up(x, y) ?: return
        trail(emptyList())
        done(points)
    }

    /** The swipe so far shown, in window pixels. */
    private fun shown() {
        val dx = at[0].toFloat()
        val dy = at[1].toFloat()
        trail(gesture.sofar.mapIndexed { i, v -> if (i % 2 == 0) v + dx else v + dy })
    }
}

/**
 * The swipe going on, shown over the canvas as a dotted line ([trail]: window pixels, x then y;
 * nothing when empty). Read as it is drawn, so a pen's move redraws the line and nothing else.
 */
@Composable
internal fun SnipTrail(trail: () -> List<Float>) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }) {
        val points = trail()
        if (points.size < 2) return@Canvas
        val path = Path()
        for (i in 0 until points.size / 2) {
            val p = Offset(points[2 * i] - origin.x, points[2 * i + 1] - origin.y)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        if (points.size == 2) {
            drawCircle(SnipRed, 6.dp.toPx(), Offset(points[0] - origin.x, points[1] - origin.y))
            return@Canvas
        }
        drawPath(path, Color.White.copy(alpha = 0.8f), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(
            path,
            SnipRed,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx()))),
        )
    }
}

/** The swipe's colour: a clear red, seen on the lines and the paper alike. */
private val SnipRed = Color(0xFFE03131)

/** Snip: a pair of open scissors, their handles in the paint colour. */
internal fun DrawScope.drawScissors(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val line = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
    // the blades, crossing at the pivot
    val pivot = Offset(w * 0.50f, h * 0.52f)
    drawLine(ink, Offset(w * 0.30f, h * 0.84f), Offset(w * 0.90f, h * 0.14f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    drawLine(ink, Offset(w * 0.70f, h * 0.84f), Offset(w * 0.10f, h * 0.14f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    drawCircle(ink, w * 0.05f, pivot)
    // the handles
    drawCircle(paint, w * 0.13f, Offset(w * 0.24f, h * 0.84f))
    drawCircle(ink, w * 0.13f, Offset(w * 0.24f, h * 0.84f), style = line)
    drawCircle(paint, w * 0.13f, Offset(w * 0.76f, h * 0.84f))
    drawCircle(ink, w * 0.13f, Offset(w * 0.76f, h * 0.84f), style = line)
}
