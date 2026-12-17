package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * Animation A2: the auto-rig on made-up parts, drawn into grids in the test (ovals, circles and
 * bars at known places) on a 1200 × 800 canvas (cells of 3 pixels).
 */
class PuppetRigTest {
    private val w = 1200
    private val h = 800

    /** A shape: whether canvas point (x, y) is painted. */
    private fun interface Paint {
        fun at(x: Float, y: Float): Boolean
    }

    private fun oval(cx: Float, cy: Float, rx: Float, ry: Float) = Paint { x, y -> ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it } <= 1f }

    private fun circle(cx: Float, cy: Float, r: Float) = oval(cx, cy, r, r)

    private fun bar(x1: Float, y1: Float, x2: Float, y2: Float, r: Float) = Paint { x, y ->
        PuppetSolve.distanceToSegment(PuppetPoint(x, y), PuppetPoint(x1, y1), PuppetPoint(x2, y2)) <= r
    }

    private fun both(vararg p: Paint) = Paint { x, y -> p.any { it.at(x, y) } }

    private fun grid(p: Paint?): AlphaGrid {
        val g = AlphaGrid.empty(w, h)
        if (p != null) {
            for (gy in 0 until g.height) for (gx in 0 until g.width) {
                if (p.at((gx + 0.5f) * g.cell, (gy + 0.5f) * g.cell)) g.alpha[gy * g.width + gx] = 255.toByte()
            }
        }
        return g
    }

    private fun layers(vararg parts: Pair<CharacterPart, Paint?>): Map<String, AlphaGrid> = parts.associate { (part, p) -> part.layerName to grid(p) }

    private fun rigged(skeleton: Skeleton, layers: Map<String, AlphaGrid>, before: Puppet? = null): RigResult.Rigged {
        val r = PuppetRig.rig(skeleton, w, h, layers, "test", "drawings/test", before)
        assertTrue("rigged", r is RigResult.Rigged)
        return r as RigResult.Rigged
    }

    private fun near(what: String, expected: PuppetPoint, got: PuppetPoint?, within: Float = 8f) {
        assertNotNull(what, got)
        val d = hypot(expected.x - got!!.x, expected.y - got.y)
        assertTrue("$what: expected near $expected, got $got ($d px away)", d <= within)
    }

    private fun p(x: Float, y: Float) = PuppetPoint(x, y)

    // A two-leg character whose parts just touch (or nearly): every joint is a bar's end.
    private val body = oval(600f, 400f, 100f, 140f) // x 500..700, y 260..540
    private val head = circle(600f, 180f, 80f) // its bottom touches the body's top at (600, 260)
    private val leftArm = bar(720f, 400f, 900f, 400f, 20f) // touches the body's right side
    private val rightArm = bar(480f, 400f, 300f, 400f, 20f)
    private val leftLeg = bar(640f, 560f, 640f, 760f, 20f)
    private val rightLeg = bar(560f, 560f, 560f, 760f, 20f)

    private fun twoLegs(
        arm: Paint? = leftArm,
        tail: Paint? = null,
        faces: Boolean = true,
    ) = layers(
        CharacterPart.HEAD to head, CharacterPart.BODY to body,
        CharacterPart.LEFT_ARM to arm, CharacterPart.RIGHT_ARM to rightArm,
        CharacterPart.LEFT_LEG to leftLeg, CharacterPart.RIGHT_LEG to rightLeg,
        CharacterPart.TAIL to tail,
        CharacterPart.FACE_HAPPY to if (faces) circle(600f, 170f, 40f) else null,
        CharacterPart.FACE_SAD to null,
        CharacterPart.FACE_SURPRISED to null,
    )

    @Test
    fun twoLegsJointsLandWhereTheyWerePut() {
        val r = rigged(Skeleton.TWO_LEGS, twoLegs())
        val pup = r.puppet
        val S = PuppetSkeletons
        near("neck", p(600f, 260f), pup.bone(S.HEAD)?.joint)
        near("top of the head", p(600f, 100f), pup.bone(S.HEAD)?.tip)
        near("the body ends at the neck", pup.bone(S.HEAD)!!.joint, pup.bone(S.BODY)?.tip, 0.01f)
        near("left shoulder", p(720f, 400f), pup.bone(S.ARM_LEFT_UPPER)?.joint)
        near("left elbow", p(810f, 400f), pup.bone(S.ARM_LEFT_UPPER)?.tip)
        near("left elbow, lower bone", pup.bone(S.ARM_LEFT_UPPER)!!.tip, pup.bone(S.ARM_LEFT_LOWER)?.joint, 0.01f)
        near("left hand", p(900f, 400f), pup.bone(S.ARM_LEFT_LOWER)?.tip)
        near("right shoulder", p(480f, 400f), pup.bone(S.ARM_RIGHT_UPPER)?.joint)
        near("right hand", p(300f, 400f), pup.bone(S.ARM_RIGHT_LOWER)?.tip)
        near("left hip", p(640f, 560f), pup.bone(S.LEG_LEFT_UPPER)?.joint)
        near("left knee", p(640f, 660f), pup.bone(S.LEG_LEFT_LOWER)?.joint)
        near("left foot", p(640f, 760f), pup.bone(S.LEG_LEFT_LOWER)?.tip)
        near("right hip", p(560f, 560f), pup.bone(S.LEG_RIGHT_UPPER)?.joint)
        near("right foot", p(560f, 760f), pup.bone(S.LEG_RIGHT_LOWER)?.tip)
        // the hips turn the body from its lower end, inside it
        val hips = pup.bone(S.BODY)!!.joint
        assertEquals(600f, hips.x, 3f)
        assertTrue("hips low in the body: $hips", hips.y in 440f..540f)
        // touching parts (no overlap): the nearer end
        assertEquals(JointRule.NEARER_END, r.rules[S.ARM_LEFT_UPPER])
        assertEquals(JointRule.NEARER_END, r.rules[S.LEG_RIGHT_UPPER])
        // every part has its picture, boxed about its paint; the face rides on the head
        val arm = pup.parts.first { it.layer == "Left arm" }
        assertEquals(listOf(S.ARM_LEFT_UPPER, S.ARM_LEFT_LOWER), arm.bones)
        assertEquals(700f, arm.box.left.toFloat(), 4f)
        assertEquals(920f, (arm.box.left + arm.box.width).toFloat(), 4f)
        val face = pup.parts.first { it.layer == "Face happy" }
        assertEquals(CharacterPart.FACE_HAPPY, face.face)
        assertEquals(listOf(S.HEAD), face.bones)
        assertEquals(listOf(CharacterPart.FACE_HAPPY), pup.faces)
        // pictures stacked as Character mode makes them: the left arm behind the body, the right in front
        val order = pup.stacked.map { it.layer }
        assertTrue(order.indexOf("Left arm") < order.indexOf("Body"))
        assertTrue(order.indexOf("Right arm") > order.indexOf("Body"))
        assertTrue(order.indexOf("Face happy") > order.indexOf("Head"))
        // and it solves: as drawn, every bone is where the rig put it
        val frame = PuppetSolve.solve(pup, Pose())
        near("hand as drawn", pup.bone(S.ARM_LEFT_LOWER)!!.tip, frame.handlePoint(S.ARM_LEFT_LOWER), 0.5f)
        assertTrue("the drawing is a pose it can be in", PuppetSolve.pastLimits(pup, Pose()).isEmpty())
    }

    @Test
    fun partsThatOverlapJoinInTheMiddleOfTheOverlap() {
        val arm = bar(650f, 400f, 900f, 400f, 20f) // drawn into the body
        val r = rigged(Skeleton.TWO_LEGS, twoLegs(arm = arm))
        assertEquals(JointRule.OVERLAP, r.rules[PuppetSkeletons.ARM_LEFT_UPPER])
        // the overlap's middle, worked out here on its own
        val g = AlphaGrid.empty(w, h)
        var sx = 0.0
        var sy = 0.0
        var n = 0
        for (gy in 0 until g.height) for (gx in 0 until g.width) {
            val x = (gx + 0.5f) * g.cell
            val y = (gy + 0.5f) * g.cell
            if (arm.at(x, y) && body.at(x, y)) {
                sx += x; sy += y; n++
            }
        }
        val expected = p((sx / n).toFloat(), (sy / n).toFloat())
        near("shoulder in the overlap", expected, r.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint, 1f)
        assertTrue("near the arm's inner end", expected.x in 640f..700f)
        near("hand", p(900f, 400f), r.puppet.bone(PuppetSkeletons.ARM_LEFT_LOWER)?.tip)
    }

    @Test
    fun aSmallGapTakesTheNearerEndAndAFarOneTheMannequin() {
        val gap = rigged(Skeleton.TWO_LEGS, twoLegs(arm = bar(760f, 400f, 940f, 400f, 20f)))
        assertEquals(JointRule.NEARER_END, gap.rules[PuppetSkeletons.ARM_LEFT_UPPER])
        near("the end nearer the body", p(760f, 400f), gap.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint)
        near("the far end is the hand", p(940f, 400f), gap.puppet.bone(PuppetSkeletons.ARM_LEFT_LOWER)?.tip)

        // drawn far away in a corner: the joint is where the guide's mannequin has the shoulder
        val far = rigged(Skeleton.TWO_LEGS, twoLegs(arm = bar(1020f, 80f, 1160f, 80f, 20f)))
        assertEquals(JointRule.MANNEQUIN, far.rules[PuppetSkeletons.ARM_LEFT_UPPER])
        val guide = PuppetSkeletons.defaultBones(Skeleton.TWO_LEGS, w, h).first { it.name == PuppetSkeletons.ARM_LEFT_UPPER }
        near("mannequin's shoulder", guide.joint, far.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint, 0.01f)
        // the hand is still the arm's far end from there
        near("hand", p(1160f, 80f), far.puppet.bone(PuppetSkeletons.ARM_LEFT_LOWER)?.tip)
    }

    @Test
    fun anEmptyPartIsLeftOutWithWhatHangsFromIt() {
        val noTail = rigged(Skeleton.TWO_LEGS, twoLegs(tail = null)).puppet
        assertNull(noTail.bone(PuppetSkeletons.TAIL_1))
        assertNull(noTail.bone(PuppetSkeletons.TAIL_3))
        assertFalse(noTail.parts.any { it.layer == "Tail" })
        val noArm = rigged(Skeleton.TWO_LEGS, twoLegs(arm = null)).puppet
        assertNull(noArm.bone(PuppetSkeletons.ARM_LEFT_UPPER))
        assertNull(noArm.bone(PuppetSkeletons.ARM_LEFT_LOWER))
        assertFalse(PuppetSkeletons.handles(Skeleton.TWO_LEGS).filter { noArm.bone(it.bone) != null }.any { it.bone == PuppetSkeletons.ARM_LEFT_LOWER })
        // a stray dot is no part
        val dot = rigged(Skeleton.TWO_LEGS, twoLegs(tail = circle(900f, 700f, 2f))).puppet
        assertNull(dot.bone(PuppetSkeletons.TAIL_1))
        // no faces drawn: none
        assertTrue(rigged(Skeleton.TWO_LEGS, twoLegs(faces = false)).puppet.faces.isEmpty())
    }

    @Test
    fun aTailIsAChainOfThreeAlongItsLength() {
        val tail = bar(700f, 500f, 1000f, 500f, 15f) // into the body's lower right
        val pup = rigged(Skeleton.TWO_LEGS, twoLegs(tail = tail)).puppet
        val t1 = pup.bone(PuppetSkeletons.TAIL_1)!!
        val t2 = pup.bone(PuppetSkeletons.TAIL_2)!!
        val t3 = pup.bone(PuppetSkeletons.TAIL_3)!!
        assertEquals(t1.tip, t2.joint)
        assertEquals(t2.tip, t3.joint)
        near("tail tip", p(1000f, 500f), t3.tip)
        assertTrue("tail starts at the body: ${t1.joint}", t1.joint.x in 660f..720f)
        assertEquals("thirds", t1.length, t3.length, 25f)
        assertEquals(listOf(PuppetSkeletons.TAIL_1, PuppetSkeletons.TAIL_2, PuppetSkeletons.TAIL_3), pup.parts.first { it.layer == "Tail" }.bones)
    }

    @Test
    fun aBentArmBendsAtItsBend() {
        // an L: out from the shoulder to (840, 400), then down to the hand
        val arm = both(bar(720f, 400f, 840f, 400f, 18f), bar(840f, 400f, 840f, 520f, 18f))
        val pup = rigged(Skeleton.TWO_LEGS, twoLegs(arm = arm)).puppet
        near("shoulder", p(720f, 400f), pup.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint, 15f)
        near("the elbow on the bend", p(840f, 400f), pup.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.tip, 16f)
        near("hand", p(840f, 520f), pup.bone(PuppetSkeletons.ARM_LEFT_LOWER)?.tip, 15f)
        // a bent arm is drawn bent: as drawn it is within what it can do
        assertTrue(PuppetSolve.pastLimits(pup, Pose()).isEmpty())
    }

    @Test
    fun anArmDrawnStraightUpIsAPoseItCanBeIn() {
        val pup = rigged(Skeleton.TWO_LEGS, twoLegs(arm = bar(680f, 270f, 760f, 40f, 20f))).puppet
        assertTrue(PuppetSolve.pastLimits(pup, Pose()).isEmpty())
        // and dragging the hand from there stays smooth (no jump to a limit's other end)
        val at = PuppetSolve.asDrawn(pup)
        val hand = PuppetSolve.solve(pup, Pose(), at).handlePoint(PuppetSkeletons.ARM_LEFT_LOWER)!!
        val moved = PuppetSolve.reach(pup, PuppetSolve.named(pup, Pose()), PuppetSkeletons.ARM_LEFT_LOWER, hand + p(5f, 5f), at)
        val after = PuppetSolve.solve(pup, moved, at).handlePoint(PuppetSkeletons.ARM_LEFT_LOWER)!!
        assertTrue("a small drag moves the hand a little: $hand to $after", after.distanceTo(hand) < 30f)
    }

    // ---- four legs ----

    private val dogBody = oval(600f, 380f, 250f, 100f) // x 350..850, y 280..480

    private fun fourLegs(front: Paint?, back: Paint? = both(bar(420f, 500f, 420f, 700f, 20f), bar(500f, 500f, 500f, 700f, 20f))) = layers(
        CharacterPart.HEAD to both(bar(800f, 330f, 900f, 230f, 30f), circle(920f, 210f, 60f)),
        CharacterPart.BODY to dogBody,
        CharacterPart.FRONT_LEGS to front,
        CharacterPart.BACK_LEGS to back,
        CharacterPart.TAIL to bar(330f, 330f, 200f, 220f, 15f),
        CharacterPart.FACE_HAPPY to circle(940f, 200f, 25f),
        CharacterPart.FACE_SAD to circle(940f, 200f, 25f),
        CharacterPart.FACE_SURPRISED to null,
    )

    @Test
    fun frontLegsDrawnApartAreTwoLegs() {
        val r = rigged(Skeleton.FOUR_LEGS, fourLegs(both(bar(700f, 500f, 700f, 700f, 20f), bar(780f, 500f, 780f, 700f, 20f))))
        val pup = r.puppet
        val S = PuppetSkeletons
        near("near front leg's top", p(700f, 500f), pup.bone(S.FRONT_LEG_1_UPPER)?.joint)
        near("near front paw", p(700f, 700f), pup.bone(S.FRONT_LEG_1_LOWER)?.tip)
        near("far front leg's top", p(780f, 500f), pup.bone(S.FRONT_LEG_2_UPPER)?.joint)
        near("far front paw", p(780f, 700f), pup.bone(S.FRONT_LEG_2_LOWER)?.tip)
        near("back leg", p(420f, 500f), pup.bone(S.BACK_LEG_1_UPPER)?.joint)
        near("other back leg", p(500f, 500f), pup.bone(S.BACK_LEG_2_UPPER)?.joint)
        val one = pup.parts.first { it.layer == "Front legs 1" }
        val two = pup.parts.first { it.layer == "Front legs 2" }
        assertEquals(listOf(S.FRONT_LEG_1_UPPER, S.FRONT_LEG_1_LOWER), one.bones)
        assertEquals(listOf(S.FRONT_LEG_2_UPPER, S.FRONT_LEG_2_LOWER), two.bones)
        assertFalse(pup.parts.any { it.layer == "Front legs" })
        // the far leg behind the near one
        assertTrue("order ${two.order} ${one.order}", two.order < one.order)
        // each piece owns its own leg's pixels, from the one layer
        val p1 = r.pieces.first { it.name == "Front legs 1" }
        val p2 = r.pieces.first { it.name == "Front legs 2" }
        assertEquals("Front legs", p1.layer)
        assertTrue("owns", p1.owns!!(700, 600))
        assertFalse(p1.owns!!(780, 600))
        assertTrue(p2.owns!!(780, 600))
        assertFalse(p2.owns!!(700, 600))
        // the body runs from the hips (back) to the shoulders (front); the head turns at its neck in the body
        val b = pup.bone(S.BODY)!!
        assertTrue("body ${b.joint} to ${b.tip}", b.joint.x < 500f && b.tip.x > 700f)
        assertEquals(JointRule.OVERLAP, r.rules[S.HEAD])
        assertTrue("head ${pup.bone(S.HEAD)}", pup.bone(S.HEAD)!!.tip.x > 900f)
        // the tail hangs at the back, its tip far up and back
        near("tail tip", p(200f, 220f), pup.bone(S.TAIL_3)?.tip)
        assertEquals(listOf(CharacterPart.FACE_HAPPY, CharacterPart.FACE_SAD), pup.faces)
    }

    @Test
    fun frontLegsDrawnAsOnePieceAreOneLeg() {
        val pup = rigged(Skeleton.FOUR_LEGS, fourLegs(bar(720f, 500f, 720f, 700f, 30f))).puppet
        val S = PuppetSkeletons
        near("the leg's top", p(720f, 500f), pup.bone(S.FRONT_LEG_1_UPPER)?.joint)
        assertNull(pup.bone(S.FRONT_LEG_2_UPPER))
        assertNull(pup.bone(S.FRONT_LEG_2_LOWER))
        val part = pup.parts.single { it.characterPart == CharacterPart.FRONT_LEGS }
        assertEquals("Front legs", part.layer)
        assertEquals(listOf(S.FRONT_LEG_1_UPPER, S.FRONT_LEG_1_LOWER), part.bones)
    }

    // ---- wings ----

    @Test
    fun wingsTurnWhereTheyMeetTheBody() {
        val layers = twoLegs() + layers(
            CharacterPart.LEFT_WING to bar(680f, 330f, 900f, 200f, 40f),
            CharacterPart.RIGHT_WING to bar(520f, 330f, 300f, 200f, 40f),
        )
        val r = rigged(Skeleton.WINGS, layers)
        val S = PuppetSkeletons
        assertEquals(JointRule.OVERLAP, r.rules[S.WING_LEFT])
        near("left wing's root", p(680f, 330f), r.puppet.bone(S.WING_LEFT)?.joint, 30f)
        near("left wing's tip", p(900f, 200f), r.puppet.bone(S.WING_LEFT)?.tip, 10f)
        near("right wing's tip", p(300f, 200f), r.puppet.bone(S.WING_RIGHT)?.tip, 10f)
        near("arms as on two legs", p(720f, 400f), r.puppet.bone(S.ARM_LEFT_UPPER)?.joint)
        assertTrue(r.puppet.parts.any { it.layer == "Left wing" && it.bones == listOf(S.WING_LEFT) })
    }

    // ---- placement, the body, joints placed by hand ----

    @Test
    fun aCharacterDrawnFarFromItsGuideIsRiggedWhereItIsDrawn() {
        // the same character, half as big, up in the top left corner
        fun s(v: Float, o: Float) = v / 2f + o
        fun bar2(x1: Float, y1: Float, x2: Float, y2: Float, r: Float) = bar(s(x1, 0f), s(y1, 0f), s(x2, 0f), s(y2, 0f), r / 2f)
        val layers = layers(
            CharacterPart.HEAD to circle(300f, 90f, 40f),
            CharacterPart.BODY to oval(300f, 200f, 50f, 70f),
            CharacterPart.LEFT_ARM to bar2(720f, 400f, 900f, 400f, 20f),
            CharacterPart.RIGHT_ARM to bar2(480f, 400f, 300f, 400f, 20f),
            CharacterPart.LEFT_LEG to bar2(640f, 560f, 640f, 760f, 20f),
            CharacterPart.RIGHT_LEG to bar2(560f, 560f, 560f, 760f, 20f),
            CharacterPart.TAIL to null,
        )
        val r = rigged(Skeleton.TWO_LEGS, layers)
        assertFalse(r.rules.values.any { it == JointRule.MANNEQUIN })
        near("shoulder", p(360f, 200f), r.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint, 6f)
        near("foot", p(320f, 380f), r.puppet.bone(PuppetSkeletons.LEG_LEFT_LOWER)?.tip, 6f)
        near("neck", p(300f, 130f), r.puppet.bone(PuppetSkeletons.HEAD)?.joint, 6f)
    }

    @Test
    fun noBodyNoPuppet() {
        val r = PuppetRig.rig(Skeleton.TWO_LEGS, w, h, layers(CharacterPart.HEAD to head, CharacterPart.BODY to null), "x", "d")
        assertEquals(RigResult.NoBody, r)
        assertEquals(RigResult.NoBody, PuppetRig.rig(Skeleton.TWO_LEGS, w, h, emptyMap(), "x", "d"))
    }

    @Test
    fun jointsPlacedByHandAreKeptUnlessTheirPartMovedFar() {
        val first = rigged(Skeleton.TWO_LEGS, twoLegs()).puppet
        val fixed = PuppetSolve.moveJoint(first, PuppetSkeletons.ARM_LEFT_UPPER, p(740f, 410f))
        val tipFixed = PuppetSolve.moveTip(fixed, PuppetSkeletons.ARM_LEFT_LOWER, p(890f, 395f))
        // made again from the same drawing (a little more painted elsewhere): kept
        val again = rigged(Skeleton.TWO_LEGS, twoLegs(tail = bar(700f, 500f, 1000f, 500f, 15f)), before = tipFixed)
        near("kept", p(740f, 410f), again.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)?.joint, 0.01f)
        near("kept tip", p(890f, 395f), again.puppet.bone(PuppetSkeletons.ARM_LEFT_LOWER)?.tip, 0.01f)
        assertEquals(JointRule.HAND_PLACED, again.rules[PuppetSkeletons.ARM_LEFT_UPPER])
        assertTrue(PuppetSkeletons.ARM_LEFT_UPPER in again.puppet.handPlaced)
        // the arm redrawn far away: rigged afresh
        val moved = rigged(Skeleton.TWO_LEGS, twoLegs(arm = bar(720f, 600f, 900f, 600f, 20f)), before = tipFixed)
        assertTrue(moved.puppet.bone(PuppetSkeletons.ARM_LEFT_UPPER)!!.joint.y > 560f)
        assertFalse(PuppetSkeletons.ARM_LEFT_UPPER in moved.puppet.handPlaced)
    }

    @Test
    fun theDollsOwnShapesRigNearTheMannequin() {
        // every skeleton's guide shapes, each part in its own layer, rigged: no joint far from the guide's
        for (skeleton in Skeleton.entries) {
            val at = CharacterGuide.place(w, h)
            val layers = CharacterGuide.shapes(skeleton).mapKeys { it.key.layerName }.mapValues { (_, shapes) ->
                grid(Paint { x, y ->
                    shapes.any { s ->
                        val gx = (x - at.left) / at.side
                        val gy = (y - at.top) / at.side
                        when (s) {
                            is GuideShape.Circle -> hypot(gx - s.x, gy - s.y) <= s.r
                            is GuideShape.Oval -> ((gx - s.x) / s.rx).let { it * it } + ((gy - s.y) / s.ry).let { it * it } <= 1f
                            is GuideShape.Bar -> PuppetSolve.distanceToSegment(PuppetPoint(gx, gy), PuppetPoint(s.x1, s.y1), PuppetPoint(s.x2, s.y2)) <= s.r
                        }
                    }
                })
            }
            val r = rigged(skeleton, layers)
            val guide = PuppetSkeletons.defaultBones(skeleton, w, h).associateBy { it.name }
            for (b in r.puppet.bones) {
                if (b.name == PuppetSkeletons.BODY) continue
                val g = guide.getValue(b.name)
                // (a four-leg pair drawn touching is one leg, so its joints are a looser fit)
                val within = if (skeleton == Skeleton.FOUR_LEGS) 0.06f else 0.035f
                near("$skeleton ${b.name} joint", g.joint, b.joint, at.side * within)
            }
            // (the guide's two front legs, and its two back legs, touch: each pair is one piece, so one leg)
            val pairs = setOf(PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER, PuppetSkeletons.BACK_LEG_2_UPPER, PuppetSkeletons.BACK_LEG_2_LOWER)
            assertEquals("$skeleton has every bone", PuppetSkeletons.boneNames(skeleton).toSet() - pairs, r.puppet.bones.map { it.name }.toSet() - pairs)
            assertTrue("$skeleton as drawn is within its limits", PuppetSolve.pastLimits(r.puppet, Pose()).isEmpty())
        }
    }
}
