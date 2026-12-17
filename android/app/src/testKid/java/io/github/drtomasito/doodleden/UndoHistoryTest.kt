package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 6: the history strip's logic, with an engine's undo history made up here. */
class UndoHistoryTest {
    /**
     * An engine's undo history, undone and redone as the kid app's Undo and Redo buttons do it
     * (KidColoring.undo and redo): in a coloring picture ([grouped]) a layer button's step goes on
     * to the stroke before it (undo) or after it (redo); a step of making the picture is put back.
     */
    private class FakeEngine(val grouped: Boolean) {
        val steps = ArrayList<HistoryStep>()
        var at = 0
        private var made = 0L

        /** M16: the steps that made the picture (undoing one leaves no coloring picture). */
        val setup = HashSet<Long>()

        fun make(name: String) {
            steps.subList(at, steps.size).clear()
            steps += HistoryStep(++made, name)
            at = steps.size
        }

        fun trail() = HistoryTrail(undo = steps.subList(0, at).reversed(), redo = steps.subList(at, steps.size).toList())

        fun states() = UndoHistory.states(trail(), grouped)

        fun undo() {
            if (!grouped) {
                if (at > 0) at--
                return
            }
            repeat(ColoringRules.MOST_STEPS_A_TAP) {
                if (at == 0) return
                val step = steps[--at]
                // (M16: as KidColoring tells them apart: a step of making the picture leaves none)
                when (ColoringRules.afterUndo(step.name, stillColoring = step.made !in setup)) {
                    ColoringRules.AfterUndo.PUT_BACK -> {
                        at++
                        return
                    }
                    ColoringRules.AfterUndo.STOP -> return
                    ColoringRules.AfterUndo.GO_ON -> {}
                }
            }
        }

        fun redo() {
            if (!grouped) {
                if (at < steps.size) at++
                return
            }
            repeat(ColoringRules.MOST_STEPS_A_TAP) {
                if (at == steps.size) return
                val step = steps[at++].name
                // M16: a layer he added comes back with its name
                if (at < steps.size && ColoringRules.redoTakesNext(step, steps[at].name)) at++
                if (!ColoringRules.isLayerSwitch(step)) return
            }
        }

        /** As KidHistory.goTo: the taps [UndoHistory] counts, run. */
        fun goTo(index: Int) {
            val steps = states().stepsTo(index)
            repeat(kotlin.math.abs(steps)) { if (steps < 0) undo() else redo() }
        }
    }

    private val stroke = "Brush stroke"

    @Test
    fun aDrawingStartsWithOnePlaceAndNothingElse() {
        val s = FakeEngine(grouped = false).states()
        assertEquals(listOf(UndoHistory.START), s.keys)
        assertEquals(0, s.current)
    }

    @Test
    fun eachStrokeAddsAPlaceAfterTheOneNow() {
        val e = FakeEngine(grouped = false)
        repeat(3) { e.make(stroke) }
        val s = e.states()
        assertEquals(listOf(0L, 1L, 2L, 3L), s.keys)
        assertEquals(3, s.current)
    }

    @Test
    fun undoAndRedoMoveThePlaceNowOneAtATime() {
        val e = FakeEngine(grouped = false)
        repeat(3) { e.make(stroke) }
        e.undo()
        assertEquals(2, e.states().current)
        e.undo()
        assertEquals(1, e.states().current)
        e.redo()
        assertEquals(2, e.states().current)
        // the places after it are still there to go forward to
        assertEquals(4, e.states().keys.size)
    }

    @Test
    fun aNewStepAfterUndoDropsThePlacesThatCouldBeRedone() {
        val e = FakeEngine(grouped = false)
        repeat(4) { e.make(stroke) }
        e.undo()
        e.undo()
        val pictures = HistoryPictures<String>()
        for (k in 0L..4L) pictures.keep(k, "p$k", UndoHistory.states(HistoryTrail(e.steps.subList(0, 4).reversed(), emptyList()), false))
        e.make(stroke)
        val s = e.states()
        assertEquals(listOf(0L, 1L, 2L, 5L), s.keys)
        assertEquals(3, s.current)
        pictures.prune(s)
        // the redo places' pictures went with them
        assertFalse(pictures.has(3L))
        assertFalse(pictures.has(4L))
        assertTrue(pictures.has(2L))
        assertEquals(5L, pictures.wanted(s))
    }

