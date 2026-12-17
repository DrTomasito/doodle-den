package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Test

/** P4 (bug B10): turning the tablet undoes ProCraft's turn of the view (a quarter the other way for each quarter the display turns). */
class KidTurnTest {
    private val quarter = (Math.PI / 2).toFloat()

    @Test
    fun aTurnOfTheTabletIsUndoneTheShortWayRound() {
        // (Surface.ROTATION_0 to ROTATION_270 are 0 to 3)
        assertEquals(quarter, KidFit.turnUndone(0, 1), 1e-6f)
        assertEquals(-quarter, KidFit.turnUndone(0, 3), 1e-6f)
        assertEquals(-quarter, KidFit.turnUndone(1, 0), 1e-6f)
        assertEquals(quarter, KidFit.turnUndone(3, 0), 1e-6f)
        assertEquals(2 * quarter, KidFit.turnUndone(1, 3), 1e-6f)
        assertEquals(0f, KidFit.turnUndone(2, 2), 1e-6f)
    }
}
