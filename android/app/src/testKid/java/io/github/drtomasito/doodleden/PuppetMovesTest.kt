package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A3: the ready-made moves, played on each kind of character, do what their names say. */
class PuppetMovesTest {
    private val fps = 60

    private fun turnsStep(puppet: Puppet, a: Pose, b: Pose): Float {
        val ta = PuppetSolve.turns(puppet, a)
        val tb = PuppetSolve.turns(puppet, b)
        return ta.keys.maxOf { abs(PuppetMath.turn(ta.getValue(it), tb.getValue(it))) }
    }

    private fun shiftStep(a: Pose, b: Pose): Float =
        maxOf(abs(a.shift.x - b.shift.x), abs(a.shift.y - b.shift.y), abs(a.shift.stretch - b.shift.stretch), abs(PuppetMath.turn(a.shift.turn, b.shift.turn)) / 100f)

    /** How far the whole body moves from [a] to [b]: across, up and down, size, stretch, turn (degrees). */
    private fun shiftParts(a: Pose, b: Pose): List<Float> = listOf(
        abs(a.shift.x - b.shift.x), abs(a.shift.y - b.shift.y), abs(a.shift.size - b.shift.size),
        abs(a.shift.stretch - b.shift.stretch), abs(PuppetMath.turn(a.shift.turn, b.shift.turn)),
    )

    private val SHIFT_PARTS = listOf("place across", "place up", "size", "stretch", "turn")

    private fun places(puppet: Puppet, pose: Pose) = PuppetSolve.bonePlaces(puppet, pose)

    /** Every rig's moves, with the doll they are played on. */
    private fun everyMove(): List<Triple<MoveRig, Puppet, Move>> =
        MoveRig.entries.flatMap { rig -> PuppetMoves.all(rig).map { Triple(rig, PuppetMoves.doll(rig), it) } }

    @Test
    fun everyMoveLoadsForEveryKindOfCharacterItIsForAndReadsBack() {
        for (kind in MoveKind.entries) {
            for (rig in MoveRig.entries) {
                val move = PuppetMoves.move(kind, rig)
                if (rig !in PuppetMoves.rigsFor(kind)) {
                    assertNull("$kind is not for $rig", move)
                    continue
                }
                assertNotNull("$kind for $rig", move)
                move!!
                assertEquals(kind.id, move.id)
                assertEquals(kind.title, move.name)
                assertTrue("$kind for $rig has frames", move.frames.size >= 2)
                assertEquals(if (kind.loops) SmoothEnd.LOOP else SmoothEnd.ONCE, move.end)
                assertTrue(move.curve)
                assertEquals("$kind for $rig reads back", move, (Move.fromJson(move.toJson()) as PuppetRead.Ok).value)
            }
        }
        assertEquals(listOf("wave", "walk", "run", "jump", "dance", "fall_over", "karate_kick", "flap", "wag", "idle"), PuppetMoves.ORDER.map { it.id })
        // the flip book's way of writing a move is unchanged: no "curve" unless it curves
        val plain = Move("m", "M", Skeleton.TWO_LEGS, listOf(MoveFrame(Pose())))
        assertFalse(plain.toJson().contains("curve"))
        assertEquals(plain, (Move.fromJson(plain.toJson()) as PuppetRead.Ok).value)
    }

    @Test
    fun noMovePutsAJointPastItsLimitOrGivesSomethingNotANumber() {
        for ((rig, doll, move) in everyMove()) {
            for ((i, f) in move.frames.withIndex()) assertEquals("$rig ${move.id} frame $i", emptyList<String>(), PuppetSolve.pastLimits(doll, f.pose))
            for ((i, p) in PuppetPlay.pictures(doll, move, fps, if (move.end == SmoothEnd.ONCE) 1 else 2).withIndex()) {
                assertEquals("$rig ${move.id} picture $i", emptyList<String>(), PuppetSolve.pastLimits(doll, p))
                for ((bone, v) in p.directions) assertTrue("$rig ${move.id} picture $i $bone", v.isFinite())
                with(p.shift) { assertTrue("$rig ${move.id} picture $i shift", listOf(x, y, size, turn, stretch).all { it.isFinite() } && stretch > 0f) }
                for ((bone, b) in places(doll, p)) assertTrue("$rig ${move.id} picture $i $bone", b.tip.x.isFinite() && b.tip.y.isFinite())
            }
        }
    }

