package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A1: gliding between poses, playing a move, a queue of moves. */
class PuppetPlayTest {
    private val two = PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 2400, 1600)
    private val standing = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    /** A pose told apart by its left upper arm (its forearm following it, so the elbow stays straight). */
    private fun arm(angle: Float) = standing.with("arm_left_upper", angle).with("arm_left_lower", angle)

    private fun armOf(p: Pose) = p.directions.getValue("arm_left_upper")

    private fun assertAngle(msg: String, expected: Float, actual: Float, tol: Float = 0.01f) =
        assertTrue("$msg: expected $expected, was $actual", abs(PuppetMath.turn(expected, actual)) <= tol)

    private fun move(end: SmoothEnd, smooth: Smooth, vararg angles: Float, millis: Int = 400) =
        Move("m", "M", Skeleton.TWO_LEGS, angles.map { MoveFrame(arm(it), millis = millis) }, end, smooth)

    /** The biggest change of any bone's turn between [poses] next to each other. */
    private fun biggestStep(poses: List<Pose>): Float {
        var worst = 0f
        var last: Map<String, Float>? = null
        for (p in poses) {
            val t = PuppetSolve.turns(two, p)
            last?.let { l -> for ((k, v) in t) worst = maxOf(worst, abs(PuppetMath.turn(l.getValue(k), v))) }
            last = t
        }
        return worst
    }

    @Test
    fun blendingAnUnlimitedTurnNeverSpinsTheLongWayRound() {
        val a = Pose(mapOf("body" to 170f))
        val b = Pose(mapOf("body" to -170f))
        assertAngle("halfway", 180f, PuppetPlay.blend(two, a, b, 0.5f).directions.getValue("body"))
        assertAngle("a quarter", 175f, PuppetPlay.blend(two, a, b, 0.25f).directions.getValue("body"))
        val p = Pose(shift = PoseShift(0f, 0f, 1f, 350f))
        val q = Pose(shift = PoseShift(1f, -2f, 2f, 10f, flipped = true, stretch = 0.5f), face = CharacterPart.FACE_SAD)
        val mid = PuppetPlay.blend(two, p, q, 0.5f)
        assertAngle("turn", 0f, mid.shift.turn)
        assertEquals(0.5f, mid.shift.x, 1e-6f)
        assertEquals(-1f, mid.shift.y, 1e-6f)
        assertEquals(1.5f, mid.shift.size, 1e-6f)
        assertEquals(0.75f, mid.shift.stretch, 1e-6f)
        assertEquals(true, mid.shift.flipped)
        assertEquals(CharacterPart.FACE_SAD, mid.face)
        assertEquals(null, PuppetPlay.blend(two, p, q, 0.4f).face)
    }

    @Test
    fun blendingGoesThroughWhatALimitAllowsAndNeverPops() {
        // Review 1: the elbow from straight to folded the far way round (both frames legal).
        val a = standing.with("arm_left_upper", 90f).with("arm_left_lower", 90f)
        val b = standing.with("arm_left_upper", -80f).with("arm_left_lower", -170f)
        val glide = (0..100).map { PuppetPlay.blend(two, a, b, it / 100f) }
        assertTrue("no pop (${biggestStep(glide)})", biggestStep(glide) < 3f)
        for (p in glide) assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, p))
        assertAngle("the elbow ends folded", -90f, PuppetSolve.turns(two, glide.last()).getValue("arm_left_lower"))
        // A jumping jack: both arms from down to straight up (180 degrees), out to the sides, not across the chest.
        val down = standing
        val up = standing.with("arm_left_upper", -85f).with("arm_left_lower", -85f).with("arm_right_upper", -95f).with("arm_right_lower", -95f)
        val jack = (0..100).map { PuppetPlay.blend(two, down, up, it / 100f) }
        assertTrue("no pop (${biggestStep(jack)})", biggestStep(jack) < 3f)
        val half = PuppetSolve.angles(two, jack[50])
        assertAngle("the left arm halfway is out to the side", 2.5f, half.getValue("arm_left_upper"), 1f)
        assertAngle("the right arm halfway is out to its side", 177.5f, half.getValue("arm_right_upper"), 1f)
        // An overshooting move straightening an elbow stops at straight.
        val bent = standing.with("arm_left_lower", -10f)
        val m = Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(bent, millis = 500), MoveFrame(standing, millis = 500)), SmoothEnd.ONCE, Smooth.LOT)
        for (i in 0..100) assertEquals("at ${i * 10} ms", emptyList<String>(), PuppetSolve.pastLimits(two, PuppetPlay.poseAt(two, m, i * 10f)))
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
    fun smoothOffHoldsEachFrameLikeAFlipBook() {
        val m = move(SmoothEnd.LOOP, Smooth.OFF, 0f, 30f, 60f)
        assertAngle("first", 0f, armOf(PuppetPlay.poseAt(two, m, 0f)))
        assertAngle("still the first", 0f, armOf(PuppetPlay.poseAt(two, m, 399f)))
        assertAngle("the second", 30f, armOf(PuppetPlay.poseAt(two, m, 400f)))
        assertAngle("the third", 60f, armOf(PuppetPlay.poseAt(two, m, 1199f)))
        assertAngle("round again", 0f, armOf(PuppetPlay.poseAt(two, m, 1200f, PuppetPlay.FOREVER)))
    }

    @Test
    fun aWholeBodyPresetPlaysEveryBoneAsWritten() {
        // A wave with the body leaning, the head tilting and both arms moving.
        val f1 = standing.with("body", -8f).with("head", 10f).with("arm_left_upper", -10f).with("arm_left_lower", -80f).with("arm_right_upper", 100f).with("arm_right_lower", 120f)
        val f2 = standing.with("body", 8f).with("head", -10f).with("arm_left_upper", 0f).with("arm_left_lower", -120f).with("arm_right_upper", 80f).with("arm_right_lower", 100f)
        val wave = Move("wave", "Wave", Skeleton.TWO_LEGS, listOf(MoveFrame(f1), MoveFrame(f2)), SmoothEnd.LOOP, Smooth.OFF)
        for ((t, frame) in listOf(0f to f1, 400f to f2)) {
            val want = PuppetSolve.angles(two, frame)
            val got = PuppetSolve.angles(two, PuppetPlay.poseAt(two, wave, t))
            for (b in two.bones) assertAngle("${b.name} at $t", want.getValue(b.name), got.getValue(b.name))
        }
        // A frame bending an elbow backward plays with the elbow straight (playing keeps to the limits).
        val backward = Move("b", "B", Skeleton.TWO_LEGS, listOf(MoveFrame(standing.with("arm_right_upper", 100f))), SmoothEnd.ONCE, Smooth.OFF)
        assertAngle("clamped straight", 0f, PuppetSolve.turns(two, PuppetPlay.poseAt(two, backward, 0f)).getValue("arm_right_lower"))
        // Gliding, halfway: every bone's turn halfway between, within its limit.
        val glide = wave.copy(smooth = Smooth.LITTLE)
        val mid = PuppetSolve.turns(two, PuppetPlay.poseAt(two, glide, 200f))
        val t1 = PuppetSolve.turns(two, f1)
        val t2 = PuppetSolve.turns(two, f2)
        for (b in two.bones) assertAngle("${b.name} halfway", PuppetMath.lerpAngle(t1.getValue(b.name), t2.getValue(b.name), 0.5f), mid.getValue(b.name), 0.05f)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, PuppetPlay.poseAt(two, glide, 200f)))
    }

    @Test
    fun aLoopingMovesLastPictureRunsIntoItsFirst() {
        for (smooth in listOf(Smooth.LITTLE, Smooth.LOT)) {
            // Two bones moving: the arm, and the body leaning with it.
            val m = Move(
                "m", "M", Skeleton.TWO_LEGS,
                listOf(0f, 40f, 80f).map { MoveFrame(arm(it).with("body", it / 8f), millis = 400) },
                SmoothEnd.LOOP, smooth,
            )
            assertEquals(1200, PuppetPlay.roundLength(m))
            assertAngle("$smooth: the seam", 0f, armOf(PuppetPlay.poseAt(two, m, 1199.9f)), 0.5f)
            assertAngle("$smooth: it ends where it starts", 0f, armOf(PuppetPlay.poseAt(two, m, 1200f)))
            assertEquals(PuppetPlay.endPose(two, m), PuppetPlay.poseAt(two, m, 5000f))
            val round = (0..1500).map { PuppetPlay.poseAt(two, m, it * 2f, PuppetPlay.FOREVER) }
            assertTrue("$smooth: no jump (${biggestStep(round)})", biggestStep(round) < 2f)
        }
    }

    @Test
    fun pingPongVisitsOneTwoThreeTwo() {
        val m = move(SmoothEnd.PING_PONG, Smooth.OFF, 10f, 20f, 30f)
        assertEquals(listOf(0, 1, 2, 1), PuppetPlay.visits(m))
        assertEquals(1600, PuppetPlay.roundLength(m))
        val seen = (0 until 8).map { armOf(PuppetPlay.poseAt(two, m, it * 400f + 1f, PuppetPlay.FOREVER)) }
        for ((i, want) in listOf(10f, 20f, 30f, 20f, 10f, 20f, 30f, 20f).withIndex()) assertAngle("visit $i", want, seen[i])
        assertEquals(listOf(0, 1), PuppetPlay.visits(move(SmoothEnd.PING_PONG, Smooth.OFF, 1f, 2f)))
        assertEquals(listOf(0, 1, 2), PuppetPlay.visits(move(SmoothEnd.LOOP, Smooth.OFF, 1f, 2f, 3f)))
        val glide = move(SmoothEnd.PING_PONG, Smooth.LITTLE, 10f, 20f, 30f)
        assertAngle("halfway back", 25f, armOf(PuppetPlay.poseAt(two, glide, 1000f)))
    }

    @Test
    fun aMovePlayedOnceHoldsItsLastFrame() {
        val m = move(SmoothEnd.ONCE, Smooth.LITTLE, 0f, 40f, 80f)
        assertEquals(1200, PuppetPlay.length(m))
        assertAngle("halfway into the second", 20f, armOf(PuppetPlay.poseAt(two, m, 200f)))
        assertAngle("the last frame holds", 80f, armOf(PuppetPlay.poseAt(two, m, 1000f)))
        assertAngle("and stays", 80f, armOf(PuppetPlay.poseAt(two, m, 9000f)))
        assertAngle("between the two", 40f, armOf(PuppetPlay.poseAt(two, m, 1000f, times = 2)))
        assertEquals(2400, PuppetPlay.length(m, 2))
        assertEquals(Int.MAX_VALUE, PuppetPlay.length(m, PuppetPlay.FOREVER))
    }

    @Test
    fun frameSpeedsSetTheTime() {
        val m = Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(arm(0f), FrameSpeed.SLOW), MoveFrame(arm(10f), FrameSpeed.NORMAL), MoveFrame(arm(20f), FrameSpeed.FAST)), SmoothEnd.ONCE, Smooth.OFF)
        assertEquals(FrameSpeed.SLOW.millis + FrameSpeed.NORMAL.millis + FrameSpeed.FAST.millis, PuppetPlay.length(m))
        assertTrue(FrameSpeed.SLOW.millis > FrameSpeed.NORMAL.millis && FrameSpeed.NORMAL.millis > FrameSpeed.FAST.millis)
        assertAngle("the second starts after the slow one", 10f, armOf(PuppetPlay.poseAt(two, m, FrameSpeed.SLOW.millis + 1f)))
    }

    @Test
    fun picturesComeAtASteadyRate() {
        val loop = move(SmoothEnd.LOOP, Smooth.LITTLE, 0f, 40f, 80f)
        val pics = PuppetPlay.pictures(two, loop, 10)
        assertEquals("a loop leaves out its end, which is its start", 12, pics.size)
        assertEquals(PuppetPlay.poseAt(two, loop, 100f), pics[1])
        assertEquals(13, PuppetPlay.pictures(two, move(SmoothEnd.ONCE, Smooth.LITTLE, 0f, 40f, 80f), 10).size)
        assertEquals(36, PuppetPlay.pictures(two, loop, 30).size)
        assertEquals(72, PuppetPlay.pictures(two, loop, 30, times = 2).size)
    }

    @Test
    fun aQueuePlaysEachMoveItsTimesBlendsAndEnds() {
        val first = move(SmoothEnd.LOOP, Smooth.LITTLE, 0f, 40f, 80f) // 1200 ms a round
        val second = move(SmoothEnd.ONCE, Smooth.LITTLE, 120f, 160f).copy(id = "second") // 800 ms
        val q = MoveQueue(two, listOf(QueuedMove(first, 2), QueuedMove(second, 1)))
        assertEquals(3200, q.length)
        assertEquals(2400, q.startOf(1))
        assertEquals(0, q.cardAt(0f))
        assertEquals(0, q.cardAt(2399f))
        assertEquals(1, q.cardAt(2400f))
        assertEquals(-1, q.cardAt(3200f))
        assertEquals(q.poseAt(300f), q.poseAt(1500f))
        assertAngle("the switch", 0f, armOf(q.poseAt(2400f)))
        val during = armOf(q.poseAt(2400f + PuppetPlay.BLEND_MILLIS / 2f))
        assertTrue("blending ($during)", during > 1f && during < 125f)
        assertEquals(PuppetPlay.poseAt(two, second, 500f), q.poseAt(2900f))
        val all = (0..660).map { q.poseAt(it * 5f) }
        assertTrue("no jump (${biggestStep(all)})", biggestStep(all) < 5f)
        assertTrue(q.isOver(3200f))
        assertTrue(!q.isOver(3199f))
        assertAngle("it ends on the second's last frame", 160f, armOf(q.poseAt(99999f)))
        assertEquals(33, q.pictures(10).size)
        val empty = MoveQueue(two, listOf(QueuedMove(Move("e", "E", Skeleton.TWO_LEGS, emptyList()), 3)))
        assertEquals(0, empty.length)
        assertTrue(empty.isOver(0f))
        assertEquals(emptyList<Pose>(), empty.pictures(30))
    }

    @Test
    fun aCardShorterThanTheBlendDoesNotPop() {
        // Review 3: a 100 ms card between two long ones.
        fun hold(id: String, angle: Float, ms: Int) = Move(id, id, Skeleton.TWO_LEGS, listOf(MoveFrame(arm(angle), millis = ms)), SmoothEnd.ONCE, Smooth.LITTLE)
        val q = MoveQueue(two, listOf(QueuedMove(hold("a", 0f, 1000)), QueuedMove(hold("b", 120f, 100)), QueuedMove(hold("c", 150f, 1000))))
        val steps = (0..2100).map { q.poseAt(it.toFloat()) }
        assertTrue("no pop (${biggestStep(steps)})", biggestStep(steps) < 3f)
        assertAngle("the short card is reached by its end", 120f, armOf(q.poseAt(1099.9f)), 0.5f)
    }

    @Test
    fun aLoopingQueueWrapsWithoutAJump() {
        val walk = move(SmoothEnd.LOOP, Smooth.LITTLE, 0f, 40f)
        val stop = move(SmoothEnd.ONCE, Smooth.LITTLE, 100f, 120f).copy(id = "stop")
        val q = MoveQueue(two, listOf(QueuedMove(walk, 1), QueuedMove(stop, 1)), loops = true)
        assertEquals(1600, q.length)
        assertTrue("a looping row is never over", !q.isOver(99999f))
        assertEquals(0, q.cardAt(1600f + 10f))
        val laps = (0..1000).map { q.poseAt(it * 4f) }
        assertTrue("no jump at the wrap (${biggestStep(laps)})", biggestStep(laps) < 5f)
        assertAngle("it starts again from where it ended", 120f, armOf(q.poseAt(1600f)), 0.5f)
        assertEquals("pictures leave out the end, which is the start", 16, q.pictures(10).size)
        // Not looping: the first round starts without a blend.
        assertAngle("first round", 0f, armOf(q.poseAt(0f)))
    }

    @Test
    fun switchingMovesWhilePlayingCrossfades() {
        val from = arm(0f)
        val to = arm(90f)
        assertAngle("at the switch", 0f, armOf(PuppetPlay.crossfade(two, from, to, 0f)))
        assertAngle("halfway", 45f, armOf(PuppetPlay.crossfade(two, from, to, PuppetPlay.BLEND_MILLIS / 2f)))
        assertEquals(to, PuppetPlay.crossfade(two, from, to, PuppetPlay.BLEND_MILLIS.toFloat()))
    }
}
