package io.github.drtomasito.doodleden

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.artcraftandroid.procraft.canvas.penLean

// M13: the game's own strokes, caught as the pen draws them. The engine's canvas view is wrapped in
// a frame that sees every touch after the canvas has taken it (so nothing about drawing changes),
// keeps the pen's points in canvas pixels, and hands the stroke on as it lifts. While it isn't
// this tablet's turn the frame takes the touches itself, so nothing is drawn.

/** The view as the engine gives it (`viewMatrix`): canvas (x, y) shows at window (a·x + c·y + e, b·x + d·y + f). Both ways, plain sums. */
data class ViewMap(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
    /** A canvas point's place in the window. */
    fun toWindow(x: Float, y: Float): Pair<Float, Float> = (a * x + c * y + e) to (b * x + d * y + f)

    /** A window point's place on the canvas (null if the view is flat, which it never is once shown). */
    fun toCanvas(x: Float, y: Float): Pair<Float, Float>? {
        val det = a * d - b * c
        if (det == 0f || !det.isFinite()) return null
        val dx = x - e
        val dy = y - f
        return (d * dx - c * dy) / det to (-b * dx + a * dy) / det
    }

    companion object {
        fun of(m: List<Float>?): ViewMap? = m?.takeIf { it.size >= 6 }?.let { ViewMap(it[0], it[1], it[2], it[3], it[4], it[5]) }
    }
}

/** A pen point as the window had it: window pixels, pressure, lean, its direction, the event clock (ms). */
data class WindowSample(val x: Float, val y: Float, val pressure: Float, val tilt: Float, val orientation: Float, val timeMs: Long)

/**
 * One pointer's stroke followed from down to up: the first pointer of a touch, or a pen landing
 * after a finger or palm did (the pen's stroke is the one the canvas draws). Its points in canvas
 * pixels, times from its first. Plain, tested.
 */
class StrokeRecorder {
    /** A stroke as it lifted: a pen's (else a finger's), erasing or not, its points. */
    data class Raw(val pen: Boolean, val erase: Boolean, val points: List<GamePoint>)

    private var tracking: Int? = null
    private var pen = false
    private var erase = false
    private var start = 0L
    private val points = ArrayList<GamePoint>()

    val following: Boolean get() = tracking != null

    fun down(id: Int, isPen: Boolean, erasing: Boolean, samples: List<WindowSample>, map: ViewMap?) {
        // a second finger leaves the stroke followed; a pen after a finger (or palm) is followed in its place
        if (tracking != null && (pen || !isPen)) return
        tracking = id
        pen = isPen
        erase = erasing
        points.clear()
        start = samples.firstOrNull()?.timeMs ?: 0L
        add(samples, map)
    }

    fun move(id: Int, samples: List<WindowSample>, map: ViewMap?, erasing: Boolean = false) {
        if (id != tracking) return
        if (erasing) erase = true
        add(samples, map)
    }

    /** [id] lifted: its stroke, if it is the one followed. */
    fun up(id: Int, samples: List<WindowSample>, map: ViewMap?): Raw? {
        if (id != tracking) return null
        add(samples, map)
        val raw = Raw(pen, erase, points.toList())
        reset()
        return raw
    }

    /** [id] taken back (by the system, or a palm): nothing of it is a stroke. */
    fun cancel(id: Int) {
        if (id == tracking) reset()
    }

    fun cancelAll() = reset()

    private fun reset() {
        tracking = null
        points.clear()
    }

    private fun add(samples: List<WindowSample>, map: ViewMap?) {
        val m = map ?: return
        for (s in samples) {
            val (x, y) = m.toCanvas(s.x, s.y) ?: continue
            val t = (s.timeMs - start).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            // (never back in time: the replay keeps its order)
            val after = maxOf(t, points.lastOrNull()?.t ?: 0)
            points += GamePoint(x, y, s.pressure.coerceIn(0f, 1f), s.tilt, s.orientation, after)
        }
    }
}

/** What the frame around the game's canvas asks of the game. */
interface GameTouches {
    /** Whether a touch starting now goes to the canvas (this tablet's turn, a dot left, nothing replaying). */
    fun takesTouch(): Boolean

    /** A touch is about to reach the canvas (before it does). */
    fun touchStarting()

    /** The view now, as the engine gives it. */
    fun viewMap(): ViewMap?

    /** The eraser is the tool now. */
    fun erasing(): Boolean

    /** A stroke lifted (it may have drawn nothing: a pinch, a tap on nothing). */
    fun lifted(raw: StrokeRecorder.Raw)
}

/** The engine's canvas view, wrapped: every touch reaches it as before while [touches] lets it; each stroke is caught as it goes. */
@SuppressLint("ViewConstructor")
class GameTouchFrame(context: Context, canvas: View, private val touches: GameTouches) : FrameLayout(context) {
    private val recorder = StrokeRecorder()

    /** This touch (down to the last up) goes to the canvas. */
    private var passing = false

    init {
        addView(canvas, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            passing = touches.takesTouch()
            recorder.cancelAll()
            if (passing) touches.touchStarting()
        }
        if (!passing) return true
        val handled = super.dispatchTouchEvent(e)
        runCatching { follow(e) }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) passing = false
        return handled
    }

    private fun follow(e: MotionEvent) {
        val map = touches.viewMap()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                recorder.down(e.getPointerId(i), isPen(e, i), erasing(e, i), samples(e, i), map)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) recorder.move(e.getPointerId(i), samples(e, i), map, erasing = buttonErases(e))
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (e.flags and MotionEvent.FLAG_CANCELED != 0) {
                    recorder.cancel(id)
                } else {
                    recorder.up(id, samples(e, i), map)?.let(touches::lifted)
                }
            }
            MotionEvent.ACTION_CANCEL -> recorder.cancelAll()
        }
    }

    private fun isPen(e: MotionEvent, i: Int): Boolean {
        val type = e.getToolType(i)
        return type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun erasing(e: MotionEvent, i: Int): Boolean =
        e.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER || buttonErases(e) || touches.erasing()

    /** The pen's side button held: it erases while it is (the kid edition's setting). */
    private fun buttonErases(e: MotionEvent): Boolean =
        e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY) != 0

    private fun samples(e: MotionEvent, i: Int): List<WindowSample> {
        val out = ArrayList<WindowSample>(e.historySize + 1)
        for (h in 0 until e.historySize) {
            val orientation = e.getHistoricalOrientation(i, h)
            out += WindowSample(
                e.getHistoricalX(i, h),
                e.getHistoricalY(i, h),
                e.getHistoricalPressure(i, h),
                penLean(e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i, h), orientation),
                orientation,
                e.getHistoricalEventTime(h),
            )
        }
        val orientation = e.getOrientation(i)
        out += WindowSample(e.getX(i), e.getY(i), e.getPressure(i), penLean(e.getAxisValue(MotionEvent.AXIS_TILT, i), orientation), orientation, e.eventTime)
        return out
    }
}