    @Test
    fun loopingMovesCloseAndOnceMovesEndStandingAsTheyBegan() {
        for ((rig, doll, move) in everyMove()) {
            val pictures = PuppetPlay.pictures(doll, move, fps, 2)
            val steps = pictures.zipWithNext { a, b -> turnsStep(doll, a, b) }
            val shifts = pictures.zipWithNext { a, b -> shiftStep(a, b) }
            if (move.end != SmoothEnd.ONCE) {
                // the last picture of a round runs into the first: the step across the seam is no
                // bigger than the biggest step inside one round (which leaves the seam out)
                val round = PuppetPlay.roundLength(move).toFloat()
                val inside = PuppetPlay.pictures(doll, move, fps, 1)
                val last = PuppetPlay.poseAt(doll, move, round - 1000f / fps, PuppetPlay.FOREVER)
                val first = PuppetPlay.poseAt(doll, move, 0f, PuppetPlay.FOREVER)
                assertTrue("one round's pictures stop short of the seam", inside.size >= 2 && inside.size * 1000f / fps < round + 1000f / fps)
                val bones = inside.zipWithNext { a, b -> turnsStep(doll, a, b) }.max()
                assertTrue("$rig ${move.id} seam (${turnsStep(doll, last, first)} vs $bones)", turnsStep(doll, last, first) <= bones * 1.05f + 0.2f)
                val parts = inside.zipWithNext { a, b -> shiftParts(a, b) }
                for (i in shiftParts(last, first).indices) {
                    val most = parts.maxOf { it[i] }
                    val seam = shiftParts(last, first)[i]
                    assertTrue("$rig ${move.id} seam shift ${SHIFT_PARTS[i]} ($seam vs $most)", seam <= most * 1.05f + 1e-4f)
                }
            } else {
                val start = move.frames.first().pose
                val end = move.frames.last().pose
                assertTrue("$rig ${move.id} ends as it began", turnsStep(doll, start, end) < 0.01f && shiftStep(start, end) < 1e-4f)
                assertEquals(PoseShift.HOME.copy(y = start.shift.y), start.shift)
                assertEquals("$rig ${move.id} stands on its feet", 0f, start.shift.y, 1e-3f)
                if (rig != MoveRig.ONE_PIECE) {
                    val a = PuppetSolve.angles(doll, start)
                    for (bone in doll.bones.map { it.name }.filter { PuppetSkeletons.isLimb(doll.skeleton, it) }) {
                        assertEquals("$rig ${move.id} $bone hangs down", 90f, PuppetMath.normalize(a.getValue(bone)), 0.01f)
                    }
                }
                assertEquals("played to the end, it stands as it began", 0f, turnsStep(doll, PuppetPlay.poseAt(doll, move, 1e6f), start), 0.01f)
            }
            // nothing jumps from one picture to the next (a kick snaps fastest)
            assertTrue("$rig ${move.id} smooth (${steps.max()})", steps.max() < 40f)
        }
    }

    /** How far above standing each of [bones]' tips is (character heights) through one round of [move]. */
    private fun lifts(doll: Puppet, move: Move, bones: List<String>, joint: Boolean = false): List<List<Float>> {
        val h = PuppetSolve.height(doll)
        val stand = places(doll, PuppetSkeletons.standingPose(doll.skeleton))
        return PuppetPlay.pictures(doll, move, fps).map { p ->
            val b = places(doll, p)
            bones.map { n -> ((if (joint) stand.getValue(n).joint.y else stand.getValue(n).tip.y) - (if (joint) b.getValue(n).joint.y else b.getValue(n).tip.y)) / h }
        }
    }

