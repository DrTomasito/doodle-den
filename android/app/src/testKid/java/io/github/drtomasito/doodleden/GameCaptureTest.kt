package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M13: a pen's stroke caught in canvas pixels, whatever the view's zoom, pan and turn; palms and second fingers left out. */
class GameCaptureTest {
    // zoomed to a half, panned by (100, 50)
    private val half = ViewMap(0.5f, 0f, 0f, 0.5f, 100f, 50f)

    // turned a quarter: canvas (x, y) shows at (-y + 1600, x)
    private val turned = ViewMap(0f, 1f, -1f, 0f, 1600f, 0f)

    private fun ws(x: Float, y: Float, t: Long, p: Float = 0.5f) = WindowSample(x, y, p, 0.1f, 0.2f, t)

    @Test
    fun theViewBothWays() {
        for (m in listOf(half, turned)) {
            val (wx, wy) = m.toWindow(1234f, 567f)
            val (cx, cy) = m.toCanvas(wx, wy)!!
            assertEquals(1234f, cx, 0.01f)
            assertEquals(567f, cy, 0.01f)
        }
        assertEquals(100f to 50f, half.toWindow(0f, 0f))
        assertNull(ViewMap(0f, 0f, 0f, 0f, 0f, 0f).toCanvas(1f, 1f))
        assertNull(ViewMap.of(listOf(1f, 2f)))
        assertEquals(half, ViewMap.of(listOf(0.5f, 0f, 0f, 0.5f, 100f, 50f)))
    }

    @Test
    fun aPenStrokeInCanvasPixels() {
        val r = StrokeRecorder()
        r.down(1, isPen = true, erasing = false, samples = listOf(ws(100f, 50f, 1000)), map = half)
        r.move(1, listOf(ws(110f, 60f, 1008), ws(120f, 70f, 1016)), half)
        val raw = r.up(1, listOf(ws(130f, 80f, 1024, 0.9f)), half)!!
        assertTrue(raw.pen)
        assertFalse(raw.erase)
        assertEquals(listOf(0f, 20f, 40f, 60f), raw.points.map { it.x })
        assertEquals(listOf(0f, 20f, 40f, 60f), raw.points.map { it.y })
        assertEquals(listOf(0, 8, 16, 24), raw.points.map { it.t })
        assertEquals(0.9f, raw.points.last().pressure, 0f)
        assertFalse(r.following)
    }

    @Test
    fun aSecondFingerIsNoStroke() {
        val r = StrokeRecorder()
        r.down(1, isPen = false, erasing = false, samples = listOf(ws(0f, 0f, 0)), map = half)
        r.down(2, isPen = false, erasing = false, samples = listOf(ws(9f, 9f, 5)), map = half)
        assertNull(r.up(2, listOf(ws(9f, 9f, 10)), half))
        assertEquals(1, r.up(1, listOf(ws(5f, 5f, 20)), half)?.let { it.points.size - 1 })
    }

    @Test
    fun aPenAfterAPalmIsTheStroke() {
        val r = StrokeRecorder()
        r.down(1, isPen = false, erasing = false, samples = listOf(ws(500f, 500f, 0)), map = turned)
        r.down(2, isPen = true, erasing = false, samples = listOf(ws(1600f, 0f, 10)), map = turned)
        r.move(1, listOf(ws(510f, 510f, 12)), turned)
        r.move(2, listOf(ws(1600f, 100f, 20)), turned)
        assertNull(r.up(1, listOf(ws(510f, 510f, 30)), turned))
        val raw = r.up(2, listOf(ws(1500f, 100f, 40)), turned)!!
        assertTrue(raw.pen)
        // canvas (0,0), (100,0), (100,100) through the quarter turn
        assertEquals(listOf(0f, 100f, 100f), raw.points.map { it.x })
        assertEquals(listOf(0f, 0f, 100f), raw.points.map { it.y })
        assertEquals(listOf(0, 10, 30), raw.points.map { it.t })
    }

    @Test
    fun theSideButtonMakesItAnEraserStroke() {
        val r = StrokeRecorder()
        r.down(1, isPen = true, erasing = false, samples = listOf(ws(0f, 0f, 0)), map = half)
        r.move(1, listOf(ws(1f, 1f, 5)), half, erasing = true)
        assertTrue(r.up(1, emptyList(), half)!!.erase)
    }

    @Test
    fun aCancelledStrokeIsNone() {
        val r = StrokeRecorder()
        r.down(1, isPen = true, erasing = false, samples = listOf(ws(0f, 0f, 0)), map = half)
        r.cancel(1)
        assertNull(r.up(1, listOf(ws(1f, 1f, 5)), half))
    }

    @Test
    fun timesNeverGoBack() {
        val r = StrokeRecorder()
        r.down(1, isPen = true, erasing = false, samples = listOf(ws(0f, 0f, 100)), map = half)
        r.move(1, listOf(ws(1f, 1f, 90)), half)
        assertEquals(listOf(0, 0), r.up(1, emptyList(), half)!!.points.map { it.t })
    }
}
