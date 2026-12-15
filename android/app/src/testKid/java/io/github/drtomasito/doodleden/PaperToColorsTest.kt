package io.github.drtomasito.doodleden

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 5: paper to colours, on made-up pictures. */
class PaperToColorsTest {
    private val w = 400
    private val h = 300

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun gray(v: Int): Int = rgb(v, v, v)

    /** A page [w] × [h] of [paper] (a colour at each x, y), with [mark] (a colour, or null for paper) on it. */
    private fun page(paper: (Int, Int) -> Int = { _, _ -> gray(255) }, mark: (Int, Int) -> Int? = { _, _ -> null }): IntArray =
        IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            mark(x, y) ?: paper(x, y)
        }

    private fun out(argb: IntArray, darker: Float = PaperToLines.DEFAULT_DARKER, specks: Float = 0f): IntArray =
        PaperToColors.argb(PaperToColors.colors(argb, w, h), darker, specks)

    private fun alpha(c: IntArray, x: Int, y: Int) = (c[y * w + x] ushr 24) and 0xFF
    private fun red(c: IntArray, x: Int, y: Int) = (c[y * w + x] shr 16) and 0xFF
    private fun green(c: IntArray, x: Int, y: Int) = (c[y * w + x] shr 8) and 0xFF
    private fun blue(c: IntArray, x: Int, y: Int) = c[y * w + x] and 0xFF

    /** The pixel at [x], [y] of [c] as it looks over a white canvas (0xRRGGBB). */
    private fun overWhite(c: IntArray, x: Int, y: Int): Int {
        val a = alpha(c, x, y) / 255f
        fun ch(v: Int) = (v * a + 255 * (1 - a) + 0.5f).toInt()
        return (ch(red(c, x, y)) shl 16) or (ch(green(c, x, y)) shl 8) or ch(blue(c, x, y))
    }

    private fun assertNear(message: String, want: Int, got: Int, within: Int) {
        for (shift in intArrayOf(16, 8, 0)) {
            val d = abs(((want shr shift) and 0xFF) - ((got shr shift) and 0xFF))
            assertTrue("$message: wanted ${Integer.toHexString(want and 0xFFFFFF)}, got ${Integer.toHexString(got and 0xFFFFFF)}", d <= within)
        }
    }

    private fun mostAlpha(c: IntArray, where: (Int, Int) -> Boolean = { _, _ -> true }): Int {
        var most = 0
        for (y in 0 until h) for (x in 0 until w) if (where(x, y)) most = max(most, alpha(c, x, y))
        return most
    }

    private val crossing: (Int, Int) -> Boolean = { x, y -> (y in 148..151 && x in 40..360) || (x in 198..201 && y in 30..270) }

    private fun patch(x0: Int, y0: Int, size: Int = 60): (Int, Int) -> Boolean = { x, y -> x in x0 until x0 + size && y in y0 until y0 + size }

    @Test
    fun whitePaperBecomesFullySeeThrough() {
        assertEquals(0, mostAlpha(out(page())))
        // a grey sheet, and a cream one: paper all the same
        assertEquals(0, mostAlpha(out(page(paper = { _, _ -> gray(235) }))))
        assertEquals(0, mostAlpha(out(page(paper = { _, _ -> rgb(250, 244, 215) }))))
    }

    @Test
    fun blackInkStaysBlackAndSolid() {
        val c = out(page(paper = { _, _ -> gray(245) }, mark = { x, y -> if (crossing(x, y)) gray(10) else null }))
        assertTrue(alpha(c, 100, 149) >= 240)
        assertTrue(red(c, 100, 149) <= 10 && green(c, 100, 149) <= 10 && blue(c, 100, 149) <= 10)
        assertTrue(alpha(c, 199, 60) >= 240)
        // the paper beside the lines, and far from them
        assertEquals(0, alpha(c, 100, 140))
        assertEquals(0, alpha(c, 10, 10))
    }

    @Test
    fun aSaturatedRedStaysRedAndSolid() {
        val inPatch = patch(100, 100)
        val c = out(page(mark = { x, y -> if (inPatch(x, y)) rgb(220, 0, 0) else null }))
        for ((x, y) in listOf(130 to 130, 101 to 101, 158 to 158)) {
            assertEquals("solid at $x, $y", 255, alpha(c, x, y))
            assertTrue("red at $x, $y", red(c, x, y) >= 200 && green(c, x, y) <= 10 && blue(c, x, y) <= 10)
        }
        assertEquals(0, alpha(c, 20, 20))
    }

    @Test
    fun aPaleYellowStaysYellowAndPartlySeeThrough() {
        val inPatch = patch(100, 100)
        val c = out(page(mark = { x, y -> if (inPatch(x, y)) rgb(255, 240, 150) else null }))
        val a = alpha(c, 130, 130)
        assertTrue("partly see-through: $a", a in 60..180)
        assertTrue("yellow", red(c, 130, 130) >= 240 && green(c, 130, 130) >= 180 && blue(c, 130, 130) <= 20)
    }

    @Test
    fun aShadowInACornerStillLosesItsPaper() {
        // the top left corner darker, from 245 down to 145 in the very corner
        val shade: (Int, Int) -> Int = { x, y -> gray(245 - (100 * max(0.0, 1 - hypot(x.toDouble(), y.toDouble()) / 200)).toInt()) }
        assertEquals("the paper clear in the shadow", 0, mostAlpha(out(page(paper = shade))))
        // and a line drawn in the shadow is still there
        val line: (Int, Int) -> Boolean = { x, y -> y in 20..23 && x in 10..100 }
        val c = out(page(paper = shade, mark = { x, y -> if (line(x, y)) gray(10) else null }))
        assertTrue(alpha(c, 30, 21) >= 200)
        assertEquals(0, mostAlpha(c) { x, y -> !(y in 14..29 && x in 4..106) })
    }

    @Test
    fun theDarkerSliderKeepsMoreOfAFaintMark() {
        val c = page(mark = { x, y -> if (crossing(x, y)) gray(210) else null })
        assertEquals("lighter: a faint mark is paper", 0, alpha(out(c, darker = 0f), 100, 149))
        assertTrue("darker: it stays", alpha(out(c, darker = 1f), 100, 149) > 30)
        // and a strong mark is the same either way
        val strong = page(mark = { x, y -> if (crossing(x, y)) gray(40) else null })
        assertEquals(alpha(out(strong, darker = 0f), 100, 149), alpha(out(strong, darker = 1f), 100, 149))
    }

    @Test
    fun specksAreTakenOut() {
        val dots = listOf(30 to 30, 300 to 40, 50 to 250, 350 to 260)
        val inPatch = patch(150, 100)
        val argb = page(mark = { x, y ->
            if (inPatch(x, y) || dots.any { (dx, dy) -> x in dx..dx + 1 && y in dy..dy + 1 }) rgb(30, 60, 200) else null
        })
        val kept = out(argb, specks = 0f)
        val cleaned = out(argb, specks = 1f)
        for ((x, y) in dots) {
            assertTrue("a speck there at first", alpha(kept, x, y) > 0)
            assertEquals("the speck taken out", 0, alpha(cleaned, x, y))
        }
        assertTrue("the patch stays", alpha(cleaned, 180, 130) > 200)
    }

    @Test
    fun overWhiteItLooksAsItDidOnThePaper() {
        val colors = listOf(
            rgb(20, 20, 20), rgb(220, 30, 40), rgb(255, 138, 31), rgb(255, 212, 59),
            rgb(55, 178, 77), rgb(77, 171, 247), rgb(47, 95, 208), rgb(142, 92, 230),
            rgb(240, 101, 149), rgb(122, 74, 42), rgb(128, 128, 128), rgb(255, 240, 150),
        )
        fun at(i: Int) = (20 + (i % 4) * 95) to (20 + (i / 4) * 95)
        val argb = page(mark = { x, y ->
            colors.indices.firstOrNull { i -> val (px, py) = at(i); x in px until px + 40 && y in py until py + 40 }?.let { colors[it] }
        })
        val c = out(argb)
        for ((i, color) in colors.withIndex()) {
            val (px, py) = at(i)
            for ((x, y) in listOf(px + 20 to py + 20, px + 1 to py + 1, px + 38 to py + 20)) {
                assertNear("colour $i at $x, $y", color, overWhite(c, x, y), 3)
            }
        }
        // the paper between them clear
        assertEquals(0, alpha(c, 80, 80))
    }

    @Test
    fun onACreamSheetTheColoursComeOutAsOnWhitePaper() {
        val inPatch = patch(100, 100)
        val c = out(page(paper = { _, _ -> rgb(250, 245, 225) }, mark = { x, y -> if (inPatch(x, y)) rgb(220, 30, 40) else null }))
        assertEquals(0, alpha(c, 20, 20))
        // the red as it would be on white paper: each channel over the paper's
        assertNear("the red", rgb(224, 31, 45), overWhite(c, 130, 130), 3)
    }

    @Test
    fun theThresholdFollowsTheSlider() {
        assertTrue(PaperToColors.threshold(0f) > PaperToColors.threshold(0.5f))
        assertTrue(PaperToColors.threshold(0.5f) > PaperToColors.threshold(1f))
        assertTrue(PaperToColors.threshold(1f) > 0f)
    }
}
