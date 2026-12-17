package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A1: where everything is for a pose, dragging a hand, fixing joints, mirror. */
class PuppetSolveTest {
    private val two = PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 2400, 1600)
    private val standing = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    private fun assertAngle(msg: String, expected: Float, actual: Float, tol: Float = 0.05f) =
        assertTrue("$msg: expected $expected, was $actual", abs(PuppetMath.turn(expected, actual)) <= tol)

    private fun assertNear(msg: String, expected: PuppetPoint, actual: PuppetPoint, tol: Float) =
        assertTrue("$msg: expected $expected, was $actual", expected.distanceTo(actual) <= tol)

    private fun reachOf(p: Puppet, upper: String, lower: String) = p.bone(lower)!!.tip.distanceTo(p.bone(lower)!!.joint) + p.bone(upper)!!.length

    /** The page point [r] pixels from [from] pointing [angle]. */
    private fun out(from: PuppetPoint, angle: Float, r: Float) = from + PuppetMath.dir(angle) * r

    @Test
    fun theDrawnPoseShowsItAsDrawn() {
        for (s in Skeleton.entries) {
            val p = PuppetSkeletons.defaultPuppet(s, 1200, 2000)
            val f = PuppetSolve.solve(p, PuppetSolve.drawnPose(p))
            for (b in p.bones) {
                assertNear("$s ${b.name} joint", b.joint, f.bones.getValue(b.name).joint, 0.05f)
                assertNear("$s ${b.name} tip", b.tip, f.bones.getValue(b.name).tip, 0.05f)
            }
            for (d in f.parts) {
                val box = d.part.box
                assertNear("$s ${d.part.layer} corner", PuppetPoint(box.left.toFloat(), box.top.toFloat()), d.map(0f, 0f), 0.05f)
                assertNear("$s ${d.part.layer} far corner", PuppetPoint((box.left + box.width).toFloat(), (box.top + box.height).toFloat()), d.map(box.width.toFloat(), box.height.toFloat()), 0.05f)
            }
        }
    }

    @Test
    fun onlyTheChosenFaceIsDrawn() {
        val f = PuppetSolve.solve(two, standing.copy(face = CharacterPart.FACE_SAD))
        assertEquals(CharacterPart.FACE_SAD, f.face)
        assertEquals(listOf(CharacterPart.FACE_SAD), f.parts.mapNotNull { it.part.face })
        assertEquals(two.parts.count { it.face == null } + 1, f.parts.size)
        assertEquals(CharacterPart.FACE_HAPPY, PuppetSolve.solve(two, standing).face)
        // Drawn bottom to top.
        assertEquals(f.parts.map { it.part.order }.sorted(), f.parts.map { it.part.order })
    }

    @Test
    fun aPresetPointsTheSameWayHoweverTheArmsWereDrawn() {
        // Arms drawn up (a cheer) and arms drawn down, otherwise the same character.
        fun withArms(leftAngle: Float, rightAngle: Float): Puppet {
            var p = two
            for ((side, angle) in listOf("left" to leftAngle, "right" to rightAngle)) {
                val u = p.bone("arm_${side}_upper")!!
                val l = p.bone("arm_${side}_lower")!!
                val elbow = u.joint + PuppetMath.dir(angle) * u.length
                val hand = elbow + PuppetMath.dir(angle) * l.length * 1.3f
                p = p.copy(bones = p.bones.map { b -> when (b.name) { u.name -> b.copy(tip = elbow); l.name -> b.copy(joint = elbow, tip = hand); else -> b } })
            }
            return p
        }
        val up = withArms(-60f, -120f)
        val down = withArms(80f, 100f)
        // A preset frame: body leaning a little, left arm out and up, its forearm up (a wave), right arm down.
        val wave = standing.with("body", -80f).with("arm_left_upper", -10f).with("arm_left_lower", -80f).with("arm_right_upper", 95f)
        for (p in listOf(up, down)) {
            val b = PuppetSolve.bonePlaces(p, wave)
            assertAngle("body", -80f, b.getValue("body").angle)
            assertAngle("left upper arm", -10f, b.getValue("arm_left_upper").angle)
            assertAngle("left forearm", -80f, b.getValue("arm_left_lower").angle)
            assertAngle("right upper arm", 95f, b.getValue("arm_right_upper").angle)
            // The shoulder moved with the leaning body, and the elbow is where the upper arm ends.
            assertNear("elbow", b.getValue("arm_left_upper").tip, b.getValue("arm_left_lower").joint, 0.05f)
        }
        // The two hands point the same way from their shoulders.
        val hu = PuppetSolve.bonePlaces(up, wave)
        val hd = PuppetSolve.bonePlaces(down, wave)
        assertAngle(
            "hand from shoulder",
            (hu.getValue("arm_left_lower").tip - hu.getValue("arm_left_upper").joint).angle,
            (hd.getValue("arm_left_lower").tip - hd.getValue("arm_left_upper").joint).angle,
            8f,
        )
    }

    @Test
    fun aPoseMovesInCharacterHeightsAndTheStagePlacesIt() {
        val h = PuppetSolve.height(two)
        val jump = standing.copy(placement = PuppetPlace(y = -0.5f))
        val a = PuppetSolve.bonePlaces(two, standing)
        val b = PuppetSolve.bonePlaces(two, jump)
        for (n in a.keys) assertNear("$n rises half a height", a.getValue(n).joint + PuppetPoint(0f, -0.5f * h), b.getValue(n).joint, 0.05f)
        // Placed on a stage: the anchor goes where it is put, and flipping swaps sides.
        val at = PuppetPlace(500f, 700f, 0.5f, 0f, flipped = true)
        val c = PuppetSolve.bonePlaces(two, standing, at)
        assertNear("anchor", PuppetPoint(500f, 700f), c.getValue("body").joint, 0.05f)
        assertTrue("the left hand is now on the left of the picture", c.getValue("arm_left_lower").tip.x < 500f)
        assertTrue("the right hand on the right", c.getValue("arm_right_lower").tip.x > 500f)
        // Its matrix and its inverse undo each other.
        val m = PuppetSolve.placementMatrix(two, PuppetPlace(0.1f, 0.2f, 1.3f, 33f, false), at)
        assertNear("inverse", PuppetPoint(123f, 456f), m.inverse().map(m.map(PuppetPoint(123f, 456f))), 0.01f)
        assertTrue(m.flips)
    }

    @Test
    fun aDraggedHandWithinReachIsReached() {
        val shoulder = two.bone("arm_left_upper")!!.joint
        val r = reachOf(two, "arm_left_upper", "arm_left_lower")
        var angle = -60f
        while (angle <= 90f) {
            for (k in listOf(0.45f, 0.6f, 0.8f, 0.95f)) {
                val target = out(shoulder, angle, k * r)
                val pose = PuppetSolve.reach(two, standing, "arm_left_lower", target)
                val hand = PuppetSolve.bonePlaces(two, pose).getValue("arm_left_lower").tip
                assertNear("hand at $angle°, ${k}R", target, hand, 1f)
                assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, pose))
            }
            angle += 7.5f
        }
        // The same on a flipped, turned, bigger stage: the target is page pixels.
        val at = PuppetPlace(1500f, 900f, 1.5f, 20f, flipped = true)
        val m = PuppetSolve.placementMatrix(two, PuppetPlace.HOME, at)
        for (a in listOf(-30f, 20f, 70f)) {
            val target = m.map(out(shoulder, a, 0.7f * r))
            val pose = PuppetSolve.reach(two, standing, "arm_left_lower", target, at)
            assertNear("on a stage at $a°", target, PuppetSolve.bonePlaces(two, pose, at).getValue("arm_left_lower").tip, 1f)
        }
        // A foot and a paw too.
        val hip = two.bone("leg_left_upper")!!.joint
        val legR = reachOf(two, "leg_left_upper", "leg_left_lower")
        for (a in listOf(50f, 75f, 100f)) {
            val target = out(hip, a, 0.6f * legR)
            val pose = PuppetSolve.reach(two, standing, "leg_left_lower", target)
            assertNear("foot at $a°", target, PuppetSolve.bonePlaces(two, pose).getValue("leg_left_lower").tip, 1f)
        }
        val dog = PuppetSkeletons.defaultPuppet(Skeleton.FOUR_LEGS, 2400, 1600)
        val dogStand = PuppetSkeletons.standingPose(Skeleton.FOUR_LEGS)
        val top = dog.bone("front_leg_1_upper")!!.joint
        val pawR = reachOf(dog, "front_leg_1_upper", "front_leg_1_lower")
        for (a in listOf(80f, 110f, 140f)) {
            val target = out(top, a, 0.6f * pawR)
            val pose = PuppetSolve.reach(dog, dogStand, "front_leg_1_lower", target)
            assertNear("paw at $a°", target, PuppetSolve.bonePlaces(dog, pose).getValue("front_leg_1_lower").tip, 1f)
        }
    }

    @Test
    fun outOfReachTheLimbIsStraightAndPointsAtIt() {
        val shoulder = two.bone("arm_left_upper")!!.joint
        val r = reachOf(two, "arm_left_upper", "arm_left_lower")
        for (a in listOf(-45f, 0f, 30f, 90f)) {
            val pose = PuppetSolve.reach(two, standing, "arm_left_lower", out(shoulder, a, 2f * r))
            assertAngle("upper arm at $a°", a, pose.directions.getValue("arm_left_upper"), 0.1f)
            assertAngle("forearm at $a°", a, pose.directions.getValue("arm_left_lower"), 0.1f)
        }
    }

    @Test
    fun elbowsAndKneesNeverPassTheirLimitsAllAround() {
        for (s in Skeleton.entries) {
            val p = PuppetSkeletons.defaultPuppet(s, 2400, 1600)
            val stand = PuppetSkeletons.standingPose(s)
            for (h in PuppetSkeletons.handles(s)) {
                val base = p.bone(h.chain.first())!!.joint
                val r = h.chain.sumOf { p.bone(it)!!.length.toDouble() }.toFloat()
                var dragged = stand
                for (k in listOf(0.05f, 0.3f, 0.7f, 1f, 1.5f)) {
                    var a = 0f
                    while (a < 360f) {
                        val target = out(base, a, k * r)
                        val fresh = PuppetSolve.reach(p, stand, h.bone, target)
                        assertEquals("$s ${h.bone} at $a°, ${k}R", emptyList<String>(), PuppetSolve.pastLimits(s, fresh))
                        dragged = PuppetSolve.reach(p, dragged, h.bone, target)
                        assertEquals("$s ${h.bone} dragged to $a°, ${k}R", emptyList<String>(), PuppetSolve.pastLimits(s, dragged))
                        a += 5f
                    }
                }
            }
        }
    }

    @Test
    fun aSmoothDragNeverMakesTheElbowJump() {
        val shoulder = two.bone("arm_left_upper")!!.joint
        val r = reachOf(two, "arm_left_upper", "arm_left_lower")
        var pose = standing
        var lastElbow: PuppetPoint? = null
        // Out and up, back down to 20 degrees, then a straight line in toward the shoulder and out again.
        val path = ArrayList<PuppetPoint>()
        var a = 90f
        while (a >= -60f) { path += out(shoulder, a, 0.7f * r); a -= 1f }
        while (a <= 20f) { path += out(shoulder, a, 0.7f * r); a += 1f }
        for (i in 0..100) path += out(shoulder, 20f, (0.7f - 0.4f * i / 100f) * r)
        for (i in 0..200) path += out(shoulder, 20f, (0.3f + 1.2f * i / 200f) * r)
        for (target in path) {
            pose = PuppetSolve.reach(two, pose, "arm_left_lower", target)
            val b = PuppetSolve.bonePlaces(two, pose)
            val bend = PuppetMath.turn(b.getValue("arm_left_upper").angle, b.getValue("arm_left_lower").angle)
            assertTrue("the elbow bends its own way ($bend)", bend <= 0.01f)
            val elbow = b.getValue("arm_left_lower").joint
            lastElbow?.let { assertTrue("the elbow moved ${it.distanceTo(elbow)}", it.distanceTo(elbow) < 0.1f * r) }
            lastElbow = elbow
        }
    }

    @Test
    fun aHeadTurnsWithinItsLimitAndATailCurls() {
        val neck = two.bone("head")!!.joint
        val pose = PuppetSolve.reach(two, standing, "head", out(neck, 0f, 300f))
        assertAngle("the head turns as far as it may", -60f, pose.directions.getValue("head"), 0.01f)
        val toward = PuppetSolve.reach(two, standing, "head", out(neck, -80f, 300f))
        assertAngle("the head looks toward it", -80f, toward.directions.getValue("head"))
        // A tail tip pulled a little nearer than its length curls to reach it.
        val base = two.bone("tail_1")!!.joint
        val length = listOf("tail_1", "tail_2", "tail_3").sumOf { two.bone(it)!!.length.toDouble() }.toFloat()
        for ((angle, k) in listOf(40f to 0.8f, 0f to 0.7f, 60f to 0.95f)) {
            val target = out(base, angle, k * length)
            val curled = PuppetSolve.reach(two, standing, "tail_3", target)
            assertNear("tail at $angle°", target, PuppetSolve.bonePlaces(two, curled).getValue("tail_3").tip, 1.5f)
            assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, curled))
        }
        // A wing turns toward the finger.
        val bird = PuppetSkeletons.defaultPuppet(Skeleton.WINGS, 2400, 1600)
        val wing = bird.bone("wing_left")!!.joint
        val up = PuppetSolve.reach(bird, PuppetSkeletons.standingPose(Skeleton.WINGS), "wing_left", out(wing, -50f, 200f))
        assertAngle("wing", -50f, up.directions.getValue("wing_left"))
    }

    @Test
    fun aBentLimbIsRoundAndEndsWhereItsBonesDo() {
        val pose = standing.with("arm_left_upper", 0f).with("arm_left_lower", -90f)
        val f = PuppetSolve.solve(two, pose)
        val arm = f.parts.first { it.part.layer == "Left arm" }
        assertTrue(arm is PartDraw.Bent)
        val box = arm.part.box
        fun pic(p: PuppetPoint) = arm.map(p.x - box.left, p.y - box.top)
        val b = f.bones
        assertNear("shoulder", b.getValue("arm_left_upper").joint, pic(two.bone("arm_left_upper")!!.joint), 0.5f)
        assertNear("hand", b.getValue("arm_left_lower").tip, pic(two.bone("arm_left_lower")!!.tip), 0.5f)
        // Along the arm as drawn, the picture moves without a jump (no fold).
        val from = two.bone("arm_left_upper")!!.joint
        val to = two.bone("arm_left_lower")!!.tip
        var last: PuppetPoint? = null
        for (i in 0..200) {
            val p = pic(from + (to - from) * (i / 200f))
            last?.let { assertTrue("step $i moved ${it.distanceTo(p)}", it.distanceTo(p) < (to - from).length / 200f * 3f) }
            last = p
        }
        val grid = arm.mesh(4, 6)
        assertEquals(5 * 7 * 2, grid.size)
        assertNear("mesh corner", arm.map(0f, 0f), PuppetPoint(grid[0], grid[1]), 0.001f)
        // A stiff part's matrix is the same as its map.
        val head = f.parts.first { it.part.layer == "Head" } as PartDraw.Rigid
        assertNear("rigid", head.matrix.map(10f, 20f), head.map(10f, 20f), 0.001f)
        assertEquals(9, head.matrix.androidValues().size)
    }

    @Test
    fun movingAJointMovesTheTipThatMeetsIt() {
        val elbow = two.bone("arm_left_lower")!!.joint
        val moved = PuppetSolve.moveJoint(two, "arm_left_lower", elbow + PuppetPoint(12f, -7f))
        assertNear("lower arm's joint", elbow + PuppetPoint(12f, -7f), moved.bone("arm_left_lower")!!.joint, 0.001f)
        assertNear("upper arm's tip", elbow + PuppetPoint(12f, -7f), moved.bone("arm_left_upper")!!.tip, 0.001f)
        assertEquals(two.bone("arm_left_lower")!!.tip, moved.bone("arm_left_lower")!!.tip)
        assertEquals(setOf("arm_left_lower"), moved.handPlaced)
        // A shoulder is not where the body ends: the body stays.
        val shoulder = PuppetSolve.moveJoint(moved, "arm_left_upper", PuppetPoint(1300f, 700f))
        assertEquals(two.bone("body"), shoulder.bone("body"))
        assertEquals(setOf("arm_left_lower", "arm_left_upper"), shoulder.handPlaced)
        // The part swings from the new place at once.
        val turned = PuppetSolve.bonePlaces(shoulder, standing.with("arm_left_upper", 0f))
        assertNear("from the new shoulder", PuppetPoint(1300f, 700f), turned.getValue("arm_left_upper").joint, 0.01f)
    }

    @Test
    fun mirrorSwapsSidesAndTwiceIsThePoseItself() {
        val pose = standing.with("arm_left_upper", 10f).with("arm_left_lower", -70f).with("body", -80f).with("head", -95f)
            .copy(placement = PuppetPlace(0.2f, -0.1f, 1.1f, 15f, false), face = CharacterPart.FACE_SURPRISED)
        val m = PuppetSolve.mirror(Skeleton.TWO_LEGS, pose)
        assertAngle("the right arm does what the left did", 170f, m.directions.getValue("arm_right_upper"))
        assertAngle("its forearm", -110f, m.directions.getValue("arm_right_lower"))
        assertAngle("the left arm hangs as the right did", 90f, m.directions.getValue("arm_left_upper"))
        assertAngle("the body leans the other way", -100f, m.directions.getValue("body"))
        assertEquals(-0.2f, m.placement.x, 1e-6f)
        assertEquals(-15f, m.placement.turn, 1e-6f)
        assertEquals(CharacterPart.FACE_SURPRISED, m.face)
        assertAngle("the tail stays on its side", 21f, m.directions.getValue("tail_1"))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, m))
        val back = PuppetSolve.mirror(Skeleton.TWO_LEGS, m)
        assertEquals(pose.directions.keys, back.directions.keys)
        for ((k, v) in pose.directions) assertAngle("twice: $k", v, back.directions.getValue(k), 1e-3f)
        assertEquals(pose.placement, back.placement)
        // Four legs: each near leg swaps with its far one.
        val dog = PuppetSkeletons.standingPose(Skeleton.FOUR_LEGS).with("front_leg_1_upper", 60f).with("back_leg_2_lower", 120f)
        val md = PuppetSolve.mirror(Skeleton.FOUR_LEGS, dog)
        assertEquals(60f, md.directions.getValue("front_leg_2_upper"), 0f)
        assertEquals(90f, md.directions.getValue("front_leg_1_upper"), 0f)
        assertEquals(120f, md.directions.getValue("back_leg_1_lower"), 0f)
        assertEquals(dog, PuppetSolve.mirror(Skeleton.FOUR_LEGS, md))
    }

    @Test
    fun whatHangsFromATurnedBoneTurnsWithIt() {
        val bent = PuppetSolve.turnWithChildren(Skeleton.TWO_LEGS, standing, "arm_left_upper", -30f)
        assertAngle("upper", 60f, bent.directions.getValue("arm_left_upper"))
        assertAngle("lower", 60f, bent.directions.getValue("arm_left_lower"))
        assertAngle("not the other arm", 90f, bent.directions.getValue("arm_right_upper"))
        val all = PuppetSolve.turnWithChildren(Skeleton.TWO_LEGS, standing, "body", 10f)
        for (b in PuppetSkeletons.table(Skeleton.TWO_LEGS).bones) assertAngle(b.name, b.standing + 10f, all.directions.getValue(b.name))
    }

    @Test
    fun clampingBringsAPoseWithinLimits() {
        val wrong = standing.with("arm_left_lower", 140f) // the elbow bent backward by 50 degrees
        assertEquals(listOf("arm_left_lower"), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, wrong))
        val fixed = PuppetSolve.clampToLimits(Skeleton.TWO_LEGS, wrong)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, fixed))
        assertAngle("straight", 90f, fixed.directions.getValue("arm_left_lower"))
        assertTrue(PuppetSolve.clampToLimits(Skeleton.TWO_LEGS, standing) === standing)
        val limit = Limit(-150f, 0f)
        assertFalse(limit.allows(10f))
        assertEquals("pushed past straight from inside stays straight", 0f, limit.clamp(170f, -10f), 0f)
        assertEquals("pushed past fully bent stays fully bent", -150f, limit.clamp(170f, -140f), 0f)
    }

    @Test
    fun aOnePiecePuppetIsPlacedSizedTurnedSquashedAndBounced() {
        // A flat picture 300 × 500 at (100, 50), one bone from its feet to its top.
        val flat = Puppet(
            "flat", Skeleton.TWO_LEGS, "", 1000, 800,
            listOf(Bone("body", null, PuppetPoint(250f, 550f), PuppetPoint(250f, 50f))),
            listOf(Part("Picture", "parts/Picture.png", PartBox(100, 50, 300, 500), 0, listOf("body"))),
        )
        assertEquals(500f, PuppetSolve.height(flat), 0f)
        assertEquals(flat, (Puppet.fromJson(flat.toJson()) as PuppetRead.Ok).value)
        // A two-leg move's pose plays on it: the bones it lacks are not used.
        val f = PuppetSolve.solve(flat, standing)
        assertEquals(setOf("body"), f.bones.keys)
        assertNear("as drawn", PuppetPoint(100f, 50f), f.parts.single().map(0f, 0f), 0.01f)
        // Squashed low and wide, bounced up half its height.
        val squash = PuppetSolve.solve(flat, standing.copy(placement = PuppetPlace(y = -0.5f, stretch = 0.64f)))
        val top = squash.parts.single().map(150f, 0f)
        assertNear("its top comes down to 0.8 of the way, from half a height up", PuppetPoint(250f, 550f - 250f - 0.8f * 500f), top, 0.05f)
        val side = squash.parts.single().map(0f, 500f)
        assertNear("its foot widens by 1/0.8", PuppetPoint(250f - 150f / 0.8f, 550f - 250f), side, 0.05f)
    }

    @Test
    fun aSkinFollowsTheBonesNearIt() {
        val bones = two.bones
        val box = PartBox(0, 0, 2400, 1600)
        val pic = two.copy(parts = listOf(Part("Picture", "parts/Picture.png", box, 0, bones.map { it.name }, skin = true)))
        assertEquals(pic, (Puppet.fromJson(pic.toJson()) as PuppetRead.Ok).value)
        val drawn = PuppetSolve.solve(pic, PuppetSolve.drawnPose(pic)).parts.single()
        assertTrue(drawn is PartDraw.Bent)
        for (p in listOf(PuppetPoint(10f, 20f), PuppetPoint(1200f, 800f), two.bone("arm_left_lower")!!.tip)) assertNear("as drawn", p, drawn.map(p.x, p.y), 0.05f)
        val raised = PuppetSolve.drawnPose(pic).with("arm_left_upper", -20f).with("arm_left_lower", -20f)
        val f = PuppetSolve.solve(pic, raised)
        val hand = two.bone("arm_left_lower")!!.tip
        assertNear("the hand follows its bone", f.bones.getValue("arm_left_lower").tip, f.parts.single().map(hand.x, hand.y), 1f)
        val belly = PuppetPoint(1200f, two.bone("body")!!.joint.y - 40f)
        assertNear("the belly stays", belly, f.parts.single().map(belly.x, belly.y), 1f)
    }

    @Test
    fun fallOverAndAKarateKickAreAllowed() {
        // Lying on its side: the whole character turned.
        val fallen = standing.copy(placement = PuppetPlace(turn = 90f, y = 0.3f))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, fallen))
        assertAngle("the body lies flat", 0f, PuppetSolve.bonePlaces(two, fallen).getValue("body").angle)
        // Or falling by the body itself, every limb following.
        val tipped = PuppetSolve.turnWithChildren(Skeleton.TWO_LEGS, standing, "body", -90f)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, tipped))
        // A kick: leaning away, the left leg straight out and well above level.
        val kick = standing.with("body", -100f).with("leg_left_upper", -45f).with("leg_left_lower", -45f).with("arm_right_upper", 170f).with("arm_right_lower", 170f)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, kick))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(Skeleton.TWO_LEGS, PuppetSolve.mirror(Skeleton.TWO_LEGS, kick)))
        // And a dragged foot gets there too.
        val hip = two.bone("leg_left_upper")!!.joint
        val r = reachOf(two, "leg_left_upper", "leg_left_lower")
        val target = out(hip, -40f, 1.5f * r)
        val pose = PuppetSolve.reach(two, standing, "leg_left_lower", target)
        assertAngle("kicked high", -40f, pose.directions.getValue("leg_left_upper"), 0.1f)
    }
}