    @Test
    fun jumpingCountsTheTapsBackAndForward() {
        val e = FakeEngine(grouped = false)
        repeat(6) { e.make(stroke) }
        assertEquals(-4, e.states().stepsTo(2))
        e.goTo(2)
        assertEquals(2, e.states().current)
        assertEquals(3, e.states().stepsTo(5))
        e.goTo(5)
        assertEquals(5, e.states().current)
        assertEquals(0, e.states().stepsTo(5))
        e.goTo(0)
        assertEquals(0, e.states().current)
        e.goTo(6)
        assertEquals(6, e.states().current)
    }

    @Test
    fun onlyTwentyPicturesAreKeptButUndoGoesFurther() {
        val e = FakeEngine(grouped = false)
        val pictures = HistoryPictures<String>()
        pictures.keep(UndoHistory.START, "start", e.states())
        repeat(30) {
            e.make(stroke)
            val s = e.states()
            pictures.keep(s.currentKey, "p${s.currentKey}", s)
        }
        val s = e.states()
        assertEquals(31, s.keys.size)
        assertEquals(HistoryPictures.MOST_PICTURES, pictures.size)
        // the oldest let go, the newest twenty kept
        assertFalse(pictures.has(UndoHistory.START))
        assertFalse(pictures.has(10L))
        assertTrue(pictures.has(11L))
        assertTrue(pictures.has(30L))
        assertEquals(20, pictures.cards(s).size)
        // Undo still goes all the way back
        assertEquals(-30, s.stepsTo(0))
        e.goTo(0)
        assertEquals(0, e.states().current)
        assertEquals(UndoHistory.START, pictures.wanted(e.states()))
    }

    @Test
    fun picturesFarthestFromNowGoFirst() {
        val e = FakeEngine(grouped = false)
        repeat(30) { e.make(stroke) }
        e.goTo(5)
        val s = e.states()
        val pictures = HistoryPictures<String>(most = 4)
        for (k in s.keys) pictures.keep(k, "p$k", s)
        // places 3 to 7 around place 5: 4 kept, of 3 and 7 (as far) the older went first
        assertEquals(listOf(4L, 5L, 6L, 7L), s.keys.filter(pictures::has))
    }

    @Test
    fun theCardsAreThePicturesAndThePlaceNow() {
        val e = FakeEngine(grouped = false)
        repeat(3) { e.make(stroke) }
        val pictures = HistoryPictures<String>()
        val s = e.states()
        pictures.keep(0L, "a", s)
        pictures.keep(2L, "c", s)
        val cards = pictures.cards(s)
        // place 1 has no picture (not shown); place 3, now, shows while its picture is taken
        assertEquals(listOf(0, 2, 3), cards.map { it.index })
        assertEquals(listOf(false, false, true), cards.map { it.current })
        assertNull(cards.last().picture)
        assertEquals(3L, pictures.wanted(s))
    }

    /** A coloring picture: stroke, layer button, two strokes, layer button, a fill. */
    private fun coloring(): FakeEngine = FakeEngine(grouped = true).apply {
        make(stroke)
        make("lock layer")
        make("select layer")
        make(stroke)
        make(stroke)
        make("unlock layer")
        make("select layer")
        make("Fill")
    }

    @Test
    fun aColoringPicturesLayerButtonIsNoPlaceOfItsOwn() {
        val e = coloring()
        val s = e.states()
        // the start, then the four things drawn
        assertEquals(listOf(0L, 1L, 4L, 5L, 8L), s.keys)
        assertEquals(4, s.current)
    }

    @Test
    fun aColoringPicturesGroupedUndoCountsAsOnePlace() {
        val e = coloring()
        // Undo from the fill: the fill only (the layer button before it stays, with the stroke before)
        e.undo()
        assertEquals(3, e.states().current)
        e.undo()
        assertEquals(2, e.states().current)
        // Undo from the first stroke on Color: that stroke only, back to the Outline stroke's place
        // (the layer button after the Outline stroke is part of that place)
        e.undo()
        assertEquals(1, e.states().current)
        assertEquals(3, e.at)
        // Undo again: the layer button and the Outline stroke together, as one tap
        e.undo()
        assertEquals(0, e.states().current)
        assertEquals(0, e.at)
        e.redo()
        assertEquals(1, e.states().current)
        e.redo()
        assertEquals(2, e.states().current)
    }