    private fun argMax(v: List<Float>) = v.indices.maxBy { v[it] }

    @Test
    fun walkingAndRunningOnTwoLegsTheKneesLiftInTurnAndTheArmsSwingOpposite() {
        for (rig in listOf(MoveRig.TWO_LEGS, MoveRig.WINGS)) {
            val doll = PuppetMoves.doll(rig)
            for (kind in listOf(MoveKind.WALK, MoveKind.RUN)) {
                val move = PuppetMoves.move(kind, rig)!!
                val knees = lifts(doll, move, listOf(PuppetSkeletons.LEG_LEFT_LOWER, PuppetSkeletons.LEG_RIGHT_LOWER), joint = true)
                val left = knees.map { it[0] }
                val right = knees.map { it[1] }
                val n = knees.size
                val l = argMax(left)
                val r = argMax(right)
                assertTrue("$rig $kind: each knee lifts well (${left.max()}, ${right.max()})", left.max() > 0.07f && right.max() > 0.07f)
                val apart = abs(l - r).let { minOf(it, n - it) }
                assertTrue("$rig $kind: the knees lift half a round apart ($l, $r of $n)", abs(apart - n / 2) <= n / 10 + 1)
                assertTrue("$rig $kind: one knee is down when the other is up", right[l] < 0.4f * left[l] && left[r] < 0.4f * right[r])
                // arms opposite: with the left knee up, the right hand is further out than the left one, and the other way round
                val pics = PuppetPlay.pictures(doll, move, fps)
                fun outward(p: Pose, hand: String): Float {
                    val b = places(doll, p)
                    return abs(b.getValue(hand).tip.x - b.getValue(PuppetSkeletons.BODY).joint.x)
                }
                assertTrue("$rig $kind: right arm swings with the left knee", outward(pics[l], PuppetSkeletons.ARM_RIGHT_LOWER) > outward(pics[l], PuppetSkeletons.ARM_LEFT_LOWER))
                assertTrue("$rig $kind: left arm swings with the right knee", outward(pics[r], PuppetSkeletons.ARM_LEFT_LOWER) > outward(pics[r], PuppetSkeletons.ARM_RIGHT_LOWER))
            }
        }
    }

