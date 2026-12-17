package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A1: gliding between poses, playing a move, a queue of moves. */
class PuppetPlayTest {
    private val standing = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    /** A pose told apart by its left upper arm alone. */
    private fun arm(angle: Float) = standing.with("arm_left_upper", angle)

    private fun armOf(p: Pose) = p.directions.getValue("arm_left_upper")

    private fun assertAngle(msg: String, expected: Float, actual: Float, tol: Float = 0.01f) =
        assertTrue("$msg: expected $expected, was $actual", abs(PuppetMath.turn(expected, actual)) <= tol)

    private fun move(end: SmoothEnd, smooth: Smooth, vararg angles: Float, millis: Int = 400) =
        Move("m", "M", Skeleton.TWO_LEGS, angles.map { MoveFrame(arm(it), millis = millis) }, end, smooth)

    @Test
    fun blendingNeverSpinsTheLongWayRound() {
        val a = standing.with("tail_1", 170f).with("body", -90f)
        val b = standing.with("tail_1", -170f).with("body", -90f)
        assertAngle("halfway", 180f, PuppetPlay.blend(a, b, 0.5f).directions.getValue("tail_1"))
        assertAngle("a quarter", 175f, PuppetPlay.blend(a, b, 0.25f).directions.getValue("tail_1"))
        // The whole character's turn too, and its place and size in a straight line.
        val p = Pose(placement = PuppetPlace(0f, 0f, 1f, 350f))
        val q = Pose(placement = PuppetPlace(1f, -2f, 2f, 10f, flipped = true), face = CharacterPart.FACE_SAD)
        val mid = PuppetPlay.blend(p, q, 0.5f)
        assertAngle("turn", 0f, mid.placement.turn)
        assertEquals(0.5f, mid.placement.x, 1e-6f)
        assertEquals(-1f, mid.placement.y, 1e-6f)
        assertEquals(1.5f, mid.placement.size, 1e-6f)
        assertEquals(0.75f, PuppetPlay.blend(Pose(), Pose(placement = PuppetPlace(stretch = 0.5f)), 0.5f).placement.stretch, 1e-6f)
        assertEquals(true, mid.placement.flipped)
        assertEquals(CharacterPart.FACE_SAD, mid.face)
        assertEquals(null, PuppetPlay.blend(p, q, 0.4f).face)
    }

    @Test
    fun smoothOffSnapsALittleEasesALotOvershootsThenSettles() {
        for (t in listOf(0f, 0.3f, 0.99f)) assertEquals(0f, PuppetPlay.ease(Smooth.OFF, t), 0f)
        var last = -1f
        var most = 0f
        for (i in 0..100) {
            val t = i / 100f
            val little = PuppetPlay.ease(Smooth.LITTLE, t)
            assertTrue("A little only goes forward", little >= last)
            last = little
            most = maxOf(most, PuppetPlay.ease(Smooth.LOT, t))
        }
        assertEquals(1f, PuppetPlay.ease(Smooth.LITTLE, 1f), 1e-6f)
        assertEquals(1f, PuppetPlay.ease(Smooth.LOT, 1f), 1e-6f)
        assertEquals(0f, PuppetPlay.ease(Smooth.LOT, 0f), 1e-6f)
        assertTrue("A lot overshoots a little ($most)", most > 1.03f && most < 1.15f)
    }

