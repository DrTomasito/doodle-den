package io.github.drtomasito.doodleden

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Milestone 11, comic pages: the rules of a comic page, as plain logic (no engine, no Android), so
// they can be tested on their own. KidComic applies them to the engine; ComicScreens shows them.
//
// A comic page is a drawing with two layers, bottom to top: Drawing, where he draws, and Panels,
// the panels' black borders and the white gutter between them, locked, and the reference layer,
// so Stay inside keeps each stroke in the panel it starts in. The panels are made in code as a
// picture the canvas's size, which opens as a new drawing (as a scan does); its layers are made
// before the drawing screen shows, so none of it is an undo step. One comic page is one drawing
// (a later milestone can make a comic of several, and a PDF of them).

/** A point on the page, in canvas pixels. */
data class ComicPoint(val x: Float, val y: Float)

/** A box on the page, in canvas pixels (or in shares of the page, 0..1). */
data class ComicRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(p: ComicPoint): Boolean = p.x >= left && p.x <= right && p.y >= top && p.y <= bottom

    /** Smaller by [d] on every side. */
    fun inset(d: Float): ComicRect = ComicRect(left + d, top + d, right - d, bottom - d)

    /** How far [p] is from the box (0 inside it). */
    fun distanceTo(p: ComicPoint): Float {
        val dx = max(0f, max(left - p.x, p.x - right))
        val dy = max(0f, max(top - p.y, p.y - bottom))
        return hypot(dx, dy)
    }
}

/** The panel layouts offered, as big picture tiles (their labels are short, under the picture). */
enum class ComicLayout(val label: String) {
    ONE("1 big"),
    TWO("2"),
    THREE("3 strips"),
    FOUR("4"),
    BIG_TOP("Big + 2"),
    SIX("6"),
}

/** The layouts, the page and its picture. */
object ComicPages {
    /** The layer he draws on, under the panels. */
    const val DRAWING_LAYER = "Drawing"

    /** The panels' layer: on top, locked, the reference layer. */
    const val PANELS_LAYER = "Panels"

    /** Round the page, as a share of its shorter side. */
    const val MARGIN = 0.035f

    /** Between two panels, as a share of the page's shorter side. */
    const val GUTTER = 0.028f

    /** A panel's black border, as a share of the page's shorter side. */
    const val BORDER = 0.0055f

    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF1E1E1E.toInt()
    const val CLEAR = 0

    /**
     * [layout]'s panels as shares of the page (0..1, before the margin and gutters), on a [wide]
     * page (lying down) or a tall one. Two and three panels follow the page's long side: side by
     * side on a wide page, one above the other on a tall one.
     */
    fun unitPanels(layout: ComicLayout, wide: Boolean): List<ComicRect> = when (layout) {
        ComicLayout.ONE -> listOf(ComicRect(0f, 0f, 1f, 1f))
        ComicLayout.TWO -> if (wide) grid(listOf(1f to 2)) else grid(listOf(1f to 1, 1f to 1))
        ComicLayout.THREE -> if (wide) grid(listOf(1f to 3)) else grid(listOf(1f to 1, 1f to 1, 1f to 1))
        ComicLayout.FOUR -> grid(listOf(1f to 2, 1f to 2))
        ComicLayout.BIG_TOP -> grid(listOf(1.15f to 1, 1f to 2))
        ComicLayout.SIX -> if (wide) grid(listOf(1f to 3, 1f to 3)) else grid(listOf(1f to 2, 1f to 2, 1f to 2))
    }

    /** Rows of equal panels: each row (its height, as a weight, and how many panels across) top to bottom. */
    private fun grid(rows: List<Pair<Float, Int>>): List<ComicRect> {
        val total = rows.sumOf { it.first.toDouble() }.toFloat()
        val out = ArrayList<ComicRect>()
        var top = 0f
        for ((i, row) in rows.withIndex()) {
            val bottom = if (i == rows.lastIndex) 1f else top + row.first / total
            for (c in 0 until row.second) {
                out += ComicRect(c.toFloat() / row.second, top, if (c == row.second - 1) 1f else (c + 1).toFloat() / row.second, bottom)
            }
            top = bottom
        }
        return out
    }