    @Test
    fun onFourLegsTheWalkTakesEachLegInTurnAndTheRunBounds() {
        val doll = PuppetMoves.doll(MoveRig.FOUR_LEGS)
        val h = PuppetSolve.height(doll)
        val stand = PuppetSolve.bonePlaces(doll, PuppetSkeletons.standingPose(Skeleton.FOUR_LEGS))
        val ground = stand.getValue(PuppetSkeletons.BACK_LEG_1_LOWER).tip.y
        val paws = listOf(PuppetSkeletons.FRONT_LEG_1_LOWER, PuppetSkeletons.FRONT_LEG_2_LOWER, PuppetSkeletons.BACK_LEG_1_LOWER, PuppetSkeletons.BACK_LEG_2_LOWER)
        // the run: one round of pictures, each paw's height above the ground line
        val run = PuppetMoves.move(MoveKind.RUN, MoveRig.FOUR_LEGS)!!
        val pics = PuppetPlay.pictures(doll, run, fps)
        val n = pics.size
        val places = pics.map { PuppetSolve.bonePlaces(doll, it) }
        val height = places.map { pl -> paws.map { (ground - pl.getValue(it).tip.y) / h } }
        // each paw comes down onto the ground line (not hovering, not under it) and lifts well off it
        for ((i, paw) in paws.withIndex()) {
            val low = height.minOf { it[i] }
            assertTrue("$paw lands on the ground line ($low)", low in -0.01f..0.01f)
            assertTrue("$paw lifts (${height.maxOf { it[i] }})", height.maxOf { it[i] } > 0.08f)
        }
        // when each paw lands: the picture it comes down onto the ground, from well above it
        fun landing(i: Int): Int {
            val lands = (0 until n).filter { k -> height[k][i] <= 0.01f && (1..n / 4).any { b -> height[((k - b) % n + n) % n][i] > 0.03f } && height[((k - 1) % n + n) % n][i] > 0.01f }
            assertEquals("${paws[i]} lands once a round ($lands)", 1, lands.size)
            return lands.single()
        }
        val land = paws.indices.map { landing(it) }
        fun gap(a: Int, b: Int) = minOf(((a - b) % n + n) % n, ((b - a) % n + n) % n)
        for ((near, far, pair) in listOf(Triple(0, 1, "front"), Triple(2, 3, "back"))) {
            val g = gap(land[near], land[far])
            assertTrue("the $pair paws land close together but not at once (${g} of $n pictures)", g >= 2 && g <= n / 6)
        }
        val fb = gap(minOf(land[0], land[1]), minOf(land[2], land[3]))
        assertTrue("front and back land out of step ($land of $n)", fb >= n / 4)
        // the body travels up and down (a hand's breadth, not a tremble)
        val body = places.map { (ground - it.getValue(PuppetSkeletons.BODY).joint.y) / h }
        assertTrue("the body rises and falls (${body.max() - body.min()})", body.max() - body.min() > 0.1f)
        // gathered: all four paws under the body; stretched out: front paws reaching ahead of the shoulders and back paws trailing behind the hips, all off the ground
        fun x(pl: Map<String, BonePlace>, bone: String, tip: Boolean = true) = if (tip) pl.getValue(bone).tip.x else pl.getValue(bone).joint.x
        val gathered = places.indices.filter { k ->
            val pl = places[k]
            val shoulder = x(pl, PuppetSkeletons.FRONT_LEG_1_UPPER, false)
            val hip = x(pl, PuppetSkeletons.BACK_LEG_1_UPPER, false)
            paws.take(2).all { x(pl, it) < shoulder } && paws.drop(2).all { x(pl, it) > hip }
        }
        assertTrue("it gathers its paws under its body", gathered.isNotEmpty())
        val stretched = places.indices.filter { k ->
            val pl = places[k]
            val shoulder = x(pl, PuppetSkeletons.FRONT_LEG_1_UPPER, false)
            val hip = x(pl, PuppetSkeletons.BACK_LEG_1_UPPER, false)
            paws.take(2).all { x(pl, it) > shoulder + 0.05f * h } && paws.drop(2).all { x(pl, it) < hip - 0.05f * h } && height[k].all { it > 0.03f }
        }
        assertTrue("it flies stretched out", stretched.isNotEmpty())
        // the walk's pairs: near and far about half a round apart
        val walkMove = PuppetMoves.move(MoveKind.WALK, MoveRig.FOUR_LEGS)!!
        val wl = lifts(doll, walkMove, paws)
        val wn = wl.size
        val wtops = paws.indices.map { i -> argMax(wl.map { it[i] }) }
        for ((near, far) in listOf(0 to 1, 2 to 3)) {
            val g = ((wtops[near] - wtops[far]) % wn + wn) % wn
            assertTrue("the walk's ${paws[near]} and ${paws[far]} half a round apart ($wtops of $wn)", abs(g - wn / 2) <= wn / 12 + 1)
        }
        // the walk: each paw in turn (near back, near front, far back, far front), a quarter of a round apart
        val order = listOf(PuppetSkeletons.BACK_LEG_1_LOWER, PuppetSkeletons.FRONT_LEG_1_LOWER, PuppetSkeletons.BACK_LEG_2_LOWER, PuppetSkeletons.FRONT_LEG_2_LOWER)
        val lift = lifts(doll, walkMove, order)
        val tops = order.indices.map { i -> argMax(lift.map { it[i] }) }
        for (i in 1 until 4) {
            val g = ((tops[i] - tops[i - 1]) % wn + wn) % wn
            assertTrue("the walk's paws lift in turn ($tops of $wn)", abs(g - wn / 4) <= wn / 12 + 1)
        }
        for (i in order.indices) assertTrue("each paw lifts (${lift.maxOf { it[i] }})", lift.maxOf { it[i] } > 0.04f)
    }