    @Test
    fun anOvershootNeverBendsAnElbowBackward() {
        // The elbow straightens from bent to straight, with A lot: the overshoot stops at straight.
        val bent = standing.with("arm_left_lower", -10f)
        val m = Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(bent, millis = 500), MoveFrame(standing, millis = 500)), SmoothEnd.ONCE, Smooth.LOT)
        for (i in 0..100) {
            val pose = PuppetPlay.poseAt(m, i * 10f)
            assertEquals("at ${i * 10} ms", emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, pose))
        }
    }

    @Test
    fun smoothOffHoldsEachFrameLikeAFlipBook() {
        val m = move(SmoothEnd.LOOP, Smooth.OFF, 0f, 30f, 60f)
        assertAngle("first", 0f, armOf(PuppetPlay.poseAt(m, 0f)))
        assertAngle("still the first", 0f, armOf(PuppetPlay.poseAt(m, 399f)))
        assertAngle("the second", 30f, armOf(PuppetPlay.poseAt(m, 400f)))
        assertAngle("the third", 60f, armOf(PuppetPlay.poseAt(m, 1199f)))
        assertAngle("round again", 0f, armOf(PuppetPlay.poseAt(m, 1200f, PuppetPlay.FOREVER)))
    }

    @Test
    fun aLoopingMovesLastPictureRunsIntoItsFirst() {
        for (smooth in listOf(Smooth.LITTLE, Smooth.LOT)) {
            val m = move(SmoothEnd.LOOP, smooth, 0f, 40f, 80f)
            assertEquals(1200, PuppetPlay.roundLength(m))
            // Just before the round ends it is all but the first frame again, and it ends there.
            assertAngle("$smooth: the seam", 0f, armOf(PuppetPlay.poseAt(m, 1199.9f)), 0.5f)
            assertAngle("$smooth: it ends where it starts", 0f, armOf(PuppetPlay.poseAt(m, 1200f)))
            assertEquals(PuppetPlay.endPose(m), PuppetPlay.poseAt(m, 5000f))
            // Round and round, no jump anywhere (2 ms apart, never more than two degrees).
            var last = armOf(PuppetPlay.poseAt(m, 0f, PuppetPlay.FOREVER))
            var t = 2f
            while (t < 3000f) {
                val now = armOf(PuppetPlay.poseAt(m, t, PuppetPlay.FOREVER))
                assertTrue("$smooth at $t: from $last to $now", abs(PuppetMath.turn(last, now)) < 2f)
                last = now
                t += 2f
            }
        }
    }

    @Test
    fun pingPongVisitsOneTwoThreeTwo() {
        val m = move(SmoothEnd.PING_PONG, Smooth.OFF, 10f, 20f, 30f)
        assertEquals(listOf(0, 1, 2, 1), PuppetPlay.visits(m))
        assertEquals(1600, PuppetPlay.roundLength(m))
        val seen = (0 until 8).map { armOf(PuppetPlay.poseAt(m, it * 400f + 1f, PuppetPlay.FOREVER)) }
        assertEquals(listOf(10f, 20f, 30f, 20f, 10f, 20f, 30f, 20f), seen)
        assertEquals(listOf(0, 1), PuppetPlay.visits(move(SmoothEnd.PING_PONG, Smooth.OFF, 1f, 2f)))
        assertEquals(listOf(0, 1, 2), PuppetPlay.visits(move(SmoothEnd.LOOP, Smooth.OFF, 1f, 2f, 3f)))
        // Gliding, Ping-Pong comes back from the third frame toward the second.
        val glide = move(SmoothEnd.PING_PONG, Smooth.LITTLE, 10f, 20f, 30f)
        assertAngle("halfway back", 25f, armOf(PuppetPlay.poseAt(glide, 1000f)))
    }

    @Test
    fun aMovePlayedOnceHoldsItsLastFrame() {
        val m = move(SmoothEnd.ONCE, Smooth.LITTLE, 0f, 40f, 80f)
        assertEquals(1200, PuppetPlay.length(m))
        assertAngle("halfway into the second", 20f, armOf(PuppetPlay.poseAt(m, 200f)))
        assertAngle("the last frame holds", 80f, armOf(PuppetPlay.poseAt(m, 1000f)))
        assertAngle("and stays", 80f, armOf(PuppetPlay.poseAt(m, 9000f)))
        // Played twice, its last frame glides back to the first in between.
        assertAngle("between the two", 40f, armOf(PuppetPlay.poseAt(m, 1000f, times = 2)))
        assertEquals(2400, PuppetPlay.length(m, 2))
        assertEquals(Int.MAX_VALUE, PuppetPlay.length(m, PuppetPlay.FOREVER))
    }

    @Test
    fun frameSpeedsSetTheTime() {
        val m = Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(arm(0f), FrameSpeed.SLOW), MoveFrame(arm(10f), FrameSpeed.NORMAL), MoveFrame(arm(20f), FrameSpeed.FAST)), SmoothEnd.ONCE, Smooth.OFF)
        assertEquals(FrameSpeed.SLOW.millis + FrameSpeed.NORMAL.millis + FrameSpeed.FAST.millis, PuppetPlay.length(m))
        assertTrue(FrameSpeed.SLOW.millis > FrameSpeed.NORMAL.millis && FrameSpeed.NORMAL.millis > FrameSpeed.FAST.millis)
        assertAngle("the second starts after the slow one", 10f, armOf(PuppetPlay.poseAt(m, FrameSpeed.SLOW.millis + 1f)))
    }

    @Test
    fun picturesComeAtASteadyRate() {
        val loop = move(SmoothEnd.LOOP, Smooth.LITTLE, 0f, 40f, 80f)
        val pics = PuppetPlay.pictures(loop, 10)
        assertEquals("a loop leaves out its end, which is its start", 12, pics.size)
        assertEquals(PuppetPlay.poseAt(loop, 100f), pics[1])
        assertEquals(13, PuppetPlay.pictures(move(SmoothEnd.ONCE, Smooth.LITTLE, 0f, 40f, 80f), 10).size)
        assertEquals(36, PuppetPlay.pictures(loop, 30).size)
        assertEquals(72, PuppetPlay.pictures(loop, 30, times = 2).size)
    }

    @Test
    fun aQueuePlaysEachMoveItsTimesBlendsAndEnds() {
        val first = move(SmoothEnd.LOOP, Smooth.LITTLE, 0f, 40f, 80f) // 1200 ms a round
        val second = move(SmoothEnd.ONCE, Smooth.LITTLE, 120f, 160f).copy(id = "second") // 800 ms
        val q = MoveQueue(listOf(QueuedMove(first, 2), QueuedMove(second, 1)))
        assertEquals(3200, q.length)
        assertEquals(2400, q.startOf(1))
        assertEquals(0, q.cardAt(0f))
        assertEquals(0, q.cardAt(2399f))
        assertEquals(1, q.cardAt(2400f))
        assertEquals(-1, q.cardAt(3200f))
        // The first move plays twice: the same pose a round apart.
        assertEquals(q.poseAt(300f), q.poseAt(1500f))
        // It blends into the second: at the switch it is where the first ended, then on into the second.
        assertAngle("the switch", 0f, armOf(q.poseAt(2400f)))
        val during = armOf(q.poseAt(2400f + PuppetPlay.BLEND_MILLIS / 2f))
        assertTrue("blending ($during)", during > 1f && during < 125f)
        assertEquals(PuppetPlay.poseAt(second, 500f), q.poseAt(2900f))
        // No jump anywhere, and it says when it is over.
        var last = armOf(q.poseAt(0f))
        var t = 5f
        while (t <= 3300f) {
            val now = armOf(q.poseAt(t))
            assertTrue("at $t: from $last to $now", abs(PuppetMath.turn(last, now)) < 5f)
            last = now
            t += 5f
        }
        assertTrue(q.isOver(3200f))
        assertTrue(!q.isOver(3199f))
        assertAngle("it ends on the second's last frame", 160f, armOf(q.poseAt(99999f)))
        assertEquals(q.pictures(10).size, 33)
        // Empty, or a move with no frames, plays nothing.
        val empty = MoveQueue(listOf(QueuedMove(Move("e", "E", Skeleton.TWO_LEGS, emptyList()), 3)))
        assertEquals(0, empty.length)
        assertTrue(empty.isOver(0f))
        assertEquals(emptyList<Pose>(), empty.pictures(30))
    }

    @Test
    fun switchingMovesWhilePlayingCrossfades() {
        val from = arm(0f)
        val to = arm(90f)
        assertAngle("at the switch", 0f, armOf(PuppetPlay.crossfade(from, to, 0f, Skeleton.TWO_LEGS)))
        assertAngle("halfway", 45f, armOf(PuppetPlay.crossfade(from, to, PuppetPlay.BLEND_MILLIS / 2f, Skeleton.TWO_LEGS)))
        assertEquals(to, PuppetPlay.crossfade(from, to, PuppetPlay.BLEND_MILLIS.toFloat(), Skeleton.TWO_LEGS))
    }
}
