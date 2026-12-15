package io.github.drtomasito.doodleden

import kotlin.math.max
import kotlin.math.min

// Milestone 5, keep my colors: a photo of a drawing already colored on paper turned into its own
// colours on see-through paper, as plain logic on pixel arrays (no Android), beside PaperToLines.
// KidScan runs it off the main thread and puts the result on the bottom layer of a plain drawing.
//
// How ("colour to alpha" against the paper, written for this app):
//  1. Each pixel's darkest channel, s = min(R, G, B). Paper (white, grey in a shadow, or a cream
//     sheet) has a high darkest channel; every mark, light or dark, any colour, has a lower one.
//  2. The paper's own darkest channel around each pixel, S, from s with PaperToLines.paperLight
//     (the brightest in each block, a block of all ink given its neighbours' paper, smoothed): a
//     shadow across the page, or uneven light in a photo, is followed; a patch colored in isn't.
//  3. The paper's tint, T (per channel): the middle value of R/S, G/S, B/S over the pixels that are
//     paper (s at least PAPER_NEAR of S). White paper is (1, 1, 1); a cream sheet a little more in
//     red and green. So the paper's colour at each pixel is P = S × T.
//  4. The page divided by its paper (x' = X / P, at most 1), so the paper is white everywhere.
//  5. Colour to alpha against white: a = 1 − min(x'); the colour C = (x' − (1 − a)) / a.
//     Then C × a + white × (1 − a) = x' exactly: on the white canvas it looks as it did on the
//     paper, the paper's own tint and shadows gone. Paper (x' = 1) is clear; black ink is solid
//     black; a saturated crayon keeps its colour, solid; a pale crayon is its colour, partly clear.
//  6. The sliders: a mark fainter than the "Lighter / darker" threshold is paper (clear), and one
//     just above it fades in; small specks are taken out (PaperToLines.removeSpecks).

/**
 * A scanned page as colours on see-through paper, before the sliders: each pixel's colour with the
 * paper taken away ([rgb], 0xRRGGBB) and how strongly it is there ([strength], 0 paper .. 1 solid);
 * [width] × [height], row by row.
 */
class PaperColors(val width: Int, val height: Int, val rgb: IntArray, val strength: FloatArray)

object PaperToColors {
    /** A pixel whose darkest channel is at least this share of the paper's there counts as paper, for the paper's tint. */
    internal const val PAPER_NEAR = 0.9f

    /** [argb] (0xAARRGGBB, [width] × [height], row by row) as colours with the paper taken away. */
    fun colors(argb: IntArray, width: Int, height: Int): PaperColors {
        require(width > 0 && height > 0 && argb.size >= width * height) { "no picture" }
        val n = width * height
        val darkest = FloatArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            darkest[i] = min(min((c shr 16) and 0xFF, (c shr 8) and 0xFF), c and 0xFF) / 255f
        }
        val paper = PaperToLines.paperLight(darkest, width, height)
        for (i in 0 until n) paper[i] = max(paper[i], MIN_PAPER)
        val tint = paperTint(argb, darkest, paper)
        val rgb = IntArray(n)
        val strength = FloatArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            val p = paper[i]
            val r = flat((c shr 16) and 0xFF, p * tint[0])
            val g = flat((c shr 8) and 0xFF, p * tint[1])
            val b = flat(c and 0xFF, p * tint[2])
            val m = min(min(r, g), b)
            val a = 1f - m
            if (a <= 0f) continue
            strength[i] = a
            rgb[i] = (byte((r - m) / a) shl 16) or (byte((g - m) / a) shl 8) or byte((b - m) / a)
        }
        return PaperColors(width, height, rgb, strength)
    }

    /** A channel's value [v] (0..255) over the paper's there ([paper], 0..1, kept within MIN_PAPER..1): 0..1, paper 1. */
    private fun flat(v: Int, paper: Float): Float = min(1f, v / 255f / paper.coerceIn(MIN_PAPER, 1f))

    private fun byte(v: Float): Int = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    /**
     * The paper's tint (red, green, blue): the middle value of each channel over the paper's
     * darkest channel, among the pixels that are paper. (1, 1, 1) if no pixel is.
     */
    internal fun paperTint(argb: IntArray, darkest: FloatArray, paper: FloatArray): FloatArray {
        val bins = Array(3) { IntArray(TINT_BINS) }
        var count = 0
        for (i in darkest.indices) {
            val p = paper[i]
            if (darkest[i] < PAPER_NEAR * p) continue
            val c = argb[i]
            for (ch in 0..2) {
                val v = (c shr (16 - 8 * ch)) and 0xFF
                val k = (v / 255f / p * TINT_BINS / MOST_TINT).toInt().coerceIn(0, TINT_BINS - 1)
                bins[ch][k]++
            }
            count++
        }
        if (count == 0) return floatArrayOf(1f, 1f, 1f)
        return FloatArray(3) { ch ->
            var seen = 0
            var k = 0
            while (k < TINT_BINS - 1) {
                seen += bins[ch][k]
                if (seen * 2 >= count) break
                k++
            }
            (k + 0.5f) * MOST_TINT / TINT_BINS
        }
    }

    // ---- the sliders ----

    /** Strength below this is paper, for the "Lighter / darker" slider at [darker] (0 lighter, 1 darker). */
    fun threshold(darker: Float): Float = lerp(0.30f, 0.04f, darker.coerceIn(0f, 1f))

    /**
     * The colours (0xAARRGGBB, not premultiplied) of [c] for the sliders at [darker] and [specks]:
     * paper clear, marks fainter than the threshold clear and those just above it fading in, the
     * rest exactly as strong as they are on the paper; specks taken out.
     */
    fun argb(c: PaperColors, darker: Float, specks: Float): IntArray {
        val t = threshold(darker)
        val n = c.width * c.height
        val alpha = ByteArray(n)
        for (i in 0 until n) {
            val a = c.strength[i]
            if (a < t) continue
            val fade = ((a - t) / FADE).coerceIn(0f, 1f)
            alpha[i] = (a * fade * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        PaperToLines.removeSpecks(alpha, c.width, c.height, PaperToLines.speckPixels(specks, c.width, c.height))
        return IntArray(n) { i -> ((alpha[i].toInt() and 0xFF) shl 24) or c.rgb[i] }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** The paper taken as at least this bright in its darkest channel (a page nearly black is no page). */
    private const val MIN_PAPER = 0.12f

    /** A mark this much stronger than the threshold is all there; between, it fades in. */
    private const val FADE = 0.12f

    /** The tint is measured in this many steps, from 0 to [MOST_TINT]. */
    private const val TINT_BINS = 1024
    private const val MOST_TINT = 4f
}