    /** The lowest point of [pose] above the ground (character heights): its feet, or for one piece its picture. */
    private fun clearance(rig: MoveRig, doll: Puppet, pose: Pose): Float {
        val h = PuppetSolve.height(doll)
        val ground = PuppetSolve.asDrawn(doll).y
        val f = PuppetSticks.figure(doll, pose)
        if (rig == MoveRig.ONE_PIECE) return (ground - f.outline.maxOf { it.y }) / h
        val feet = f.lines.filter { "leg" in it.bone && it.bone.endsWith("_lower") }
        val stand = PuppetSticks.figure(doll, PuppetSkeletons.standingPose(doll.skeleton)).lines.filter { it.bone in feet.map { l -> l.bone } }.maxOf { it.y2 }
        return (stand - feet.maxOf { it.y2 }) / h
    }

    /** How high the character's top is (character heights above where it is standing). */
    private fun top(doll: Puppet, pose: Pose): Float {
        val h = PuppetSolve.height(doll)
        val b0 = PuppetSticks.figure(doll, if (doll.bones.size < 2) Pose() else PuppetSkeletons.standingPose(doll.skeleton)).bounds()
        val b = PuppetSticks.figure(doll, pose).bounds()
        return (b0[1] - b[1]) / h
    }

    @Test
    fun aJumpGoesDownBeforeItGoesUpLeavesTheGroundAndSquashesOnLanding() {
        for (rig in MoveRig.entries) {
            val doll = PuppetMoves.doll(rig)
            val move = PuppetMoves.move(MoveKind.JUMP, rig)!!
            val pics = PuppetPlay.pictures(doll, move, fps)
            val tops = pics.map { top(doll, it) }
            val air = pics.map { clearance(rig, doll, it) }
            val peak = argMax(air)
            val firstUp = tops.indexOfFirst { it > 0.05f }
            assertTrue("$rig: it goes up", firstUp > 0)
            assertTrue("$rig: down first (${tops.take(firstUp).min()})", tops.take(firstUp).min() < -0.05f)
            assertTrue("$rig: it leaves the ground (${air[peak]})", air[peak] > 0.3f)
            val landing = (peak until pics.size).filter { air[it] < 0.01f }
            assertTrue("$rig: it lands", landing.isNotEmpty())
            assertTrue("$rig: squashed on landing", landing.any { pics[it].shift.stretch < 0.9f })
            assertTrue("$rig: never below the ground (${air.min()})", air.min() > -0.02f)
        }
    }

    @Test
    fun fallOverLiesDownForAWhileAndAKarateKickLiftsALegWellAboveTheHip() {
        for (rig in MoveRig.entries) {
            val doll = PuppetMoves.doll(rig)
            val move = PuppetMoves.move(MoveKind.FALL_OVER, rig)!!
            val pics = PuppetPlay.pictures(doll, move, fps)
            val lying = pics.count { abs(it.shift.turn) >= 80f }
            assertTrue("$rig: it lies down at least half a second ($lying pictures)", lying >= fps / 2)
            assertEquals("$rig: and gets up again", 0f, pics.last().shift.turn, 0.01f)
        }
        for (rig in listOf(MoveRig.TWO_LEGS, MoveRig.WINGS)) {
            val doll = PuppetMoves.doll(rig)
            val kick = PuppetMoves.move(MoveKind.KARATE_KICK, rig)!!
            val leg = doll.bone(PuppetSkeletons.LEG_LEFT_UPPER)!!.length + doll.bone(PuppetSkeletons.LEG_LEFT_LOWER)!!.length
            val highest = PuppetPlay.pictures(doll, kick, fps).maxOf { p ->
                val b = places(doll, p)
                b.getValue(PuppetSkeletons.LEG_LEFT_UPPER).joint.y - b.getValue(PuppetSkeletons.LEG_LEFT_LOWER).tip.y
            }
            assertTrue("$rig: the foot goes well above the hip ($highest of a leg $leg)", highest > 0.5f * leg)
        }
        // four legs: a back leg kicks straight out behind
        val dog = PuppetMoves.doll(MoveRig.FOUR_LEGS)
        val kick = PuppetMoves.move(MoveKind.KARATE_KICK, MoveRig.FOUR_LEGS)!!
        val leg = dog.bone(PuppetSkeletons.BACK_LEG_1_UPPER)!!.length + dog.bone(PuppetSkeletons.BACK_LEG_1_LOWER)!!.length
        val back = PuppetPlay.pictures(dog, kick, fps).maxOf { p ->
            val b = places(dog, p)
            b.getValue(PuppetSkeletons.BACK_LEG_1_UPPER).joint.x - b.getValue(PuppetSkeletons.BACK_LEG_1_LOWER).tip.x
        }
        assertTrue("four legs: the paw goes far out behind ($back of $leg)", back > 0.85f * leg)
        // one piece: a spin, facing the other way for a moment, off the ground
        val one = PuppetMoves.move(MoveKind.KARATE_KICK, MoveRig.ONE_PIECE)!!
        assertTrue(PuppetPlay.pictures(PuppetMoves.doll(MoveRig.ONE_PIECE), one, fps).any { it.shift.flipped })
    }

