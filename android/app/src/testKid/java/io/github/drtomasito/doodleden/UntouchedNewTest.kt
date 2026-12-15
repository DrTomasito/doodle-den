package io.github.drtomasito.doodleden

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B14: a new drawing left untouched is taken away; anything drawn, or any drawing not made new, is kept. */
class UntouchedNewTest {
    private fun drop(
        startedNew: Boolean = true,
        drew: Boolean = false,
        canUndo: Boolean = false,
        canRedo: Boolean = false,
        editsAtOpen: ULong? = 5uL,
        editsNow: ULong? = 5uL,
    ) = UntouchedNew.dropOnLeave(startedNew, drew, canUndo, canRedo, editsAtOpen, editsNow)

    @Test
    fun anUntouchedNewDrawingIsRemovedOnLeaving() {
        assertTrue(drop())
    }

    @Test
    fun aNewDrawingWithAStrokeIsKept() {
        assertFalse(drop(drew = true, canUndo = true, editsNow = 6uL))
        // drawn, then all undone: kept (he may want the empty page back with Redo another day)
        assertFalse(drop(drew = true, canRedo = true, editsNow = 7uL))
        // a stroke lifted just before Home, not yet an undo step: its edit counts
        assertFalse(drop(editsNow = 6uL))
        assertFalse(drop(canUndo = true))
        assertFalse(drop(canRedo = true))
    }

    @Test
    fun aDrawingOpenedFromTheGalleryOrScannedIsKept() {
        // (a scanned picture is made by the scanner's own path, never as a new one)
        assertFalse(drop(startedNew = false))
    }

    @Test
    fun whenTheEditsCannotBeReadItIsKept() {
        assertFalse(drop(editsAtOpen = null))
        assertFalse(drop(editsNow = null))
        assertFalse(drop(editsAtOpen = null, editsNow = null))
    }
}
