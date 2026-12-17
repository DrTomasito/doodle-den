package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A3: the flowing curve through a move's frames (Move.curve, PuppetGlide), with frames of different lengths, Ping-Pong, and very short moves. */
class PuppetGlideTest {
    private val doll = PuppetMoves.doll(MoveRig.TWO_LEGS)
    private val stand = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    private fun arm(a: Float) = stand.with(PuppetSkeletons.ARM_LEFT_UPPER, a).with(PuppetSkeletons.ARM_LEFT_LOWER, a)

    private fun move(end: SmoothEnd, vararg frames: Pair<Float, Int>) =
        Move("m", "M", Skeleton.TWO_LEGS, frames.map { (a, ms) -> MoveFrame(arm(a), millis = ms) }, end, Smooth.LITTLE, curve = true)

    private fun armAt(m: Move, t: Float, times: Int = PuppetPlay.FOREVER) =
        PuppetSolve.angles(doll, PuppetPlay.poseAt(doll, m, t, times)).getValue(PuppetSkeletons.ARM_LEFT_UPPER)

    private fun speedAt(m: Move, t: Float, times: Int = PuppetPlay.FOREVER) = abs(PuppetMath.turn(armAt(m, t - 5f, times), armAt(m, t + 5f, times))) / 10f

    @Test
    fun framesOfDifferentLengthsGlideAtTheRightSpeed() {
        // the same speed all along (10 degrees per 100 ms) through frames of 100, 400 and 100 ms:
        // between the middle frames it goes in a straight line in time, not faster in the short ones
        assertEquals(200f, PuppetGlide.cubic(0f, 100f, 500f, 600f, 100f, 400f, 100f, 0.25f), 1e-3f)
        assertEquals(300f, PuppetGlide.cubic(0f, 100f, 500f, 600f, 100f, 400f, 100f, 0.5f), 1e-3f)
        val m = move(SmoothEnd.ONCE, 90f to 100, 80f to 400, 40f to 100, 30f to 300)
        for ((t, a) in listOf(100f to 80f, 200f to 70f, 300f to 60f, 400f to 50f, 500f to 40f)) assertEquals("at $t ms", a, armAt(m, t, 1), 0.05f)
        // a slope through a frame weighs the longer side less (Fritsch-Butland): a short fast frame
        // beside a long slow one leaves the long one gliding gently, never past the frames
        val uneven = move(SmoothEnd.ONCE, 90f to 600, 80f to 100, 20f to 600, 20f to 300)
        for (t in 0..1300 step 10) assertTrue("at $t ms: ${armAt(uneven, t.toFloat(), 1)}", armAt(uneven, t.toFloat(), 1) in 19.99f..90.01f)
        for (t in 0 until 600 step 10) assertTrue("going one way only at $t ms", armAt(uneven, t + 10f, 1) <= armAt(uneven, t.toFloat(), 1) + 1e-3f)
    }

    @Test
    fun pingPongGlidesThereAndBackStoppingOnlyAtTheEnds() {
        val m = move(SmoothEnd.PING_PONG, 90f to 300, 50f to 300, 10f to 300)
        assertEquals(1200, PuppetPlay.roundLength(m))
        for ((t, a) in listOf(0f to 90f, 300f to 50f, 600f to 10f, 900f to 50f, 1200f to 90f)) assertEquals("at $t ms", a, armAt(m, t), 0.05f)
        assertTrue("through the middle frame going (${speedAt(m, 300f)})", speedAt(m, 300f) > 0.08f)
        assertTrue("and coming back (${speedAt(m, 900f)})", speedAt(m, 900f) > 0.08f)
        assertTrue("it stops where it turns back", speedAt(m, 600f) < 0.01f)
        assertTrue("and at the start, where it turns back again", speedAt(m, 1200f) < 0.01f)
        // back the way it came: the same at the same distance from the far end
        for (x in listOf(50f, 150f, 250f, 400f)) assertEquals("$x ms either side of the far end", armAt(m, 600f - x), armAt(m, 600f + x), 0.05f)
        for (t in 0..2400 step 10) assertTrue("never past the ends at $t ms", armAt(m, t.toFloat()) in 9.99f..90.01f)
    }

    @Test
    fun movesOfOneFrameAndOfTwoFramesPlay() {
        for (end in SmoothEnd.entries) {
            val one = move(end, 40f to 300)
            for (t in listOf(0f, 100f, 299f, 300f, 5000f)) assertEquals("$end one frame at $t ms", 40f, armAt(one, t, 1), 0.01f)
            assertEquals(40f, armAt(one, 150f), 0.01f)
            assertTrue(PuppetPlay.pictures(doll, one, 30, 2).isNotEmpty())
        }
        // two frames: there in an eased glide, and (looping) back the same way
        val loop = move(SmoothEnd.LOOP, 90f to 300, 30f to 300)
        assertEquals(60f, armAt(loop, 150f), 0.05f)
        assertEquals(30f, armAt(loop, 300f), 0.05f)
        assertEquals(60f, armAt(loop, 450f), 0.05f)
        assertTrue("it eases into each end", speedAt(loop, 300f) < 0.01f && speedAt(loop, 600f) < 0.01f)
        val once = move(SmoothEnd.ONCE, 90f to 300, 30f to 300)
        assertEquals(90f, armAt(once, 0f, 1), 0.05f)
        assertEquals(60f, armAt(once, 150f, 1), 0.05f)
        assertEquals("it stays at its end", 30f, armAt(once, 450f, 1), 0.05f)
        assertEquals(30f, armAt(once, 5000f, 1), 0.05f)
        val pp = move(SmoothEnd.PING_PONG, 90f to 300, 30f to 300)
        assertEquals(60f, armAt(pp, 450f), 0.05f)
    }
}