    /** Whether a page [width] × [height] lies down (a square one counts as wide). */
    fun isWide(width: Int, height: Int): Boolean = width >= height

    /** The panels on a page [width] × [height] pixels, in canvas pixels: inside the margin, apart by the gutter. */
    fun panels(layout: ComicLayout, width: Int, height: Int): List<ComicRect> {
        val short = min(width, height).toFloat()
        val m = short * MARGIN
        val half = short * GUTTER / 2f
        val w = width - 2 * m
        val h = height - 2 * m
        return unitPanels(layout, isWide(width, height)).map { u ->
            ComicRect(
                left = m + u.left * w + if (u.left > 0f) half else 0f,
                top = m + u.top * h + if (u.top > 0f) half else 0f,
                right = m + u.right * w - if (u.right < 1f) half else 0f,
                bottom = m + u.bottom * h - if (u.bottom < 1f) half else 0f,
            )
        }
    }

    /** How thick a panel's border is on a page [width] × [height], in pixels (at least 3). */
    fun border(width: Int, height: Int): Int = max(3, (min(width, height) * BORDER).toInt())

    /**
     * The Panels layer's picture for [layout] on a page [width] × [height] (0xAARRGGBB, row by
     * row): white round the panels and between them, each panel's border black (inside its box),
     * and each panel clear, so what he draws under it shows.
     */
    fun picture(layout: ComicLayout, width: Int, height: Int): IntArray {
        val out = IntArray(width * height) { WHITE }
        val b = border(width, height)
        for (r in panels(layout, width, height)) {
            val l = r.left.toInt().coerceIn(0, width)
            val t = r.top.toInt().coerceIn(0, height)
            val rt = r.right.toInt().coerceIn(0, width)
            val bt = r.bottom.toInt().coerceIn(0, height)
            for (y in t until bt) {
                val edgeRow = y < t + b || y >= bt - b
                val row = y * width
                for (x in l until rt) {
                    out[row + x] = if (edgeRow || x < l + b || x >= rt - b) BLACK else CLEAR
                }
            }
        }
        return out
    }
}

/**
 * The calls making a comic page's layers (the session's in KidComic, a fake in the tests). The
 * same as a scan's ([LayerSteps]).
 */
internal object ComicSetup {
    /**
     * The new drawing's one layer (the panels' picture) made into a comic page: it goes to the top
     * as Panels, the reference layer, locked; a new layer under it, Drawing, is current. False if
     * the drawing wasn't one layer (left as it is). Throws if a layer can't be made.
     */
    fun run(steps: LayerSteps): Boolean {
        val start = steps.ids()
        if (start.size != 1) return false
        val panels = start.first()
        steps.select(panels)
        val drawing = steps.add()
        if (drawing == 0uL) error("no room for another layer")
        // the panels to the top (from the bottom, without them: Drawing, then the panels)
        steps.move(panels, 1u)
        steps.rename(drawing, ComicPages.DRAWING_LAYER)
        steps.rename(panels, ComicPages.PANELS_LAYER)
        steps.reference(panels, true)
        steps.lock(panels, true)
        steps.select(drawing)
        return true
    }
}

/** What makes a drawing a comic page, and how its Undo and Redo go. */
object ComicRules {
    /**
     * Whether [layers] (the engine's list) are a comic page's: one of them a plain layer named
     * Panels (any case, spaces round it ignored) that is the reference layer.
     */
    fun isComic(layers: List<LayerFacts>): Boolean =
        layers.any { it.plain && it.reference && it.name.trim().equals(ComicPages.PANELS_LAYER, ignoreCase = true) }

    /** The step a bubble's picture is put in with (a new layer, merged down next). */
    const val BUBBLE_IN_STEP = "Imported Image"

    /** The step a bubble is merged into the Drawing layer with. */
    const val BUBBLE_MERGE_STEP = "merge down"