    /** The default two-leg doll with longer legs and shorter, differently drawn arms. */
    private fun otherShape(): Puppet {
        var p = PuppetMoves.doll(MoveRig.TWO_LEGS)
        fun withBone(bone: String, joint: PuppetPoint, tip: PuppetPoint) {
            p = p.copy(bones = p.bones.map { if (it.name == bone) it.copy(joint = joint, tip = tip) else it })
        }
        for (side in listOf("left", "right")) {
            val u = p.bone("leg_${side}_upper")!!
            val l = p.bone("leg_${side}_lower")!!
            val knee = u.joint + PuppetMath.dir(u.drawnAngle) * (u.length * 1.6f)
            withBone(u.name, u.joint, knee)
            withBone(l.name, knee, knee + PuppetMath.dir(l.drawnAngle) * (l.length * 1.6f))
            val a = p.bone("arm_${side}_upper")!!
            val f = p.bone("arm_${side}_lower")!!
            val elbow = a.joint + PuppetMath.dir(if (side == "left") -30f else 210f) * (a.length * 0.7f)
            withBone(a.name, a.joint, elbow)
            withBone(f.name, elbow, elbow + PuppetMath.dir(if (side == "left") -60f else 240f) * (f.length * 0.7f))
        }
        return p
    }

    /** The pose [move] (fitted to [p] from [keys]) shows at the moment of key [i]. */
    private fun atKey(p: Puppet, move: Move, keys: List<Key>, i: Int): Pose =
        PuppetPlay.poseAt(p, move, keys.take(i).sumOf { it.millis }.toFloat(), if (move.end == SmoothEnd.ONCE) 1 else PuppetPlay.FOREVER)