    @Test
    fun aColoringPictureJumpsToEveryPlaceFromEveryPlace() {
        val e = coloring()
        val places = e.states().keys.size
        for (from in 0 until places) {
            for (to in 0 until places) {
                e.at = e.steps.size
                e.goTo(from)
                assertEquals("to $from first", from, e.states().current)
                e.goTo(to)
                assertEquals("from $from to $to", to, e.states().current)
            }
        }
    }

    @Test
    fun aLayerButtonLastIsPartOfThePlaceNow() {
        val e = FakeEngine(grouped = true)
        e.make(stroke)
        e.make("select layer")
        val s = e.states()
        assertEquals(listOf(0L, 1L), s.keys)
        assertEquals(1, s.current)
        // one Undo goes back to the start, as the Undo button takes the layer button with the stroke
        e.goTo(0)
        assertEquals(0, e.at)
    }

    @Test
    fun aPlainDrawingCountsEveryStep() {
        val e = FakeEngine(grouped = false)
        e.make(stroke)
        e.make("select layer")
        assertEquals(listOf(0L, 1L, 2L), e.states().keys)
    }

    @Test
    fun withMoreStepsThanReadTheOldestPlaceIsKnownByItsFirstStep() {
        val steps = (100L downTo 1L).map { HistoryStep(it + 50, stroke) }
        val s = UndoHistory.states(HistoryTrail(steps, emptyList()), grouped = false)
        assertEquals(101, s.keys.size)
        assertEquals(-51L, s.keys.first())
        assertEquals(100, s.current)
    }

    // ---- M16: New layer, a layer moved, a layer removed ----

    /** A coloring picture: a stroke, New layer tapped on the Outline (made, named, the Outline locked), a stroke on it. */
    private fun withNewLayer(): FakeEngine = FakeEngine(grouped = true).apply {
        make(stroke)
        make("new layer")
        make("rename layer")
        make("lock layer")
        make(stroke)
    }

    @Test
    fun aNewLayerIsAPlaceOfItsOwnWithItsName() {
        val e = withNewLayer()
        // the start, the stroke, the new layer (named, the Outline locked), the stroke on it
        assertEquals(listOf(0L, 1L, 2L, 5L), e.states().keys)
        e.undo()
        assertEquals(4, e.at)
        // one tap takes the new layer away, with its name and the lock after it
        e.undo()
        assertEquals(1, e.at)
        assertEquals(1, e.states().current)
        // and one brings it back with its name
        e.redo()
        assertEquals(3, e.at)
        assertEquals(2, e.states().current)
        e.redo()
        assertEquals(5, e.at)
        assertEquals(3, e.states().current)
    }

    @Test
    fun aNewLayerJumpsToEveryPlaceFromEveryPlace() {
        val e = withNewLayer()
        e.make("move layer")
        e.make("select layer")
        e.make("delete layer")
        val places = e.states().keys.size
        // the start, the stroke, the new layer, the stroke on it, the move (with the layer button), the removal
        assertEquals(6, places)
        for (from in 0 until places) {
            for (to in 0 until places) {
                e.at = e.steps.size
                e.goTo(from)
                assertEquals("to $from first", from, e.states().current)
                e.goTo(to)
                assertEquals("from $from to $to", to, e.states().current)
            }
        }
    }

    @Test
    fun aMoveOrARemovalIsOneTapOfUndo() {
        val e = FakeEngine(grouped = true)
        e.make(stroke)
        e.make("move layer")
        e.make("select layer")
        e.make("delete layer")
        e.undo()
        assertEquals(3, e.at)
        e.undo()
        // the layer button goes with the step before it (the move)
        assertEquals(1, e.at)
        e.undo()
        assertEquals(0, e.at)
    }

    @Test
    fun aStepOfMakingThePictureIsStillPutBack() {
        val e = FakeEngine(grouped = true)
        e.make("rename layer")
        e.setup += 1L
        e.make(stroke)
        e.undo()
        assertEquals(1, e.at)
        // the rename made the picture: undoing it leaves none, so it is put back
        e.undo()
        assertEquals(1, e.at)
    }
}
