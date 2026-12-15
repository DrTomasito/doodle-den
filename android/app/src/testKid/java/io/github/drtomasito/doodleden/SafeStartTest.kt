package io.github.drtomasito.doodleden

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B18: ProCraft's safe mode question is answered "keep them on" by itself, but not on start after start. */
class SafeStartTest {
    @Test
    fun theFirstStartsInARowKeepThePluginsOn() {
        assertTrue(SafeStart.keepOn(1))
        assertTrue(SafeStart.keepOn(SafeStart.MOST_IN_A_ROW))
    }

    @Test
    fun startAfterStartLeavesThemOffForThatRun() {
        assertFalse(SafeStart.keepOn(SafeStart.MOST_IN_A_ROW + 1))
        assertFalse(SafeStart.keepOn(10))
        assertFalse(SafeStart.keepOn(0))
    }
}
