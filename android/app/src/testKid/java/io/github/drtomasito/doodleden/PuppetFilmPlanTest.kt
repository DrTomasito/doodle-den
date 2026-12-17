package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** Animation A3: the plain rules of a saved movie: its size, how many pictures, the moment of each, its name. */
class PuppetFilmPlanTest {
    private fun move(end: SmoothEnd, vararg millis: Int) =
        Move("m", "M", Skeleton.TWO_LEGS, millis.map { MoveFrame(Pose(), millis = it) }, end)

    @Test
    fun aLoopingMoveIsSavedAsWholeRoundsOfAboutFourSeconds() {
        val walk = move(SmoothEnd.LOOP, 300, 300, 300, 300) // 1.2 s a round
        val plan = FilmPlans.forMove(walk, 2400, 1600)
        assertTrue(plan.loops)
        assertEquals(3 * 1200f, plan.totalMillis, 0f) // 3 rounds: nearest to 4 s
        assertEquals(108, plan.count) // 3.6 s at 30 a second
        assertEquals(0f, plan.timeOf(0), 0f)
        assertEquals(1200f, plan.timeOf(36), 1e-3f) // the second round starts on a picture
        // the end is left out: it is the start again, so the video loops cleanly
        assertTrue(plan.timeOf(plan.count - 1) < plan.totalMillis)
        assertEquals(plan.totalMillis / plan.count, plan.timeOf(1) - plan.timeOf(0), 1e-3f)
        // a long round is saved once; a very short one many times
        assertEquals(1, Math.round(FilmPlans.forMove(move(SmoothEnd.LOOP, 3000, 3000), 800, 600).totalMillis / 6000f))
        assertEquals(4000f, FilmPlans.forMove(move(SmoothEnd.PING_PONG, 250, 250), 800, 600).totalMillis, 0f)
        // the real Walk: whole rounds, pictures evenly spread
        val real = PuppetMoves.move(MoveKind.WALK, MoveRig.TWO_LEGS)!!
        val p = FilmPlans.forMove(real, 1000, 800)
        assertEquals(0f, p.totalMillis % PuppetPlay.roundLength(real), 0f)
        assertTrue(p.totalMillis in 3000f..5500f)
    }

    @Test
    fun aMovePlayedOnceIsSavedToItsEndAndHeld() {
        val jump = move(SmoothEnd.ONCE, 250, 170, 200, 220, 110, 230, 240, 200) // 1620 ms
        val plan = FilmPlans.forMove(jump, 1200, 900)
        assertTrue(!plan.loops)
        assertEquals(1620f + FilmPlans.HOLD_MILLIS, plan.totalMillis, 0f)
        assertEquals(68, plan.count) // 2.22 s at 30 a second, rounded up, and the end itself
        assertEquals(0f, plan.timeOf(0), 0f)
        assertEquals(1000f / 30f, plan.timeOf(1), 1e-3f)
        assertEquals("the last pictures hold the end", 1620f, plan.timeOf(plan.count - 1), 0f)
        assertEquals(1620f, plan.timeOf(60), 0f)
        assertTrue(plan.timeOf(48) < 1620f)
        // pictures go forward, never back
        for (i in 1 until plan.count) assertTrue(plan.timeOf(i) >= plan.timeOf(i - 1))
    }

    @Test
    fun sizesAreEvenTheSameShapeAndWithinTheEncodersLimits() {
        for ((w, h) in listOf(2400 to 1600, 1600 to 2400, 1280 to 800, 1001 to 777, 3 to 3, 1 to 5000, 0 to 0, 801 to 1279)) {
            val (vw, vh) = FilmPlans.size(w, h)
            assertTrue("$w x $h -> $vw x $vh even", vw % 2 == 0 && vh % 2 == 0)
            assertTrue("$w x $h -> $vw x $vh within", vw in 2..FilmPlans.MOST_SIDE && vh in 2..FilmPlans.MOST_SIDE)
            if (w >= 100 && h >= 100) assertEquals("$w x $h keeps its shape", w / h.toFloat(), vw / vh.toFloat(), 0.01f)
        }
        assertEquals(1280 to 852, FilmPlans.size(2400, 1600))
        assertEquals(852 to 1280, FilmPlans.size(1600, 2400))
        assertEquals(1280 to 800, FilmPlans.size(1280, 800))
        val plan = FilmPlans.forMove(move(SmoothEnd.LOOP, 400), 2400, 1600)
        assertEquals(1280, plan.width)
        assertEquals(852, plan.height)
        assertEquals(FilmPlans.FPS, plan.fps)
        assertTrue(plan.count <= FilmPlans.MOST_PICTURES)
        assertTrue(FilmPlans.forLength(10_000_000, false, 800, 600).count <= FilmPlans.MOST_PICTURES)
    }

    @Test
    fun theMovieIsNamedAfterTheMoveAndTheChildIsTold() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("Karate kick 2026-12-24 09.30.05.mp4", FilmPlans.fileName(1798104605000L, "Karate kick", utc))
        assertEquals("Movie 2026-12-24 09.30.05.mp4", FilmPlans.fileName(1798104605000L, "/:*", utc))
        assertEquals("Saved to Photos!", FilmPlans.message(FilmResult.SAVED))
        assertNull(FilmPlans.message(FilmResult.STOPPED))
        assertEquals("Oops, that didn't save. Try again.", FilmPlans.message(FilmResult.FAILED))
    }
}
