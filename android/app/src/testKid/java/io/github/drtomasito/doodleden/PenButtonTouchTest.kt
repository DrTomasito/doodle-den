package io.github.drtomasito.doodleden

import android.view.MotionEvent
import io.github.artcraftandroid.procraft.canvas.samsungPenAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The pen's side button held while it draws (it erases): a Samsung pen's touches then come as actions of Samsung's own. */
class PenButtonTouchTest {
    @Test
    fun aSamsungPensTouchWithItsButtonHeldIsTakenAsAndroidsOwn() {
        assertEquals(MotionEvent.ACTION_DOWN, samsungPenAction(211))
        assertEquals(MotionEvent.ACTION_UP, samsungPenAction(212))
        assertEquals(MotionEvent.ACTION_MOVE, samsungPenAction(213))
        assertEquals(MotionEvent.ACTION_CANCEL, samsungPenAction(214))
    }

    @Test
    fun androidsOwnActionsAreLeftAsTheyAre() {
        for (action in listOf(
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_EXIT, MotionEvent.ACTION_BUTTON_PRESS,
            MotionEvent.ACTION_BUTTON_RELEASE, 210, 215,
        )) {
            assertNull("action $action", samsungPenAction(action))
        }
    }
}
