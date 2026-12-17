package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Animation A1: where everything is for a pose, dragging a hand, fixing joints, mirror, limits. */
class PuppetSolveTest {
    private val two = PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 2400, 1600)
    private val standing = PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)

    private fun assertAngle(msg: String, expected: Float, actual: Float, tol: Float = 0.05f) =
        assertTrue("$msg: expected $expected, was $actual", abs(PuppetMath.turn(expected, actual)) <= tol)

    private fun assertNear(msg: String, expected: PuppetPoint, actual: PuppetPoint, tol: Float) =
        assertTrue("$msg: expected $expected, was $actual", expected.distanceTo(actual) <= tol)

    private fun reachOf(p: Puppet, upper: String, lower: String) = p.bone(lower)!!.length + p.bone(upper)!!.length

    /** The point [r] pixels from [from] pointing [angle]. */
    private fun out(from: PuppetPoint, angle: Float, r: Float) = from + PuppetMath.dir(angle) * r

    /** [p] with [bone]'s joint and tip replaced. */
    private fun withBone(p: Puppet, bone: String, joint: PuppetPoint, tip: PuppetPoint) =
        p.copy(bones = p.bones.map { if (it.name == bone) it.copy(joint = joint, tip = tip) else it })

    @Test
    fun theEmptyPoseShowsItAsDrawn() {
        for (s in Skeleton.entries) {
            val p = PuppetSkeletons.defaultPuppet(s, 1200, 2000)
            for (pose in listOf(Pose(), PuppetSolve.drawnPose(p))) {
                val f = PuppetSolve.solve(p, pose)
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
            // As drawn, nothing is turned (arms and legs keep their drawn angle to their parent).
            for ((n, t) in PuppetSolve.turns(p, Pose())) if (!PuppetSkeletons.isLimb(s, n)) assertEquals("$s $n", 0f, t, 1e-3f)
        }
    }

    @Test
    fun onlyTheChosenFaceIsDrawn() {
        val f = PuppetSolve.solve(two, standing.copy(face = CharacterPart.FACE_SAD))
        assertEquals(CharacterPart.FACE_SAD, f.face)
        assertEquals(listOf(CharacterPart.FACE_SAD), f.parts.mapNotNull { it.part.face })
        assertEquals(two.parts.count { it.face == null } + 1, f.parts.size)
        assertEquals(CharacterPart.FACE_HAPPY, PuppetSolve.solve(two, standing).face)
        assertEquals(f.parts.map { it.part.order }.sorted(), f.parts.map { it.part.order })
    }

    @Test
    fun whatHangsFromTheBodyTurnsWithItAndSolvingAgreesWithPlaying() {
        // Review 2: a pose of the body alone turns the whole character, as drawn.
        val lean = Pose(mapOf("body" to -30f))
        val a = PuppetSolve.angles(two, lean)
        for (b in two.bones) assertAngle("${b.name} turned with the body", b.drawnAngle - 30f, a.getValue(b.name))
        val turns = PuppetSolve.turns(two, lean)
        val drawn = PuppetSolve.turns(two, Pose())
        for (b in two.bones) if (b.name != "body") assertAngle("${b.name} keeps its turn", drawn.getValue(b.name), turns.getValue(b.name), 0.01f)
        // Playing it shows the same, not a lopsided version.
        val move = Move("lean", "Lean", Skeleton.TWO_LEGS, listOf(MoveFrame(lean)), SmoothEnd.LOOP, Smooth.OFF)
        val played = PuppetSolve.angles(two, PuppetPlay.poseAt(two, move, 10f))
        for (b in two.bones) assertAngle("${b.name} played", a.getValue(b.name), played.getValue(b.name), 0.01f)
    }

    @Test
    fun aPresetPointsArmsAndLegsTheSameWayHoweverTheyWereDrawn() {
        // Arms drawn up and short, and down and long, otherwise the same character.
        fun withArms(leftAngle: Float, rightAngle: Float, scale: Float): Puppet {
            var p = two
            for ((side, angle) in listOf("left" to leftAngle, "right" to rightAngle)) {
                val u = p.bone("arm_${side}_upper")!!
                val l = p.bone("arm_${side}_lower")!!
                val elbow = u.joint + PuppetMath.dir(angle) * (u.length * scale)
                val hand = elbow + PuppetMath.dir(angle + 20f) * (l.length * scale * 1.3f)
                p = withBone(withBone(p, u.name, u.joint, elbow), l.name, elbow, hand)
            }
            return p
        }
        val up = withArms(-60f, -120f, 0.6f)
        val down = withArms(80f, 100f, 1.4f)
        // A preset frame: body leaning 10 degrees, left arm out and up, its forearm up (a wave), right arm down.
        val wave = standing.with("body", -10f).with("arm_left_upper", -10f).with("arm_left_lower", -80f).with("arm_right_upper", 95f).with("arm_right_lower", 95f)
        for (p in listOf(up, down)) {
            val b = PuppetSolve.bonePlaces(p, wave)
            assertAngle("body", -100f, b.getValue("body").angle)
            // Arms point as the preset says, turned with the leaning body.
            assertAngle("left upper arm", -20f, b.getValue("arm_left_upper").angle)
            assertAngle("left forearm", -90f, b.getValue("arm_left_lower").angle)
            assertAngle("right upper arm", 85f, b.getValue("arm_right_upper").angle)
            assertAngle("a leg", 80f, b.getValue("leg_left_upper").angle)
            assertNear("elbow", b.getValue("arm_left_upper").tip, b.getValue("arm_left_lower").joint, 0.05f)
            assertEquals(emptyList<String>(), PuppetSolve.pastLimits(p, wave))
        }
    }

    @Test
    fun theHeadTailAndWingsTurnFromHowTheyWereDrawn() {
        // A tail drawn on the left stays on the left under a preset (standing names every bone).
        val base = two.bone("tail_1")!!.joint
        var left = two
        for ((k, name) in listOf("tail_1", "tail_2", "tail_3").withIndex()) {
            left = withBone(left, name, out(base, 200f, 60f * k), out(base, 200f, 60f * (k + 1)))
        }
        val a = PuppetSolve.angles(left, standing)
        assertAngle("the tail stays where he drew it", 200f, a.getValue("tail_1"))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(left, standing))
        // A four-leg head drawn level stays level under "head straight".
        val dog = PuppetSkeletons.defaultPuppet(Skeleton.FOUR_LEGS, 2400, 1600)
        val neck = dog.bone("head")!!.joint
        val level = withBone(dog, "head", neck, neck + PuppetPoint(150f, 0f))
        assertAngle("level head", 0f, PuppetSolve.angles(level, PuppetSkeletons.standingPose(Skeleton.FOUR_LEGS).with("head", 0f)).getValue("head"))
        // A head turned 20: from how it was drawn, with the body.
        assertAngle("head", -90f + 20f - 5f, PuppetSolve.angles(two, Pose(mapOf("body" to -5f, "head" to 20f))).getValue("head"))
    }

    @Test
    fun aPoseMovesInCharacterHeightsAndTheStagePlacesItsFeet() {
        val h = PuppetSolve.height(two)
        val jump = standing.copy(shift = PoseShift(y = -0.5f))
        val a = PuppetSolve.bonePlaces(two, standing)
        val b = PuppetSolve.bonePlaces(two, jump)
        for (n in a.keys) assertNear("$n rises half a height", a.getValue(n).joint + PuppetPoint(0f, -0.5f * h), b.getValue(n).joint, 0.05f)
        // The anchor is the feet: the root's x, the lowest point as drawn.
        val feet = PuppetSolve.anchor(two)
        assertEquals(two.bone("body")!!.joint.x, feet.x, 0f)
        assertEquals(two.parts.maxOf { it.box.top + it.box.height }.toFloat(), feet.y, 0f)
        // Placed on a stage: the feet go where it is put, and flipping swaps sides.
        val at = PuppetPlace(500f, 700f, 0.5f, 0f, flipped = true)
        assertNear("feet", PuppetPoint(500f, 700f), PuppetSolve.placementMatrix(two, PoseShift.HOME, at).map(feet), 0.01f)
        val c = PuppetSolve.bonePlaces(two, standing, at)
        assertTrue("the left hand is now on the left of the picture", c.getValue("arm_left_lower").tip.x < 500f)
        assertTrue("the right hand on the right", c.getValue("arm_right_lower").tip.x > 500f)
        val m = PuppetSolve.placementMatrix(two, PoseShift(0.1f, 0.2f, 1.3f, 33f, false, 0.9f), at)
        assertNear("inverse", PuppetPoint(123f, 456f), m.inverse().map(m.map(PuppetPoint(123f, 456f))), 0.01f)
        assertTrue(m.flips)
    }

    @Test
    fun squashAndFallOverPivotAboutTheFeetOfAnyCharacter() {
        // Review 7: a tall two-leg doll and a round cat; one squash and one fall each keep the feet put.
        val robot = PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 1200, 2000)
        val cat = PuppetSkeletons.defaultPuppet(Skeleton.FOUR_LEGS, 2400, 1600)
        for (p in listOf(robot, cat)) {
            val feet = PuppetSolve.anchor(p)
            for (shift in listOf(PoseShift(stretch = 0.7f), PoseShift(turn = 90f), PoseShift(size = 2f), PoseShift(turn = -90f, stretch = 1.3f))) {
                assertNear("${p.skeleton} $shift", feet, PuppetSolve.placementMatrix(p, shift, PuppetSolve.asDrawn(p)).map(feet), 0.01f)
            }
            // Squashed, the lowest bone end stays on the ground (it was at or above the feet), the top comes down.
            val stand = PuppetSkeletons.standingPose(p.skeleton)
            val flat = PuppetSolve.bonePlaces(p, stand.copy(shift = PoseShift(stretch = 0.64f)))
            val tall = PuppetSolve.bonePlaces(p, stand)
            val top = { m: Map<String, BonePlace> -> m.values.minOf { minOf(it.joint.y, it.tip.y) } }
            assertEquals("${p.skeleton}: the top comes down to 0.8 of its height above the feet", feet.y - 0.8f * (feet.y - top(tall)), top(flat), 0.05f)
        }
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
                assertNear("hand at $angle°, ${k}R", target, PuppetSolve.bonePlaces(two, pose).getValue("arm_left_lower").tip, 1f)
                assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, pose))
            }
            angle += 7.5f
        }
        // On a flipped, turned, bigger stage, and with the body leaning: the target is page pixels.
        val at = PuppetPlace(1500f, 900f, 1.5f, 20f, flipped = true)
        val leaning = standing.with("body", 15f)
        val m = PuppetSolve.placementMatrix(two, PoseShift.HOME, at)
        val leanShoulder = PuppetSolve.bonePlaces(two, leaning).getValue("arm_left_upper").joint
        for (a in listOf(-30f, 20f, 70f)) {
            val target = m.map(out(leanShoulder, a, 0.7f * r))
            val pose = PuppetSolve.reach(two, leaning, "arm_left_lower", target, at)
            assertNear("on a stage at $a°", target, PuppetSolve.bonePlaces(two, pose, at).getValue("arm_left_lower").tip, 1f)
            assertAngle("the body stays leaning", 15f, pose.directions.getValue("body"))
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
    fun aTargetThatIsNotANumberLeavesThePose() {
        // Review 5.
        for (t in listOf(PuppetPoint(Float.NaN, 100f), PuppetPoint(100f, Float.POSITIVE_INFINITY), PuppetPoint(Float.NEGATIVE_INFINITY, Float.NaN))) {
            for (bone in listOf("arm_left_lower", "head", "tail_3")) assertTrue("$bone to $t", PuppetSolve.reach(two, standing, bone, t) === standing)
        }
        assertTrue(PuppetSolve.moveJoint(two, "head", PuppetPoint(Float.NaN, 0f)) === two)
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
    fun noBonePassesItsLimitDraggedAllAround() {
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
                        assertEquals("$s ${h.bone} at $a°, ${k}R", emptyList<String>(), PuppetSolve.pastLimits(p, fresh))
                        dragged = PuppetSolve.reach(p, dragged, h.bone, target)
                        assertEquals("$s ${h.bone} dragged to $a°, ${k}R", emptyList<String>(), PuppetSolve.pastLimits(p, dragged))
                        a += 5f
                    }
                }
            }
        }
    }

    /** Drags [lower]'s handle round an arc at 0.7 reach from [from]° to [to]° and back, then in and out along [line]°. */
    private fun smoothDrag(upper: String, lower: String, from: Float, to: Float, line: Float, way: Int) {
        val joint = two.bone(upper)!!.joint
        val r = reachOf(two, upper, lower)
        val path = ArrayList<PuppetPoint>()
        val step = if (to > from) 0.5f else -0.5f
        var a = from
        while ((to - a) * step >= 0f) { path += out(joint, a, 0.7f * r); a += step }
        while ((a - line) * step >= 0f) { path += out(joint, a, 0.7f * r); a -= step }
        for (i in 0..200) path += out(joint, line, (0.7f - 0.4f * i / 200f) * r)
        for (i in 0..1200) path += out(joint, line, (0.3f + 1.2f * i / 1200f) * r)
        var pose = standing
        var lastElbow: PuppetPoint? = null
        var lastBend: Float? = null
        for (target in path) {
            pose = PuppetSolve.reach(two, pose, lower, target)
            val b = PuppetSolve.bonePlaces(two, pose)
            val bend = PuppetMath.turn(b.getValue(upper).angle, b.getValue(lower).angle)
            assertTrue("$lower bends its own way ($bend)", bend * way >= -0.01f)
            val elbow = b.getValue(lower).joint
            if (lastElbow != null) {
                assertTrue("$lower: the elbow moved ${lastElbow.distanceTo(elbow)}", lastElbow.distanceTo(elbow) < 0.04f * r)
                assertTrue("$lower: the bend jumped from $lastBend to $bend", abs(bend - lastBend!!) < 6f)
            }
            lastElbow = elbow
            lastBend = bend
        }
    }

    @Test
    fun aSmoothDragNeverMakesAnElbowOrKneeJump() {
        smoothDrag("arm_left_upper", "arm_left_lower", 90f, -60f, 20f, -1)
        smoothDrag("arm_right_upper", "arm_right_lower", 90f, 240f, 160f, 1)
        smoothDrag("leg_left_upper", "leg_left_lower", 100f, 30f, 60f, 1)
    }

    @Test
    fun aHeadTurnsWithinItsLimitAndATailCurlsTowardTheFinger() {
        val neck = two.bone("head")!!.joint
        val pose = PuppetSolve.reach(two, standing, "head", out(neck, 0f, 300f))
        assertAngle("the head turns as far as it may", 30f, pose.directions.getValue("head"), 0.01f)
        val toward = PuppetSolve.reach(two, standing, "head", out(neck, -80f, 300f))
        assertAngle("the head looks toward it", 10f, toward.directions.getValue("head"))
        // Review 9: a tail tip pulled nearer than its length curls toward the side the finger is on.
        val base = two.bone("tail_1")!!.joint
        val tailLine = two.bone("tail_1")!!.drawnAngle
        val length = listOf("tail_1", "tail_2", "tail_3").sumOf { two.bone(it)!!.length.toDouble() }.toFloat()
        for ((side, k) in listOf(25f to 0.8f, -25f to 0.8f, 40f to 0.7f, -40f to 0.7f, 10f to 0.95f, -10f to 0.95f)) {
            val target = out(base, tailLine + side, k * length)
            val curled = PuppetSolve.reach(two, standing, "tail_3", target)
            assertNear("tail at $side°", target, PuppetSolve.bonePlaces(two, curled).getValue("tail_3").tip, 1.5f)
            val t = PuppetSolve.turns(two, curled)
            assertTrue("the tail curls toward the finger ($side°)", (t.getValue("tail_2") + t.getValue("tail_3")) * side > 0f)
            assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, curled))
        }
        // A wing turns toward the finger.
        val bird = PuppetSkeletons.defaultPuppet(Skeleton.WINGS, 2400, 1600)
        val wing = bird.bone("wing_left")!!.joint
        val up = PuppetSolve.reach(bird, PuppetSkeletons.standingPose(Skeleton.WINGS), "wing_left", out(wing, -50f, 200f))
        assertAngle("wing", -50f, PuppetSolve.angles(bird, up).getValue("wing_left"))
    }

    @Test
    fun aBentLimbIsRoundAndAStiffPartTurnsWithItsBone() {
        val pose = standing.with("arm_left_upper", 0f).with("arm_left_lower", -90f).with("body", -15f).with("head", 20f)
        val f = PuppetSolve.solve(two, pose)
        val arm = f.parts.first { it.part.layer == "Left arm" }
        assertTrue(arm is PartDraw.Bent)
        val box = arm.part.box
        fun pic(d: PartDraw, p: PuppetPoint) = d.map(p.x - d.part.box.left, p.y - d.part.box.top)
        val b = f.bones
        assertNear("shoulder", b.getValue("arm_left_upper").joint, pic(arm, two.bone("arm_left_upper")!!.joint), 0.5f)
        assertNear("hand", b.getValue("arm_left_lower").tip, pic(arm, two.bone("arm_left_lower")!!.tip), 0.5f)
        val from = two.bone("arm_left_upper")!!.joint
        val to = two.bone("arm_left_lower")!!.tip
        var last: PuppetPoint? = null
        for (i in 0..200) {
            val p = pic(arm, from + (to - from) * (i / 200f))
            last?.let { assertTrue("step $i moved ${it.distanceTo(p)}", it.distanceTo(p) < (to - from).length / 200f * 3f) }
            last = p
        }
        val grid = arm.mesh(4, 6)
        assertEquals(5 * 7 * 2, grid.size)
        assertNear("mesh corner", arm.map(0f, 0f), PuppetPoint(grid[0], grid[1]), 0.001f)
        assertNear("mesh far corner", arm.map(box.width.toFloat(), box.height.toFloat()), PuppetPoint(grid[grid.size - 2], grid[grid.size - 1]), 0.001f)
        // The head, turned with the leaning body and then on its own: its picture's neck and top go where its bone does.
        val head = f.parts.first { it.part.layer == "Head" } as PartDraw.Rigid
        assertNear("neck", b.getValue("head").joint, pic(head, two.bone("head")!!.joint), 0.05f)
        assertNear("top of the head", b.getValue("head").tip, pic(head, two.bone("head")!!.tip), 0.05f)
        assertAngle("the head points", -90f - 15f + 20f, b.getValue("head").angle)
        assertEquals(9, head.matrix.androidValues().size)
    }

    @Test
    fun movingAJointOrATipMovesWhereTheyMeet() {
        val elbow = two.bone("arm_left_lower")!!.joint
        val moved = PuppetSolve.moveJoint(two, "arm_left_lower", elbow + PuppetPoint(12f, -7f))
        assertNear("lower arm's joint", elbow + PuppetPoint(12f, -7f), moved.bone("arm_left_lower")!!.joint, 0.001f)
        assertNear("upper arm's tip", elbow + PuppetPoint(12f, -7f), moved.bone("arm_left_upper")!!.tip, 0.001f)
        assertEquals(two.bone("arm_left_lower")!!.tip, moved.bone("arm_left_lower")!!.tip)
        assertEquals(setOf("arm_left_lower"), moved.handPlaced)
        val shoulder = PuppetSolve.moveJoint(moved, "arm_left_upper", PuppetPoint(1300f, 700f))
        assertEquals(two.bone("body"), shoulder.bone("body"))
        assertEquals(setOf("arm_left_lower", "arm_left_upper"), shoulder.handPlaced)
        val turned = PuppetSolve.bonePlaces(shoulder, standing.with("arm_left_upper", 0f))
        assertNear("from the new shoulder", PuppetPoint(1300f, 700f), turned.getValue("arm_left_upper").joint, 0.01f)
        // A hand moved: the forearm ends there; the upper arm's tip moved: the elbow moves with it.
        val hand = PuppetSolve.moveTip(two, "arm_left_lower", PuppetPoint(1700f, 900f))
        assertEquals(PuppetPoint(1700f, 900f), hand.bone("arm_left_lower")!!.tip)
        assertEquals(setOf("arm_left_lower"), hand.handPlacedTips)
        val newElbow = PuppetSolve.moveTip(two, "arm_left_upper", elbow + PuppetPoint(5f, 5f))
        assertEquals(elbow + PuppetPoint(5f, 5f), newElbow.bone("arm_left_lower")!!.joint)
        assertEquals(two.bone("arm_right_lower"), newElbow.bone("arm_right_lower"))
    }

    @Test
    fun mirrorSwapsSidesAndTwiceIsThePoseItself() {
        val pose = standing.with("arm_left_upper", 10f).with("arm_left_lower", -70f).with("body", -10f).with("head", 15f).with("tail_1", 30f)
            .copy(shift = PoseShift(0.2f, -0.1f, 1.1f, 15f, false), face = CharacterPart.FACE_SURPRISED)
        val m = PuppetSolve.mirror(Skeleton.TWO_LEGS, pose)
        assertAngle("the right arm does what the left did", 170f, m.directions.getValue("arm_right_upper"))
        assertAngle("its forearm", -110f, m.directions.getValue("arm_right_lower"))
        assertAngle("the left arm hangs as the right did", 90f, m.directions.getValue("arm_left_upper"))
        assertAngle("the body leans the other way", 10f, m.directions.getValue("body"))
        assertAngle("the head turns the other way", -15f, m.directions.getValue("head"))
        assertAngle("the tail curls the other way, on its own side", -30f, m.directions.getValue("tail_1"))
        assertEquals(-0.2f, m.shift.x, 1e-6f)
        assertEquals(-15f, m.shift.turn, 1e-6f)
        assertEquals(CharacterPart.FACE_SURPRISED, m.face)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, m))
        val back = PuppetSolve.mirror(Skeleton.TWO_LEGS, m)
        assertEquals(pose.directions.keys, back.directions.keys)
        for ((k, v) in pose.directions) assertAngle("twice: $k", v, back.directions.getValue(k), 1e-3f)
        assertEquals(pose.shift, back.shift)
        // A home pose mirrors to itself exactly (no -0.0).
        assertEquals(Pose(), PuppetSolve.mirror(Skeleton.TWO_LEGS, Pose()))
        assertEquals(Pose(mapOf("body" to 0f)), PuppetSolve.mirror(Skeleton.TWO_LEGS, Pose(mapOf("body" to 0f))))
        // Four legs: each near leg swaps with its far one.
        val dog = PuppetSkeletons.standingPose(Skeleton.FOUR_LEGS).with("front_leg_1_upper", 60f).with("back_leg_2_lower", 120f)
        val md = PuppetSolve.mirror(Skeleton.FOUR_LEGS, dog)
        assertEquals(60f, md.directions.getValue("front_leg_2_upper"), 0f)
        assertEquals(90f, md.directions.getValue("front_leg_1_upper"), 0f)
        assertEquals(120f, md.directions.getValue("back_leg_1_lower"), 0f)
        assertEquals(dog, PuppetSolve.mirror(Skeleton.FOUR_LEGS, md))
    }

    @Test
    fun turningABoneTurnsWhatHangsFromIt() {
        val bent = PuppetSolve.turnWithChildren(two, standing, "arm_left_upper", -30f)
        assertAngle("upper", 60f, bent.directions.getValue("arm_left_upper"))
        assertAngle("lower", 60f, bent.directions.getValue("arm_left_lower"))
        assertAngle("not the other arm", 90f, bent.directions.getValue("arm_right_upper"))
        val before = PuppetSolve.angles(two, standing)
        val all = PuppetSolve.angles(two, PuppetSolve.turnWithChildren(two, standing, "body", 10f))
        for (b in two.bones) assertAngle(b.name, before.getValue(b.name) + 10f, all.getValue(b.name))
    }

    @Test
    fun limitsAreThePuppetsOwnEverywhere() {
        val wrong = standing.with("arm_left_lower", 140f) // the elbow bent backward by 50 degrees
        assertEquals(listOf("arm_left_lower"), PuppetSolve.pastLimits(two, wrong))
        val fixed = PuppetSolve.clampToLimits(two, wrong)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, fixed))
        assertAngle("straight", 90f, fixed.directions.getValue("arm_left_lower"))
        assertTrue(PuppetSolve.clampToLimits(two, standing) === standing)
        // Review 4: a puppet whose file gives the left elbow less room: clamping, blending and dragging all keep to it.
        val stiff = two.copy(bones = two.bones.map { if (it.name == "arm_left_lower") it.copy(limit = Limit(-90f, 0f)) else it })
        val bent = standing.with("arm_left_lower", -30f) // a 120 degree bend: fine for the table, not for this puppet
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, bent))
        assertEquals(listOf("arm_left_lower"), PuppetSolve.pastLimits(stiff, bent))
        assertAngle("clamped to its own limit", -90f, PuppetSolve.turns(stiff, PuppetSolve.clampToLimits(stiff, bent)).getValue("arm_left_lower"))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(stiff, PuppetPlay.blend(stiff, standing, bent, 0.9f)))
        val shoulder = stiff.bone("arm_left_upper")!!.joint
        val near = PuppetSolve.reach(stiff, standing, "arm_left_lower", out(shoulder, 30f, 0.2f * reachOf(stiff, "arm_left_upper", "arm_left_lower")))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(stiff, near))
        val limit = Limit(-150f, 0f)
        assertFalse(limit.allows(10f))
        assertTrue("exactly at its end", limit.allows(-150.00002f))
        assertEquals("pushed past straight from inside stays straight", 0f, limit.clamp(170f, -10f), 0f)
        assertEquals("pushed past fully bent stays fully bent", -150f, limit.clamp(170f, -140f), 0f)
    }

    @Test
    fun aOnePiecePuppetIsPlacedSizedTurnedSquashedAndBounced() {
        val flat = Puppet(
            "flat", Skeleton.TWO_LEGS, "", 1000, 800,
            listOf(Bone("body", null, PuppetPoint(250f, 550f), PuppetPoint(250f, 50f))),
            listOf(Part("Picture", "parts/Picture.png", PartBox(100, 50, 300, 500), 0, listOf("body"))),
        )
        assertEquals(500f, PuppetSolve.height(flat), 0f)
        assertEquals(PuppetPoint(250f, 550f), PuppetSolve.anchor(flat))
        assertEquals(flat, (Puppet.fromJson(flat.toJson()) as PuppetRead.Ok).value)
        val f = PuppetSolve.solve(flat, standing)
        assertEquals(setOf("body"), f.bones.keys)
        assertNear("as drawn", PuppetPoint(100f, 50f), f.parts.single().map(0f, 0f), 0.01f)
        val squash = PuppetSolve.solve(flat, standing.copy(shift = PoseShift(y = -0.5f, stretch = 0.64f)))
        assertNear("its top comes down to 0.8, from half a height up", PuppetPoint(250f, 550f - 250f - 0.8f * 500f), squash.parts.single().map(150f, 0f), 0.05f)
        assertNear("its foot widens by 1/0.8", PuppetPoint(250f - 150f / 0.8f, 550f - 250f), squash.parts.single().map(0f, 500f), 0.05f)
        // A two-leg move plays on it.
        val hop = Move("hop", "Hop", Skeleton.TWO_LEGS, listOf(MoveFrame(standing), MoveFrame(standing.copy(shift = PoseShift(y = -0.3f)))))
        assertEquals(-0.15f, PuppetPlay.poseAt(flat, hop, 200f).shift.y, 1e-4f)
    }

    @Test
    fun aSkinFollowsTheBonesNearItWithWeightsWorkedOutOnce() {
        val box = PartBox(0, 0, 2400, 1600)
        val pic = two.copy(parts = listOf(Part("Picture", "parts/Picture.png", box, 0, two.bones.map { it.name }, skin = true)))
        assertEquals(pic, (Puppet.fromJson(pic.toJson()) as PuppetRead.Ok).value)
        val drawn = PuppetSolve.solve(pic, Pose()).parts.single()
        assertTrue(drawn is PartDraw.Skin)
        for (p in listOf(PuppetPoint(10f, 20f), PuppetPoint(1200f, 800f), two.bone("arm_left_lower")!!.tip)) assertNear("as drawn", p, drawn.map(p.x, p.y), 0.05f)
        val raised = Pose().with("arm_left_upper", -20f).with("arm_left_lower", -20f)
        val f = PuppetSolve.solve(pic, raised)
        val skin = f.parts.single()
        val hand = two.bone("arm_left_lower")!!.tip
        assertNear("the hand follows its bone", f.bones.getValue("arm_left_lower").tip, skin.map(hand.x, hand.y), 1f)
        val belly = PuppetPoint(1200f, two.bone("body")!!.joint.y - 40f)
        assertNear("the belly stays", belly, skin.map(belly.x, belly.y), 1f)
        // Its mesh: the same points as map, and the same again next frame (from the kept weights).
        val grid = skin.mesh(40, 40)
        assertEquals(41 * 41 * 2, grid.size)
        val k = (20 * 41 + 13) * 2
        assertNear("a mesh point", skin.map(2400f * 13 / 40f, 1600f * 20 / 40f), PuppetPoint(grid[k], grid[k + 1]), 0.01f)
        assertTrue(grid.contentEquals(PuppetSolve.solve(pic, raised).parts.single().mesh(40, 40)))
    }

    @Test
    fun fallOverAndAKarateKickAreAllowed() {
        val fallen = standing.copy(shift = PoseShift(turn = 90f))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, fallen))
        assertAngle("the body lies flat", 0f, PuppetSolve.bonePlaces(two, fallen).getValue("body").angle)
        val tipped = PuppetSolve.turnWithChildren(two, standing, "body", -90f)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, tipped))
        // A kick: leaning away, the left leg straight out and well above level.
        val kick = standing.with("body", -10f).with("leg_left_upper", -45f).with("leg_left_lower", -45f).with("arm_right_upper", 170f).with("arm_right_lower", 170f)
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, kick))
        assertAngle("the leg points well above level", -55f, PuppetSolve.angles(two, kick).getValue("leg_left_upper"))
        assertEquals(emptyList<String>(), PuppetSolve.pastLimits(two, PuppetSolve.mirror(Skeleton.TWO_LEGS, kick)))
        val hip = two.bone("leg_left_upper")!!.joint
        val pose = PuppetSolve.reach(two, standing, "leg_left_lower", out(hip, -40f, 1.5f * reachOf(two, "leg_left_upper", "leg_left_lower")))
        assertAngle("kicked high", -40f, pose.directions.getValue("leg_left_upper"), 0.1f)
    }
}
