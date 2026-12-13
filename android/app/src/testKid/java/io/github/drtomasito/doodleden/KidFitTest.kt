package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sums behind the drawing screen: where the canvas fits, which swatch is chosen, how a thumbnail turns. */
class KidFitTest {
    // a tablet lying down, 2000 × 1200 px, 1.5 px a dp
    private val topBar = ScreenBox(18f, 18f, 1982f, 168f)
    private val rail = ScreenBox(18f, 200f, 174f, 1000f)
    private val tray = ScreenBox(300f, 1060f, 1700f, 1182f)

    @Test
    fun theCanvasFitsBetweenTheBars() {
        val i = KidFit.insets(2000f, 1200f, topBar, rail, tray, 12f)
        assertEquals(FitInsets(186f, 180f, 12f, 152f), i)
    }

    @Test
    fun withTheTraysHiddenOnlyTheTopBarIsKeptClearOf() {
        val i = KidFit.insets(2000f, 1200f, topBar, null, null, 12f)
        assertEquals(FitInsets(12f, 180f, 12f, 12f), i)
    }

    @Test
    fun barsLeavingTooLittleRoomAreDrawnOverThatWay() {
        // a window so short the bars would leave under a third of it: the margins only, down
        val i = KidFit.insets(2000f, 400f, ScreenBox(0f, 0f, 2000f, 150f), rail, ScreenBox(0f, 260f, 2000f, 400f), 12f)
        assertEquals(12f, i.top, 0f)
        assertEquals(12f, i.bottom, 0f)
        // across, the rail still kept clear of
        assertEquals(186f, i.left, 0f)
    }

    @Test
    fun noWindowNoInsets() {
        assertEquals(FitInsets.NONE, KidFit.insets(0f, 0f, topBar, rail, tray, 12f))
    }

    @Test
    fun whileErasingNoSwatchIsChosenWhiteIncluded() {
        assertNull(chosenSwatch(erasing = true, color = 0xFFFFFF))
        assertFalse(swatchChosen(0xFFFFFF, chosenSwatch(erasing = true, color = 0x123456)))
        assertFalse(swatchChosen(0x000000, null))
        assertEquals(0xFFFFFF, chosenSwatch(erasing = false, color = 0xFFFFFF))
        assertTrue(swatchChosen(0xFFFFFF, chosenSwatch(erasing = false, color = 0xFEFEFE)))
    }

    @Test
    fun aThumbnailLyingAsTheDrawingShowsStaysAsItIs() {
        // kept turned (the usual case): a drawing turned a quarter shows standing, its thumbnail stands
        assertEquals(0, thumbnailTurns(300, 512, ratio = 0.6f, turns = 1))
        assertEquals(0, thumbnailTurns(512, 300, ratio = 1.7f, turns = 0))
        // half a turn keeps its shape
        assertEquals(0, thumbnailTurns(512, 300, ratio = 1.7f, turns = 2))
    }

    @Test
    fun aThumbnailLyingTheOtherWayIsTurnedAsTheDrawingIs() {
        assertEquals(1, thumbnailTurns(512, 300, ratio = 0.6f, turns = 1))
        assertEquals(3, thumbnailTurns(512, 300, ratio = 0.6f, turns = 3))
        assertEquals(3, thumbnailTurns(512, 300, ratio = 0.6f, turns = -1))
        // a square one, or one with no size, stays
        assertEquals(0, thumbnailTurns(400, 400, ratio = 0.6f, turns = 1))
        assertEquals(0, thumbnailTurns(0, 0, ratio = 0.6f, turns = 1))
    }
}
