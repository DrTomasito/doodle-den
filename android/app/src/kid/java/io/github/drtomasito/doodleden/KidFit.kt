package io.github.drtomasito.doodleden

// Where the canvas fits on the drawing screen: in the free area between the bars (the top bar,
// the brush rail on the left, the colour tray below), as pixels kept clear from each edge of the
// canvas's view. Plain numbers, so the sums can be tested without a screen.

/** A box on the screen, in pixels from the canvas view's top-left corner. */
data class ScreenBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** How far fitting keeps the canvas from each edge of its view, in pixels. */
data class FitInsets(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        val NONE = FitInsets(0f, 0f, 0f, 0f)
    }
}

object KidFit {
    /** The least share of the view's width or height left for the canvas: past it, that way the bars are drawn over (a tiny window). */
    const val LEAST_SHARE = 0.3f

    /**
     * What to keep clear in a view [width] × [height]: below the [top] bar, right of the [left]
     * rail, above the [bottom] tray, left of a [right] bar (each none when hidden), and [margin] more from each, and
     * from the edges. Where the bars would leave less than [LEAST_SHARE] of the view across or
     * down, only the margins are kept that way.
     */
    fun insets(width: Float, height: Float, top: ScreenBox?, left: ScreenBox?, bottom: ScreenBox?, margin: Float, right: ScreenBox? = null): FitInsets {
        if (width <= 0f || height <= 0f) return FitInsets.NONE
        val m = margin.coerceAtLeast(0f)
        var l = maxOf(m, (left?.right ?: 0f) + m)
        var t = maxOf(m, (top?.bottom ?: 0f) + m)
        var r = maxOf(m, width - (right?.left ?: width) + m) // M2: a coloring picture's bar on the right
        var b = maxOf(m, height - (bottom?.top ?: height) + m)
        if (width - l - r < width * LEAST_SHARE) {
            l = m.coerceAtMost(width / 4f)
            r = l
        }
        if (height - t - b < height * LEAST_SHARE) {
            t = m.coerceAtMost(height / 4f)
            b = t
        }
        return FitInsets(l, t, r, b)
    }

    /**
     * P4 (bug B10): the turn (radians, as `followScreenTurn` takes it) that undoes what ProCraft
     * does to the view as the display turns from way up [from] to [to] (`Surface.ROTATION_0` to
     * `ROTATION_270`, quarter turns): ProCraft keeps the canvas fixed to the glass, turning the view
     * a quarter the other way for each quarter the display turns; the kid's drawing turns with the
     * screen instead, so it stays upright to him. The shorter way round (a half turn: +π).
     */
    fun turnUndone(from: Int, to: Int): Float {
        val quarters = Math.floorMod(to - from, 4).let { if (it == 3) -1 else it }
        return (quarters * Math.PI / 2).toFloat()
    }
}