    /** After [step] was undone: whether Undo takes one more (the bubble's own picture, under its merge). */
    fun undoGoesOn(step: String?): Boolean = step != null && step.trim().equals(BUBBLE_MERGE_STEP, ignoreCase = true)

    /** After [step] was redone: whether Redo takes one more (the bubble's merge, after its picture). */
    fun redoGoesOn(step: String?): Boolean = step != null && step.trim().equals(BUBBLE_IN_STEP, ignoreCase = true)

    /** Whether a step redone after a bubble's picture is its merge (else it is taken back again). */
    fun isBubbleMerge(step: String?): Boolean = undoGoesOn(step)

    /** Said when a bubble is put down off the page. */
    const val TAP_ON_PAGE = "Tap on your comic page"

    const val BUBBLE_FAILED = "Oops, the bubble didn't work. Try again."
    const val PAGE_FAILED = "Oops, the comic page didn't work. Try again."
}

// ---- speech bubbles ----

/** The bubbles offered: speech, thought and shout. */
enum class BubbleKind(val label: String) {
    SPEECH("Talk"),
    THOUGHT("Think"),
    SHOUT("Shout"),
}

/** How big a bubble is: its width as a share of the page's shorter side (smaller if its panel is). */
enum class BubbleSize(val label: String, val share: Float) {
    SMALL("Small", 0.24f),
    MEDIUM("Medium", 0.32f),
    BIG("Big", 0.42f),
}

/** Where a bubble goes: its body (the oval), and its tail's tip (below it). */
data class BubblePlace(val kind: BubbleKind, val body: ComicRect, val tail: ComicPoint, val edge: Float)

/** A bubble's outline: shapes joined into one (filled white, its edge black), and shapes apart (a thought's little circles). */
data class BubbleShape(val joined: List<List<ComicPoint>>, val apart: List<List<ComicPoint>>) {
    val points: List<ComicPoint> get() = joined.flatten() + apart.flatten()
}

object Bubbles {
    /** A bubble's height over its width. */
    const val TALL = 0.62f

    /** Its tail's length over its body's height. */
    const val TAIL = 0.42f

    /** Its black edge, as a share of the page's shorter side. */
    const val EDGE = 0.0045f

    /** The panel a bubble put down at [at] goes in: the one it is in, else the nearest; none if there are none. */
    fun panelFor(at: ComicPoint, panels: List<ComicRect>): ComicRect? =
        panels.firstOrNull { it.contains(at) } ?: panels.minByOrNull { it.distanceTo(at) }

    /**
     * Where a [kind] bubble of [size] put down at [at] goes on a page [width] × [height] with
     * [panels]: centred on [at] as near as it can be, kept inside its panel (its tail too), and
     * made smaller if the panel is too small for it. Its tail points down, leaning to the panel's
     * middle. None if the page has no panels.
     */
    fun place(kind: BubbleKind, size: BubbleSize, at: ComicPoint, panels: List<ComicRect>, width: Int, height: Int): BubblePlace? {
        val short = min(width, height).toFloat()
        val panel = panelFor(at, panels) ?: return null
        val edge = max(3f, short * EDGE)
        val room = panel.inset(ComicPages.border(width, height) + edge * 2 + short * 0.008f)
        if (room.width <= 4f || room.height <= 4f) return null
        var w = short * size.share
        var h = w * TALL
        var tail = h * TAIL
        val f = min(1f, min(room.width / w, room.height / (h + tail)))
        w *= f
        h *= f
        tail *= f
        val cx = keepWithin(at.x, room.left + w / 2f, room.right - w / 2f)
        val cy = keepWithin(at.y, room.top + h / 2f, room.bottom - tail - h / 2f)
        val lean = if (cx <= panel.centerX) 1f else -1f
        val body = ComicRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        return BubblePlace(kind, body, ComicPoint(cx + lean * 0.24f * w, body.bottom + tail), edge)
    }

    /** [v] kept between [low] and [high]; halfway between them if rounding left no room ([low] past [high]). */
    internal fun keepWithin(v: Float, low: Float, high: Float): Float = if (low > high) (low + high) / 2f else v.coerceIn(low, high)

