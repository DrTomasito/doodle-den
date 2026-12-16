package io.github.drtomasito.doodleden

import kotlin.math.abs

// Milestone 9, a flip book from paper: its plain rules, with no engine and no screen. What a scan
// is for (asked before the scanner opens), how many pages one flip book takes, the canvas the
// pages go on and where each goes on it (all in the same place, so the movie doesn't jump), the
// new flip book's frames made from the pages ([PaperFlipSetup], through [FrameSteps]: the engine's
// session in KidScan, a fake in the tests), and what the screens say.

/** What a scan is for: asked before the scanner opens, as the scanner is told how many pages it may take. */
enum class ScanKind {
    /** One drawing: Just my lines or Keep my colors, chosen on the preview (Milestones 4 and 5). */
    ONE_DRAWING,

    /** Flip book pages: up to [PaperFlipBook.MOST_PAGES], each page a frame, in the order scanned. */
    FLIP_BOOK,
}

internal object PaperFlipBook {
    /** The most pages one flip book from paper takes. */
    const val MOST_PAGES = 12

    /** A page whose width over height is within this share of the first page's goes exactly where the first went. */
    const val SAME_SHAPE = 0.15f

    /** The long side of a page's picture on the pages screen, at most (pixels). */
    const val THUMB_SIDE = 360

    /** How many more pages a flip book of [have] pages takes. */
    fun roomFor(have: Int): Int = (MOST_PAGES - have.coerceAtLeast(0)).coerceAtLeast(0)

    /** The scanner's page limit with [have] pages already (at least one: the scanner wants one). */
    fun scannerLimit(have: Int): Int = roomFor(have).coerceAtLeast(1)

    /** Of [incoming] pages, those a flip book of [have] pages takes: the first ones, as many as there is room for. */
    fun <T> take(have: Int, incoming: List<T>): List<T> = incoming.take(roomFor(have))

    /** The canvas for a flip book whose first page is [width] × [height]: the screen's size, lying down or standing up as the page does (as a scanned drawing's). */
    fun canvasFor(width: Int, height: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> =
        PaperToLines.canvasFor(width, height, screenWidth, screenHeight)

    /**
     * Where a page [width] × [height] goes on the canvas [canvasWidth] × [canvasHeight], the first
     * page having gone at [first] (null: this is the first, fitted in the middle). A page about the
     * first's shape goes exactly where the first went, stretched a little if need be, so pages
     * cropped a little differently by the scanner don't jump about as the flip book plays; a page
     * of another shape (turned the other way, say) is fitted into the canvas, in its middle.
     */
    fun place(width: Int, height: Int, first: Placement?, canvasWidth: Int, canvasHeight: Int): Placement {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (first == null || first.width <= 0f || first.height <= 0f) return PaperToLines.fit(w, h, canvasWidth, canvasHeight)
        val shape = w / h.toFloat()
        val firstShape = first.width / first.height
        if (abs(shape / firstShape - 1f) <= SAME_SHAPE) return first
        return PaperToLines.fit(w, h, canvasWidth, canvasHeight)
    }

    /** The size of a page's picture on the pages screen, for a canvas [width] × [height]. */
    fun thumbSize(width: Int, height: Int): Pair<Int, Int> = PaperToLines.sizeWithin(width, height, THUMB_SIDE)

    /** While pages are cleaned: page [page] (from 1) of [of]. */
    fun cleaningLabel(page: Int, of: Int): String = "Getting page $page of $of ready…"

    /** How many pages there are: "1 page", "5 pages". */
    fun pagesLabel(count: Int): String = if (count == 1) "1 page" else "$count pages"

    /** What is said of pages that couldn't be used: none, or "1 page didn't work." */
    fun failedNote(failed: Int): String? = when {
        failed <= 0 -> null
        failed == 1 -> "1 page didn't work."
        else -> "$failed pages didn't work."
    }

    /** What is said when more pages came than the flip book takes. */
    const val FULL_NOTE = "A flip book takes $MOST_PAGES pages."

    /** The note on the pages screen for the last pages read: [failed] that didn't work, [over] more than there was room for. */
    fun note(failed: Int, over: Int): String? {
        val parts = listOfNotNull(failedNote(failed), if (over > 0) FULL_NOTE else null)
        return if (parts.isEmpty()) null else parts.joinToString(" ")
    }

    /** What is said as the flip book opens with [frames] of [pages] pages (some didn't fit or couldn't be read); null if all are there. */
    fun madeNote(frames: Int, pages: Int): String? = if (frames >= pages) null else "Only ${pagesLabel(frames)} fit in the flip book."

    /** The width over height of a flip book's canvas [width] × [height], kept sensible for the pages' cards (3:2 if not known). */
    fun ratio(width: Int, height: Int): Float = if (width > 0 && height > 0) (width / height.toFloat()).coerceIn(0.4f, 2.5f) else 1.5f

    /** How many page cards go on one row of [width] dp, each at least [least] dp wide (and 1 to 4). */
    fun columns(width: Float, least: Float): Int = (width / least.coerceAtLeast(1f)).toInt().coerceIn(1, 4)

}

/** A page put in as a frame: made (its layer's id), no room for another layer, or its picture couldn't be read. */
internal sealed interface FrameAdded {
    data class Made(val id: ULong) : FrameAdded

    data object NoRoom : FrameAdded

    data object Unreadable : FrameAdded
}

/** The calls the flip book's setup makes on the new drawing (the engine's session's). */
internal interface FrameSteps {
    /** The layers' ids, bottom first. */
    fun ids(): List<ULong>

    /** [id] made the current layer. */
    fun select(id: ULong)

    /** Page [page]'s picture (from 0) as a new layer above the current one, made current (it may take a moment). */
    suspend fun addFrame(page: Int): FrameAdded

    /** The drawing made a flip book (Animation Assist on, with a new flip book's settings): each layer a frame. */
    fun flipBookOn()
}

internal object PaperFlipSetup {
    /** How the frames came out: how many there are, how many pages couldn't be read, and whether the drawing was full. */
    data class Made(val frames: Int, val unreadable: Int, val full: Boolean)

    /**
     * The new drawing (one layer: the first page) made a flip book of [pages] pages, each page
     * after the first a new frame above the one before, in order; then made a flip book, the first
     * frame current. A page that can't be read is left out; once there is no room, the rest are.
     * Null if the drawing wasn't one layer (left as it is). Its canvas is not made yet, so none of
     * it is an undo step.
     */
    suspend fun run(pages: Int, steps: FrameSteps): Made? {
        val start = steps.ids()
        if (start.size != 1) return null
        val first = start.first()
        steps.select(first)
        var frames = 1
        var unreadable = 0
        var full = false
        for (p in 1 until pages) {
            when (steps.addFrame(p)) {
                is FrameAdded.Made -> frames++
                FrameAdded.Unreadable -> unreadable++
                FrameAdded.NoRoom -> {
                    full = true
                    break
                }
            }
        }
        steps.flipBookOn()
        steps.select(first)
        return Made(frames, unreadable, full)
    }
}
