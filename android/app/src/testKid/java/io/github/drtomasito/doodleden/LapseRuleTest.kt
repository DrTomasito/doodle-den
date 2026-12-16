package io.github.drtomasito.doodleden

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Polish round 3 (B38): the time-lapse is turned off only in a drawing with a private layer that still records. */
class LapseRuleTest {
    @Test
    fun aPrivateLayerTurnsItOff() {
        // a coloring picture: Background, Color, Sketch (private), Outline
        assertTrue(LapseRule.turnOff(listOf(false, false, true, false), recording = true))
    }

    @Test
    fun noPrivateLayerLeavesItOn() {
        assertFalse(LapseRule.turnOff(listOf(false, false, false), recording = true))
        assertFalse(LapseRule.turnOff(emptyList(), recording = true))
    }

    @Test
    fun alreadyOffIsLeftAlone() {
        assertFalse(LapseRule.turnOff(listOf(true), recording = false))
    }
}