    @Test
    fun theSameMoveGivesTheSameDirectionsOnCharactersOfOtherProportionsAndStandsOnTheGround() {
        val a = PuppetMoves.doll(MoveRig.TWO_LEGS)
        val b = otherShape()
        assertTrue(PuppetSolve.height(b) > PuppetSolve.height(a) * 1.1f)
        for (kind in PuppetMoves.kindsFor(a)) {
            val ma = PuppetMoves.move(kind, a)!!
            val mb = PuppetMoves.move(kind, b)!!
            // (keys added to keep either above the ground may differ; the written keys show at the same moments)
            val keys = PuppetMoves.keys(kind, MoveRig.TWO_LEGS)!!
            for (i in keys.indices) {
                val wa = PuppetSolve.angles(a, atKey(a, ma, keys, i))
                val wb = PuppetSolve.angles(b, atKey(b, mb, keys, i))
                for (bone in wa.keys.filter { PuppetSkeletons.isLimb(Skeleton.TWO_LEGS, it) }) {
                    assertEquals("$kind frame $i $bone points the same way", 0f, PuppetMath.turn(wa.getValue(bone), wb.getValue(bone)), 0.01f)
                }
            }
            // a key standing on its feet has its lowest foot on the ground, on either character
            for ((p, m) in listOf(a to ma, b to mb)) {
                val ground = PuppetSolve.bonePlaces(p, PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)).getValue(PuppetSkeletons.LEG_LEFT_LOWER).tip.y
                for ((i, k) in keys.withIndex()) {
                    val g = k.ground as? Ground.Feet ?: continue
                    val places = PuppetSolve.bonePlaces(p, atKey(p, m, keys, i))
                    val low = maxOf(places.getValue(PuppetSkeletons.LEG_LEFT_LOWER).tip.y, places.getValue(PuppetSkeletons.LEG_RIGHT_LOWER).tip.y)
                    assertEquals("$kind key $i on the ground", ground - g.lift * PuppetSolve.height(p), low, 0.5f)
                }
            }
        }
    }

    @Test
    fun theQueuePlaysWalkTwiceThenJumpWithoutAJump() {
        val doll = PuppetMoves.doll(MoveRig.TWO_LEGS)
        val walk = PuppetMoves.move(MoveKind.WALK, doll)!!
        val jump = PuppetMoves.move(MoveKind.JUMP, doll)!!
        val queue = MoveQueue(doll, listOf(QueuedMove(walk, 2), QueuedMove(jump)))
        assertEquals(2 * PuppetPlay.roundLength(walk) + PuppetPlay.roundLength(jump), queue.length)
        val pics = queue.pictures(fps)
        val steps = pics.zipWithNext { a, b -> turnsStep(doll, a, b) }
        val shifts = pics.zipWithNext { a, b -> shiftStep(a, b) }
        val seam = queue.startOf(1) * fps / 1000
        val around = (seam - 3..seam + 3)
        val elsewhere = steps.indices.filter { it !in around }
        assertTrue("no jump into the Jump (${around.maxOf { steps[it] }} vs ${elsewhere.maxOf { steps[it] }})", around.maxOf { steps[it] } <= elsewhere.maxOf { steps[it] } + 0.5f)
        assertTrue("the body doesn't jump either", around.maxOf { shifts[it] } <= elsewhere.maxOf { shifts[it] } + 0.005f)
        assertEquals(0, queue.cardAt(0f))
        assertEquals(1, queue.cardAt(queue.startOf(1) + 1f))
        assertEquals("it ends standing", 0f, turnsStep(doll, pics.last(), jump.frames.last().pose), 0.01f)
    }

    @Test
    fun eachCharacterIsOfferedTheMovesItCanDo() {
        val all = listOf(MoveKind.WAVE, MoveKind.WALK, MoveKind.RUN, MoveKind.JUMP, MoveKind.DANCE, MoveKind.FALL_OVER, MoveKind.KARATE_KICK)
        val two = PuppetMoves.doll(MoveRig.TWO_LEGS)
        assertEquals(all + MoveKind.WAG + MoveKind.IDLE, PuppetMoves.kindsFor(two))
        assertEquals(all + MoveKind.FLAP + MoveKind.WAG + MoveKind.IDLE, PuppetMoves.kindsFor(PuppetMoves.doll(MoveRig.WINGS)))
        assertEquals(all + MoveKind.WAG + MoveKind.IDLE, PuppetMoves.kindsFor(PuppetMoves.doll(MoveRig.FOUR_LEGS)))
        assertEquals(all + MoveKind.IDLE, PuppetMoves.kindsFor(PuppetMoves.doll(MoveRig.ONE_PIECE)))
        // no tail drawn: no Wag, and nothing names the tail
        val tailless = two.copy(parts = two.parts.filter { it.layer != CharacterPart.TAIL.layerName }, bones = two.bones.filter { !it.name.startsWith("tail") })
        assertEquals(all + MoveKind.IDLE, PuppetMoves.kindsFor(tailless))
        assertNull(PuppetMoves.move(MoveKind.WAG, tailless))
        for (m in PuppetMoves.forPuppet(tailless)) for (f in m.frames) assertTrue(f.pose.directions.keys.none { it.startsWith("tail") || it.startsWith("wing") })
        // wings without a picture on them don't flap
        val bare = PuppetMoves.doll(MoveRig.WINGS).let { w -> w.copy(parts = w.parts.filter { !it.layer.contains("wing", ignoreCase = true) }) }
        assertFalse(PuppetMoves.hasWings(bare))
        assertEquals(PuppetMoves.kindsFor(two).map { it.id }, PuppetMoves.forPuppet(two).map { it.id })
        // Loop on: until stopped; off: once, or a looping move for about 4 seconds
        assertEquals(PuppetPlay.FOREVER, PuppetMoves.timesToPlay(MoveKind.JUMP, true, 1600))
        assertEquals(1, PuppetMoves.timesToPlay(MoveKind.JUMP, false, 1600))
        assertEquals(3, PuppetMoves.timesToPlay(MoveKind.WALK, false, 1200))
        assertEquals(2, PuppetMoves.timesToPlay(MoveKind.IDLE, false, 2600))
        for (k in MoveKind.entries) assertEquals(k, MoveKind.byId(k.id))
    }

    @Test
    fun aCurvedMoveGlidesThroughAMiddleFrameButStopsWhereItTurnsBack() {
        val doll = PuppetMoves.doll(MoveRig.TWO_LEGS)
        val s = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)
        fun arm(a: Float) = s.with(PuppetSkeletons.ARM_LEFT_UPPER, a).with(PuppetSkeletons.ARM_LEFT_LOWER, a)
        val frames = listOf(MoveFrame(arm(90f), millis = 300), MoveFrame(arm(50f), millis = 300), MoveFrame(arm(10f), millis = 300), MoveFrame(arm(50f), millis = 300))
        val eased = Move("m", "M", Skeleton.TWO_LEGS, frames)
        val curved = eased.copy(curve = true)
        fun speedAt(m: Move, t: Float): Float {
            val a = PuppetSolve.angles(doll, PuppetPlay.poseAt(doll, m, t - 5f, PuppetPlay.FOREVER)).getValue(PuppetSkeletons.ARM_LEFT_UPPER)
            val b = PuppetSolve.angles(doll, PuppetPlay.poseAt(doll, m, t + 5f, PuppetPlay.FOREVER)).getValue(PuppetSkeletons.ARM_LEFT_UPPER)
            return abs(PuppetMath.turn(a, b)) / 10f
        }
        assertTrue("easing stops at the middle frame", speedAt(eased, 300f) < 0.01f)
        assertTrue("the curve keeps going through it (${speedAt(curved, 300f)})", speedAt(curved, 300f) > 0.08f)
        assertTrue("and stops where it turns back", speedAt(curved, 600f) < 0.01f)
        // it never goes past a frame
        for (t in 0 until 1200 step 10) {
            val a = PuppetSolve.angles(doll, PuppetPlay.poseAt(doll, curved, t.toFloat(), PuppetPlay.FOREVER)).getValue(PuppetSkeletons.ARM_LEFT_UPPER)
            assertTrue("at $t ms: $a", a in 9.99f..90.01f)
        }
        // with Smooth off it still snaps, and A lot still overshoots: the curve is only for A little
        assertEquals(50f, PuppetPlay.poseAt(doll, curved.copy(smooth = Smooth.OFF), 450f).directions.getValue(PuppetSkeletons.ARM_LEFT_UPPER), 0.01f)
        assertEquals(PuppetGlide.cubic(null, 0f, 1f, null, 1f, 1f, 1f, 0.5f), 0.5f, 1e-6f)
        assertEquals(0f, PuppetGlide.slope(0f, 1f, 0f, 1f, 1f), 0f)
    }
}
