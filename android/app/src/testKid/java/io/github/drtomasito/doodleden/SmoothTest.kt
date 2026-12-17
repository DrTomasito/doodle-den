package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M10: Smooth's rules: which two drawings show, and how much of the next, as the flip book plays. */
class SmoothTest {
    /** Where playing goes from the start, [steps] times, as ProCraft steps (the engine's own test, again). */
    private fun run(end: SmoothEnd, len: Int, steps: Int): List<Int> {
        val out = mutableListOf(0)
        var at = 0
        var step = 1
        repeat(steps) {
            val n = SmoothPlay.next(end, len, at, step) ?: return out
            at = n.at
            step = n.step
            out += at
        }
        return out
    }

    @Test
    fun itStepsAsTheEngineDoes() {
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 0), run(SmoothEnd.LOOP, 3, 6))
        assertEquals(listOf(0, 1, 2, 1, 0, 1, 2), run(SmoothEnd.PING_PONG, 3, 6))
        assertEquals(listOf(0, 1, 2), run(SmoothEnd.ONCE, 3, 6))
        assertEquals(listOf(0, 0, 0), run(SmoothEnd.LOOP, 1, 2))
        assertEquals(listOf(0), run(SmoothEnd.PING_PONG, 1, 2))
        assertEquals(listOf(0, 1, 0, 1), run(SmoothEnd.PING_PONG, 2, 3))
        assertNull(SmoothPlay.next(SmoothEnd.LOOP, 0, 0, 1))
    }

    @Test
    fun theWayPlayingGoesIsReadFromWhereItWas() {
        assertEquals(1, SmoothPlay.step(SmoothEnd.PING_PONG, null, 0))
        assertEquals(1, SmoothPlay.step(SmoothEnd.PING_PONG, 0, 1))
        assertEquals(-1, SmoothPlay.step(SmoothEnd.PING_PONG, 2, 1))
        // looping round from the last to the first still goes forward
        assertEquals(1, SmoothPlay.step(SmoothEnd.LOOP, 2, 0))
        assertEquals(1, SmoothPlay.step(SmoothEnd.ONCE, 2, 1))
    }

    @Test
    fun theInBetweensShareTheDrawingsTime() {
        // Off: never blended
        assertEquals(0f, SmoothPlay.amount(0.9f, 0), 0f)
        // A little: the drawing for the first half, then half of the next
        assertEquals(0f, SmoothPlay.amount(0f, 1), 0f)
        assertEquals(0f, SmoothPlay.amount(0.49f, 1), 0f)
        assertEquals(0.5f, SmoothPlay.amount(0.5f, 1), 0f)
        assertEquals(0.5f, SmoothPlay.amount(0.99f, 1), 0f)
        // A lot: quarters, a quarter more of the next each time
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.75f), listOf(0.1f, 0.3f, 0.6f, 0.8f).map { SmoothPlay.amount(it, 3) })
        // late (the next beat not come yet), it stays on the last in-between; never past the next drawing
        assertEquals(0.75f, SmoothPlay.amount(1.7f, 3), 0f)
        assertEquals(0f, SmoothPlay.amount(-1f, 3), 0f)
    }

    @Test
    fun loopingBlendsTheLastIntoTheFirst() {
        val order = listOf(0, 1, 2)
        assertEquals(SmoothMix(0, 1, 0.5f), SmoothPlay.mix(order, SmoothEnd.LOOP, 0, 1, Smooth.LITTLE, 0.6f))
        assertEquals(SmoothMix(2, 0, 0.5f), SmoothPlay.mix(order, SmoothEnd.LOOP, 2, 1, Smooth.LITTLE, 0.6f))
        assertEquals(SmoothMix(2, 0, 0f), SmoothPlay.mix(order, SmoothEnd.LOOP, 2, 1, Smooth.LITTLE, 0.2f))
    }

    @Test
    fun pingPongBlendsTheWayItGoes() {
        val order = listOf(0, 1, 2)
        // forward at the end: back into the one before
        assertEquals(SmoothMix(2, 1, 0.75f), SmoothPlay.mix(order, SmoothEnd.PING_PONG, 2, 1, Smooth.LOT, 0.9f))
        // going back: into the one before it
        assertEquals(SmoothMix(1, 0, 0.25f), SmoothPlay.mix(order, SmoothEnd.PING_PONG, 1, -1, Smooth.LOT, 0.3f))
        // back at the start: forward again
        assertEquals(SmoothMix(0, 1, 0.5f), SmoothPlay.mix(order, SmoothEnd.PING_PONG, 0, -1, Smooth.LOT, 0.5f))
    }

    @Test
    fun aHeldDrawingHoldsAndBlendsOnlyIntoTheNext() {
        // drawing 0 shown three times (3×), then drawing 1
        val order = listOf(0, 0, 0, 1)
        assertTrue(SmoothPlay.mix(order, SmoothEnd.LOOP, 0, 1, Smooth.LOT, 0.9f)!!.plain)
        assertTrue(SmoothPlay.mix(order, SmoothEnd.LOOP, 1, 1, Smooth.LOT, 0.9f)!!.plain)
        assertEquals(SmoothMix(0, 1, 0.75f), SmoothPlay.mix(order, SmoothEnd.LOOP, 2, 1, Smooth.LOT, 0.9f))
        // Ping-Pong: the last drawing blends back into the held one, which then holds (back, turning
        // round, and forward again) until its last place going forward
        assertEquals(SmoothMix(1, 0, 0.5f), SmoothPlay.mix(order, SmoothEnd.PING_PONG, 3, 1, Smooth.LITTLE, 0.5f))
        assertTrue(SmoothPlay.mix(order, SmoothEnd.PING_PONG, 2, -1, Smooth.LITTLE, 0.9f)!!.plain)
        assertTrue(SmoothPlay.mix(order, SmoothEnd.PING_PONG, 0, -1, Smooth.LITTLE, 0.9f)!!.plain)
        assertTrue(SmoothPlay.mix(order, SmoothEnd.PING_PONG, 1, 1, Smooth.LITTLE, 0.9f)!!.plain)
        assertEquals(SmoothMix(0, 1, 0.5f), SmoothPlay.mix(order, SmoothEnd.PING_PONG, 2, 1, Smooth.LITTLE, 0.9f))
    }

    @Test
    fun offAndTheEndOfASinglePassShowTheDrawingAlone() {
        val order = listOf(0, 1, 2)
        assertEquals(SmoothMix(1, 1, 0f), SmoothPlay.mix(order, SmoothEnd.LOOP, 1, 1, Smooth.OFF, 0.9f))
        assertEquals(SmoothMix(2, 2, 0f), SmoothPlay.mix(order, SmoothEnd.ONCE, 2, 1, Smooth.LOT, 0.9f))
        assertNull(SmoothPlay.mix(order, SmoothEnd.LOOP, 3, 1, Smooth.LOT, 0.9f))
        // one drawing: nothing to blend into
        assertTrue(SmoothPlay.mix(listOf(0), SmoothEnd.LOOP, 0, 1, Smooth.LOT, 0.9f)!!.plain)
    }

    @Test
    fun aSavedMovieKeepsItsDrawingsAndItsLength() {
        val mixes = SmoothPlay.movie(listOf(0, 1, 1, 2), inbetweens = 1, wraps = true)
        assertEquals(
            listOf(
                SmoothMix(0, 0, 0f), SmoothMix(0, 1, 0.5f),
                // the held drawing: alone, then blending into the next
                SmoothMix(1, 1, 0f), SmoothMix(1, 1, 0f),
                SmoothMix(1, 1, 0f), SmoothMix(1, 2, 0.5f),
                // round again into the first
                SmoothMix(2, 2, 0f), SmoothMix(2, 0, 0.5f),
            ),
            mixes,
        )
        // each drawing starts on its own beat: every (inbetweens + 1)th picture is the drawing alone
        val lot = SmoothPlay.movie(listOf(0, 1, 2), inbetweens = 3, wraps = false)
        assertEquals(12, lot.size)
        assertEquals(listOf(0, 1, 2), lot.chunked(4).map { it.first().from })
        assertTrue(lot.chunked(4).all { it.first().plain })
        // not going round: the last drawing holds
        assertTrue(lot.takeLast(4).all { it.plain })
        // Off: the movie as it always was
        assertEquals(listOf(0, 1, 2).map { SmoothMix(it, it, 0f) }, SmoothPlay.movie(listOf(0, 1, 2), 0, true))
    }

    /** P4 (B36): the saved GIF's in-betweens, fewer than the video's so it stays a sensible size. */
    @Test
    fun aSavedGifHasNoMoreThanThirtySixPicturesASecond() {
        assertEquals(2, SmoothPlay.gifInbetweens(12, Smooth.LOT))
        assertEquals(3, SmoothPlay.gifInbetweens(6, Smooth.LOT))
        assertEquals(1, SmoothPlay.gifInbetweens(18, Smooth.LOT))
        assertEquals(1, SmoothPlay.gifInbetweens(12, Smooth.LITTLE))
        assertEquals(0, SmoothPlay.gifInbetweens(12, Smooth.OFF))
        assertEquals(0, SmoothPlay.gifInbetweens(24, Smooth.LOT))
        for (fps in listOf(6, 12, 18, 24, 30)) assertTrue(fps * (SmoothPlay.gifInbetweens(fps, Smooth.LOT) + 1) <= SmoothPlay.GIF_MOST_FPS)
    }

    @Test
    fun aSavedVideoHasNoMoreThanSixtyPicturesASecond() {
        assertEquals(3, SmoothPlay.videoInbetweens(12, Smooth.LOT))
        assertEquals(3, SmoothPlay.videoInbetweens(6, Smooth.LOT))
        assertEquals(2, SmoothPlay.videoInbetweens(18, Smooth.LOT))
        assertEquals(1, SmoothPlay.videoInbetweens(18, Smooth.LITTLE))
        assertEquals(0, SmoothPlay.videoInbetweens(12, Smooth.OFF))
        assertEquals(0, SmoothPlay.videoInbetweens(60, Smooth.LOT))
        for (fps in listOf(6, 12, 18, 24, 30)) assertTrue(fps * (SmoothPlay.videoInbetweens(fps, Smooth.LOT) + 1) <= SmoothPlay.VIDEO_MOST_FPS)
    }

    @Test
    fun thePicturesAreReadAsBigAsTheyShowAndFitInMemory() {
        // shown at 1200 pixels of a 2400 canvas: read at 1200
        assertEquals(1200, SmoothPlay.pictureSide(2400, 1200f, 12))
        // zoomed in: no bigger than the canvas
        assertEquals(2400, SmoothPlay.pictureSide(2400, 5000f, 2))
        // many frames: smaller, all of them within the memory allowed
        val many = SmoothPlay.pictureSide(2400, 2400f, 100)
        assertTrue(many < 2400)
        assertTrue(4.0 * many * many * 100 <= SmoothPlay.PICTURES_MOST)
        // never tiny, nor bigger than a small canvas
        assertEquals(SmoothPlay.SMALLEST_SIDE, SmoothPlay.pictureSide(2400, 10f, 3))
        assertEquals(100, SmoothPlay.pictureSide(100, 10f, 3))
    }

    @Test
    fun aFlipBookStartsWithSmoothOff() {
        assertEquals(Smooth.OFF, Smooth.START)
        assertEquals(Smooth.OFF, Smooth.of(null))
        assertEquals(Smooth.OFF, Smooth.of("SOMETHING"))
        assertEquals(Smooth.LOT, Smooth.of("LOT"))
        assertEquals(listOf("Off", "A little", "A lot"), Smooth.entries.map { it.label })
        assertEquals(listOf(0, 1, 3), Smooth.entries.map { it.inbetweens })
    }
}
