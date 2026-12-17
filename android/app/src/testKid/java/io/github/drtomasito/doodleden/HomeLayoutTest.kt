package io.github.drtomasito.doodleden

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Polish round 1: how many of the home screen's big buttons go on each row. */
class HomeLayoutTest {
    // (the home screen's own padding, 32dp each side, taken off the screen's width)
    private fun rows(screen: Int, count: Int) = HomeLayout.rows((screen - 64).dp, count)

    @Test
    fun aWideScreenHasOneRow() {
        assertEquals(listOf(4), rows(1600, 4))
        assertEquals(listOf(3), rows(1600, 3))
        assertEquals(listOf(4), rows(1428, 4))
        assertEquals(listOf(3), rows(1067, 3))
    }

    @Test
    fun aNarrowScreenHasTwoRowsTheFirstFuller() {
        assertEquals(listOf(2, 2), rows(857, 4))
        assertEquals(listOf(2, 1), rows(857, 3))
        assertEquals(listOf(2, 2), rows(800, 4))
        assertEquals(listOf(2, 1), rows(800, 3))
        assertEquals(listOf(2, 2), rows(1067, 4))
    }

    @Test
    fun everyButtonIsWideEnoughFrom800To1600() {
        for (screen in 800..1600 step 10) {
            for (count in 1..4) {
                val width = (screen - 64).dp
                val rows = HomeLayout.rows(width, count)
                assertEquals("$screen dp, $count buttons", count, rows.sum())
                assertTrue("$screen dp, $count buttons: $rows", rows.zipWithNext().all { (a, b) -> a >= b })
                assertTrue("$screen dp, $count buttons", HomeLayout.buttonWidth(width, rows.first()) >= HomeLayout.LEAST_WIDTH)
            }
        }
    }

    @Test
    fun aVeryNarrowScreenHasOneButtonARowAndNoneIsNothing() {
        assertEquals(listOf(1, 1, 1), HomeLayout.rows(200.dp, 3))
        assertEquals(emptyList<Int>(), HomeLayout.rows(800.dp, 0))
    }

    // P3: five to eight ways to start become smaller tiles, in at most two rows from 800dp wide up

    @Test
    fun fiveToEightAreTilesInAtMostTwoRows() {
        for (screen in 800..1600 step 10) {
            for (count in 5..8) {
                val width = (screen - 64).dp
                val rows = HomeLayout.rows(width, count)
                assertTrue(HomeLayout.tiles(count))
                assertEquals("$screen dp, $count tiles", count, rows.sum())
                assertTrue("$screen dp, $count tiles: $rows", rows.size <= 2)
                assertTrue("$screen dp, $count tiles: $rows", rows.zipWithNext().all { (a, b) -> a >= b })
                assertTrue("$screen dp, $count tiles", HomeLayout.tileWidth(width, rows.first()) >= HomeLayout.TILE_LEAST_WIDTH)
            }
        }
    }

    @Test
    fun fourOrFewerStayWideButtons() {
        for (count in 1..4) assertTrue(!HomeLayout.tiles(count))
    }

    @Test
    fun tilesLieInOneRowWhenTheyFit() {
        assertEquals(listOf(5), rows(1600, 5))
        assertEquals(listOf(8), rows(1600, 8))
        assertEquals(listOf(8), rows(1280, 8))
        assertEquals(listOf(3, 2), rows(800, 5))
        assertEquals(listOf(4, 3), rows(800, 7))
        assertEquals(listOf(4, 4), rows(800, 8))
    }

    @Test
    fun theButtonsLeaveMostOfTheScreenToTheGallery() {
        // lying down at 1280 x 800 and upright at 800 x 1280: the buttons take under a third of the height
        for (count in 1..8) {
            assertTrue("$count lying down", HomeLayout.height((1280 - 64).dp, count) < (800 / 3).dp)
            assertTrue("$count upright", HomeLayout.height((800 - 64).dp, count) < (1280 / 3).dp)
        }
    }
}
