package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Polish round 1: every brush starts at its own width once, and his own size wins from then on. */
class StartSizesTest {
    @Test
    fun everyBrushHasASensibleStartingWidth() {
        for (brush in KidBrushes.ALL) {
            val share = KidBrushes.startShare(brush.id)
            assertNotNull(brush.id, share)
            // between 2 and 200 px on a 2000-px canvas
            assertTrue("${brush.id} $share", share!! in 0.001f..0.1f)
        }
        assertEquals(KidBrushes.ALL.map { it.id }.toSet(), KidBrushes.START_SHARES.keys)
    }

    @Test
    fun theMarkerIsABoldFeltTip() {
        // at least 20 px on a 2000-px canvas, wider than the pencil and the pen
        val marker = KidBrushes.startShare("marker")!!
        assertTrue(marker * 2000 >= 20f)
        assertTrue(marker > KidBrushes.startShare("pencil")!!)
        assertTrue(marker > KidBrushes.startShare("pen")!!)
    }

    @Test
    fun aBrushTakesItsStartingWidthTheFirstTimeOnly() {
        val sizes = StartSizes(emptySet())
        assertTrue(sizes.wants("marker"))
        assertTrue(sizes.settle("marker"))
        assertFalse(sizes.wants("marker"))
        assertFalse(sizes.settle("marker"))
        assertTrue(sizes.wants("pencil"))
    }

    @Test
    fun hisOwnSizeWinsEvenBeforeAStartingWidthWasGiven() {
        // he moved the slider for the crayon (an older build's): it never takes the starting width
        val sizes = StartSizes(emptySet())
        sizes.settle("crayon")
        assertFalse(sizes.wants("crayon"))
    }

    @Test
    fun whatWasSettledIsKeptBetweenRuns() {
        val first = StartSizes(emptySet())
        first.settle("marker")
        first.settle("paint")
        val again = StartSizes(first.ids)
        assertFalse(again.wants("marker"))
        assertFalse(again.wants("paint"))
        assertTrue(again.wants("pen"))
    }

    @Test
    fun aBrushWithNoStartingWidthIsLeftAlone() {
        assertFalse(StartSizes(emptySet()).wants("eraser"))
        assertFalse(StartSizes(emptySet()).wants("nothing"))
    }

    @Test
    fun theKidPressureCurveLiftsALightPressAndKeepsAFullOne() {
        val curve = KidDefaults.PRESSURE_CURVE
        assertEquals(0f to 0f, curve.first())
        assertEquals(1f to 1f, curve.last())
        assertTrue(curve.zipWithNext().all { (a, b) -> b.first > a.first && b.second >= a.second })
        assertTrue(curve.all { (x, y) -> y >= x })
    }
}
