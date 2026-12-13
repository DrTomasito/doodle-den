package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 4: paper to lines, on made-up pictures. */
class PaperToLinesTest {
    private val w = 400
    private val h = 300

    private fun gray(v: Int): Int = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** A page [w] × [h] of [paper] (0..255 at each x), with [ink] where [inked] says. */
    private fun page(paper: (Int) -> Int = { 245 }, ink: Int = 30, inked: (Int, Int) -> Boolean = { _, _ -> false }): IntArray =
        IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (inked(x, y)) gray(ink) else gray(paper(x))
        }

    private fun alpha(a: ByteArray, x: Int, y: Int) = a[y * w + x].toInt() and 0xFF

    private fun lines(argb: IntArray, darker: Float = PaperToLines.DEFAULT_DARKER, specks: Float = 0f): ByteArray =
        PaperToLines.lines(PaperToLines.darkness(argb, w, h), darker, specks)

    private val crossing: (Int, Int) -> Boolean = { x, y -> (y in 148..151 && x in 40..360) || (x in 198..201 && y in 30..270) }

    @Test
    fun aDarkLineOnWhitePaperBecomesSolidOnClear() {
        val a = lines(page(inked = crossing))
        assertEquals(255, alpha(a, 100, 149))
        assertEquals(255, alpha(a, 199, 60))
        // the paper, near the lines and far from them
        assertEquals(0, alpha(a, 100, 140))
        assertEquals(0, alpha(a, 10, 10))
        assertEquals(0, alpha(a, 390, 290))
    }

    @Test
    fun theLinesAreThePalettesBlack() {
        val colors = PaperToLines.colors(byteArrayOf(0, 128.toByte(), 255.toByte()))
        assertEquals(0x001E1E1E, colors[0])
        assertEquals((128 shl 24) or 0x1E1E1E, colors[1])
        assertEquals(0xFF1E1E1E.toInt(), colors[2])
    }

    @Test
    fun unevenLightingLeavesNoGray() {
        // the page lit from the right: half as bright on the left
        val argb = page(paper = { x -> 120 + 130 * x / (w - 1) }, ink = 15, inked = crossing)
        val a = lines(argb)
        var most = 0
        for (y in 0 until h) for (x in 0 until w) {
            if (!crossing(x, y) && (x < 192 || x > 207) && (y < 142 || y > 157)) most = maxOf(most, alpha(a, x, y))
        }
        assertEquals("the paper stays clear in the shade and in the light", 0, most)
        // and the lines are still there in the shade
        assertEquals(255, alpha(a, 50, 149))
    }

    @Test
    fun aShadowAcrossThePageLeavesNoGray() {
        // a soft shadow band across the middle of the page
        val argb = page(paper = { x -> if (x < 150) 240 else if (x > 250) 240 else 240 - 90 * (100 - kotlin.math.abs(x - 200) * 2) / 100 })
        val a = lines(argb)
        var most = 0
        for (i in a.indices) most = maxOf(most, a[i].toInt() and 0xFF)
        assertEquals(0, most)
    }

    @Test
    fun aPatchColoredInStaysSolidAllThrough() {
        // a 60 × 60 patch of marker: its middle isn't taken for paper
        val a = lines(page(inked = { x, y -> x in 100 until 160 && y in 100 until 160 }))
        assertEquals(255, alpha(a, 130, 130))
        assertEquals(255, alpha(a, 101, 101))
        assertEquals(0, alpha(a, 20, 20))
    }

    @Test
    fun linesInAShadowStayAndTheShadowGoes() {
        val shade: (Int) -> Int = { x -> if (x < 150 || x > 250) 240 else 240 - 90 * (100 - kotlin.math.abs(x - 200) * 2) / 100 }
        val a = lines(page(paper = shade, inked = crossing))
        assertEquals(255, alpha(a, 170, 149))
        assertEquals(255, alpha(a, 199, 100))
        assertEquals(0, alpha(a, 175, 60))
        assertEquals(0, alpha(a, 225, 250))
    }

    @Test
    fun specksBelowTheSizeGoAndLinesStay() {
        // 2 × 2 specks scattered, and the crossing lines
        val speck: (Int, Int) -> Boolean = { x, y -> (x % 50 in 10..11) && (y % 50 in 20..21) && y < 140 }
        val argb = page(inked = { x, y -> crossing(x, y) || speck(x, y) })
        val kept = lines(argb, specks = 0f)
        assertEquals(255, alpha(kept, 10, 20))
        val cleaned = lines(argb, specks = 1f)
        assertTrue(PaperToLines.speckPixels(1f, w, h) > 4)
        assertEquals(0, alpha(cleaned, 10, 20))
        assertEquals(0, alpha(cleaned, 60, 70))
        assertEquals(255, alpha(cleaned, 100, 149))
        assertEquals(255, alpha(cleaned, 199, 60))
    }

    @Test
    fun theSpeckSizeGrowsWithTheSlider() {
        val sizes = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { PaperToLines.speckPixels(it, 2048, 1448) }
        assertEquals(0, sizes.first())
        assertTrue(sizes.zipWithNext().all { (a, b) -> b > a })
        // the most taken out is a speck, not a drawing: about 22 × 22 pixels on a full scan
        assertTrue(sizes.last() in 300..700)
    }

    @Test
    fun theDarkerSliderShowsMoreOfFaintPencil() {
        // faint pencil: light gray lines
        val argb = page(ink = 185, inked = crossing)
        fun total(darker: Float) = lines(argb, darker).sumOf { it.toInt() and 0xFF }
        val lighter = total(0f)
        val middle = total(0.5f)
        val darkest = total(1f)
        assertTrue("lighter $lighter < middle $middle", lighter < middle)
        assertTrue("middle $middle < darker $darkest", middle < darkest)
        assertTrue(darkest > 0)
        // and dark ink is solid wherever the slider is
        val ink = page(inked = crossing)
        for (d in listOf(0f, 0.5f, 1f)) assertEquals(255, alpha(lines(ink, d), 100, 149))
    }

    @Test
    fun theSlidersSettingsMoveTheRightWay() {
        assertTrue(PaperToLines.threshold(1f) < PaperToLines.threshold(0f))
        assertTrue(PaperToLines.solidAt(1f) < PaperToLines.solidAt(0f))
        assertTrue(PaperToLines.threshold(1f) < PaperToLines.solidAt(1f))
    }

    @Test
    fun aSpeckTouchingALineIsPartOfIt() {
        val alpha = ByteArray(10 * 10)
        // a line along row 5, and a dot touching it at a corner
        for (x in 0 until 10) alpha[5 * 10 + x] = 255.toByte()
        alpha[4 * 10 + 9] = 100
        alpha[1 * 10 + 1] = 200.toByte()
        PaperToLines.removeSpecks(alpha, 10, 10, 3)
        assertEquals(100, alpha[4 * 10 + 9].toInt() and 0xFF)
        assertEquals(255, alpha[5 * 10 + 3].toInt() and 0xFF)
        assertEquals(0, alpha[1 * 10 + 1].toInt())
    }

    @Test
    fun aScanIsWorkedOnAtMost2048OnItsLongSide() {
        assertEquals(2048 to 1536, PaperToLines.sizeWithin(4000, 3000, PaperToLines.MOST_SIDE))
        assertEquals(1448 to 2048, PaperToLines.sizeWithin(2480, 3508, PaperToLines.MOST_SIDE))
        assertEquals(800 to 600, PaperToLines.sizeWithin(800, 600, PaperToLines.MOST_SIDE))
        assertEquals(1024 to 724, PaperToLines.sizeWithin(2048, 1448, PaperToLines.PREVIEW_SIDE))
    }

    @Test
    fun theCanvasLiesAsTheScanDoes() {
        // a landscape screen
        assertEquals(2400 to 1600, PaperToLines.canvasFor(3508, 2480, 2400, 1600))
        assertEquals(1600 to 2400, PaperToLines.canvasFor(2480, 3508, 2400, 1600))
        // a portrait screen: the same canvases
        assertEquals(2400 to 1600, PaperToLines.canvasFor(3508, 2480, 1600, 2400))
        assertEquals(1600 to 2400, PaperToLines.canvasFor(2480, 3508, 1600, 2400))
        // a square scan lies down
        assertEquals(2400 to 1600, PaperToLines.canvasFor(1000, 1000, 1600, 2400))
    }

    @Test
    fun theLinesFitTheCanvasInItsMiddle() {
        // an A4 page standing up, on a standing canvas: as wide as the canvas, bands above and below
        val at = PaperToLines.fit(1448, 2048, 1600, 2400)
        assertEquals(0f, at.left, 0.01f)
        assertEquals(1600f, at.width, 0.01f)
        assertEquals(1600f * 2048f / 1448f, at.height, 0.5f)
        assertEquals((2400f - at.height) / 2f, at.top, 0.01f)
        // a small picture is made larger
        val small = PaperToLines.fit(300, 200, 2400, 1600)
        assertEquals(2400f, small.width, 0.01f)
        assertEquals(1600f, small.height, 0.01f)
    }
}