    /** [p]'s outline (all inside its body and down to its tail's tip). */
    fun shape(p: BubblePlace): BubbleShape = when (p.kind) {
        BubbleKind.SPEECH -> BubbleShape(listOf(oval(p.body), tail(p, 0.30f, 0.04f, 0.26f)), emptyList())
        BubbleKind.THOUGHT -> thought(p)
        BubbleKind.SHOUT -> BubbleShape(listOf(spiky(p.body), tail(p, 0.22f, 0.04f, 0.24f)), emptyList())
    }

    /** Which way the tail leans: 1 to the right, -1 to the left. */
    private fun lean(p: BubblePlace): Float = if (p.tail.x >= p.body.centerX) 1f else -1f

    /**
     * The tail: a triangle from two points inside the body (at [down] of its height below its
     * middle, [near] and [far] of its width out the way it leans) to the tip.
     */
    private fun tail(p: BubblePlace, down: Float, near: Float, far: Float): List<ComicPoint> {
        val b = p.body
        val s = lean(p)
        val y = b.centerY + down * b.height
        return listOf(ComicPoint(b.centerX + s * near * b.width, y), ComicPoint(b.centerX + s * far * b.width, y), p.tail)
    }

    /** An oval filling [r], as [n] points. */
    fun oval(r: ComicRect, n: Int = 96): List<ComicPoint> = List(n) { i ->
        val a = 2.0 * PI * i / n
        ComicPoint(r.centerX + (r.width / 2f) * cos(a).toFloat(), r.centerY + (r.height / 2f) * sin(a).toFloat())
    }

    /** A circle round [c] of radius [radius]. */
    private fun circle(c: ComicPoint, radius: Float, n: Int = 40): List<ComicPoint> =
        oval(ComicRect(c.x - radius, c.y - radius, c.x + radius, c.y + radius), n)

    /** A cloud: an oval with round bumps all round it, and three little circles going down to the tip. */
    private fun thought(p: BubblePlace): BubbleShape {
        val b = p.body
        val bump = min(b.width, b.height) * 0.17f
        val core = ComicRect(b.left + bump, b.top + bump, b.right - bump, b.bottom - bump)
        val joined = ArrayList<List<ComicPoint>>()
        joined += oval(core)
        val count = 11
        for (i in 0 until count) {
            val a = 2.0 * PI * i / count - PI / 2
            val c = ComicPoint(core.centerX + (core.width / 2f) * cos(a).toFloat(), core.centerY + (core.height / 2f) * sin(a).toFloat())
            joined += circle(c, bump * 0.98f)
        }
        // the little circles: from just under the cloud to the tip
        val from = ComicPoint(b.centerX + lean(p) * 0.16f * b.width, b.bottom)
        val length = p.tail.y - from.y
        val apart = listOf(0.26f to 0.22f, 0.60f to 0.16f, 0.90f to 0.10f).map { (t, r) ->
            val radius = length * r
            circle(ComicPoint(from.x + (p.tail.x - from.x) * t, from.y + length * t), radius)
        }
        return BubbleShape(joined, apart)
    }

    /** A shout: spikes all round an oval filling [r], some longer than others. */
    private fun spiky(r: ComicRect): List<ComicPoint> {
        val spikes = 14
        return List(spikes * 2) { i ->
            val a = 2.0 * PI * i / (spikes * 2) + PI / (spikes * 2)
            val f = when {
                i % 2 == 1 -> 0.74f
                i % 4 == 0 -> 1f
                else -> 0.9f
            }
            ComicPoint(r.centerX + (r.width / 2f) * f * cos(a).toFloat(), r.centerY + (r.height / 2f) * f * sin(a).toFloat())
        }
    }

    /** The box round [shape]'s points, [edge] wider on every side (what its picture covers). */
    fun bounds(shape: BubbleShape, edge: Float): ComicRect {
        val pts = shape.points
        return ComicRect(pts.minOf { it.x } - edge, pts.minOf { it.y } - edge, pts.maxOf { it.x } + edge, pts.maxOf { it.y } + edge)
    }
}
