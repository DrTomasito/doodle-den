package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Animation A3: characters drawn without the limbs a move needs still get every move they are offered, done sensibly. */
class PuppetMovesLimbsTest {
    private val fps = FilmPlans.FPS
    private val two = PuppetMoves.doll(MoveRig.TWO_LEGS)
    private val four = PuppetMoves.doll(MoveRig.FOUR_LEGS)
    private val winged = PuppetMoves.doll(MoveRig.WINGS)

    private val legs = listOf(PuppetSkeletons.LEG_LEFT_UPPER, PuppetSkeletons.LEG_LEFT_LOWER, PuppetSkeletons.LEG_RIGHT_UPPER, PuppetSkeletons.LEG_RIGHT_LOWER)
    private val fourLegs = listOf(
        PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER, PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER,
        PuppetSkeletons.BACK_LEG_1_UPPER, PuppetSkeletons.BACK_LEG_1_LOWER, PuppetSkeletons.BACK_LEG_2_UPPER, PuppetSkeletons.BACK_LEG_2_LOWER,
    )
    private val leftArm = listOf(PuppetSkeletons.ARM_LEFT_UPPER, PuppetSkeletons.ARM_LEFT_LOWER)
    private val rightArm = listOf(PuppetSkeletons.ARM_RIGHT_UPPER, PuppetSkeletons.ARM_RIGHT_LOWER)

    /** [p] drawn without [bones] (and any picture only they carried). */
    private fun without(p: Puppet, bones: List<String>, id: String): Puppet = p.copy(
        id = id,
        bones = p.bones.filter { it.name !in bones },
        parts = p.parts.mapNotNull { part ->
            if (part.bones.isNotEmpty() && part.bones.all { it in bones }) null else part.copy(bones = part.bones.filter { it !in bones })
        },
    )

    /** [p] with only [bones]. */
    private fun only(p: Puppet, bones: List<String>, id: String) = without(p, p.bones.map { it.name }.filter { it !in bones }, id)

    private val noLegs = without(two, legs, "no legs")
    private val noArms = without(two, leftArm + rightArm, "no arms")
    private val rightArmOnly = without(two, leftArm, "only the right arm")
    private val oneLeg = without(two, legs.filter { "right" in it }, "one leg")
    private val bodyAndHead = only(two, listOf(PuppetSkeletons.BODY, PuppetSkeletons.HEAD), "body and head")
    private val oneBone = only(two, listOf(PuppetSkeletons.BODY), "one bone")
    private val zeroLength = two.copy(id = "a zero-length bone", bones = two.bones.map { if (it.name == PuppetSkeletons.ARM_LEFT_LOWER) it.copy(tip = it.joint) else it })
    private val wingsNoLegs = without(winged, legs, "wings, no legs")
    private val fourNoLegs = without(four, fourLegs, "four legs, none drawn")
    private val fourNoNearFront = without(four, listOf(PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER), "no near front leg")
    private val fourNoFront = without(four, fourLegs.take(4), "no front legs")
    private val everyOne = listOf(noLegs, noArms, rightArmOnly, oneLeg, bodyAndHead, oneBone, zeroLength, wingsNoLegs, fourNoLegs, fourNoNearFront, fourNoFront)

    @Test
    fun everyMoveOfferedIsThereAndPlaysWithoutBreaking() {
        for (p in everyOne) {
            val offered = PuppetMoves.kindsFor(p)
            assertTrue("${p.id}: offered moves", offered.isNotEmpty())
            for (kind in MoveKind.entries) {
                val move = PuppetMoves.move(kind, p)
                if (kind !in offered) {
                    assertNull("${p.id}: $kind not offered, so none", move)
                    continue
                }
                assertNotNull("${p.id}: $kind is offered, so there", move)
                assertTrue("${p.id}: $kind has frames", move!!.frames.size >= 2)
                for ((i, pose) in PuppetPlay.pictures(p, move, fps).withIndex()) {
                    val s = pose.shift
                    assertTrue("${p.id} $kind picture $i: a real place ($s)", listOf(s.x, s.y, s.turn, s.size, s.stretch).all { it.isFinite() })
                    assertTrue("${p.id} $kind picture $i: real directions", pose.directions.values.all { it.isFinite() })
                    for (b in PuppetSolve.bonePlaces(p, pose).values) assertTrue("${p.id} $kind picture $i: real places", b.tip.x.isFinite() && b.tip.y.isFinite())
                }
                // its button's picture can be drawn
                PuppetSticks.figure(p, PuppetMoves.keyPose(kind, PuppetMoves.rigOf(p), p, move))
            }
            assertEquals("${p.id}: forPuppet gives each offered move", offered.map { it.id }, PuppetMoves.forPuppet(p).map { it.id })
        }
        // a one-bone character is one piece; tail and wings moves need tails and wings
        assertEquals(MoveRig.ONE_PIECE, PuppetMoves.rigOf(oneBone))
        assertTrue(MoveKind.WAG !in PuppetMoves.kindsFor(bodyAndHead) && MoveKind.FLAP !in PuppetMoves.kindsFor(bodyAndHead))
        assertTrue(MoveKind.FLAP in PuppetMoves.kindsFor(wingsNoLegs))
    }

    @Test
    fun nothingSinksIntoTheGroundOnAnyOfThem() {
        val bad = ArrayList<String>()
        val ground = PuppetMovesGroundTest()
        for (p in everyOne) for ((id, i, depth) in ground.deepest(p)) if (depth > 0.01f) bad += "${p.id} $id: ${"%.3f".format(depth)} deep at picture $i"
        assertTrue("under the ground:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun withoutLegsTheMovesThatNeedThemAreDoneWithTheWholeBodyAndTheArmsJoinIn() {
        val needLegs = listOf(MoveKind.WALK, MoveKind.RUN, MoveKind.JUMP, MoveKind.KARATE_KICK)
        for (p in listOf(noLegs, bodyAndHead, wingsNoLegs, fourNoLegs)) {
            for (kind in needLegs) assertEquals("${p.id} $kind", MoveVersion.WHOLE_BODY, PuppetMoves.versionFor(kind, p))
            for (kind in listOf(MoveKind.IDLE, MoveKind.DANCE, MoveKind.FALL_OVER)) assertEquals("${p.id} $kind", MoveVersion.AS_WRITTEN, PuppetMoves.versionFor(kind, p))
            // it hops: it leaves the ground and squashes, as a one-piece character does
            val walk = PuppetMoves.move(MoveKind.WALK, p)!!
            assertTrue("${p.id}: the walk hops", walk.frames.map { it.pose.shift.y }.let { it.max() - it.min() } > 0.05f)
            assertTrue("${p.id}: the walk squashes", walk.frames.map { it.pose.shift.stretch }.let { it.max() - it.min() } > 0.1f)
        }
        // the arms it has swing on the walk and go up in the jump
        for (p in listOf(noLegs, wingsNoLegs)) {
            val swing = PuppetPlay.pictures(p, PuppetMoves.move(MoveKind.WALK, p)!!, fps).map { PuppetSolve.angles(p, it).getValue(PuppetSkeletons.ARM_LEFT_UPPER) }
            assertTrue("${p.id}: the arms swing (${swing.min()}..${swing.max()})", swing.max() - swing.min() > 20f)
            val jump = PuppetMoves.move(MoveKind.JUMP, p)!!
            val up = PuppetPlay.pictures(p, jump, fps).any { pose ->
                val b = PuppetSolve.bonePlaces(p, pose)
                b.getValue(PuppetSkeletons.ARM_LEFT_LOWER).tip.y < b.getValue(PuppetSkeletons.ARM_LEFT_UPPER).joint.y
            }
            assertTrue("${p.id}: the arms go up in the jump", up)
        }
        // wings lift on the way up
        val flapUp = PuppetPlay.pictures(wingsNoLegs, PuppetMoves.move(MoveKind.JUMP, wingsNoLegs)!!, fps).map { PuppetSolve.turns(wingsNoLegs, it).getValue(PuppetSkeletons.WING_LEFT) }
        assertTrue("the wings join in (${flapUp.min()}..${flapUp.max()})", flapUp.max() - flapUp.min() > 15f)
        // a four-legged one without legs: the tail joins in
        val tail = PuppetPlay.pictures(fourNoLegs, PuppetMoves.move(MoveKind.WALK, fourNoLegs)!!, fps).map { PuppetSolve.turns(fourNoLegs, it).getValue(PuppetSkeletons.TAIL_1) }
        assertTrue("the tail sways (${tail.min()}..${tail.max()})", tail.max() - tail.min() > 10f)
    }

    @Test
    fun onOneLegItHopsTheWalkRunAndKickAndJumpsOnIt() {
        for (kind in listOf(MoveKind.WALK, MoveKind.RUN, MoveKind.KARATE_KICK)) assertEquals("$kind", MoveVersion.WHOLE_BODY, PuppetMoves.versionFor(kind, oneLeg))
        for (kind in listOf(MoveKind.JUMP, MoveKind.WAVE, MoveKind.DANCE, MoveKind.FALL_OVER, MoveKind.IDLE)) assertEquals("$kind", MoveVersion.AS_WRITTEN, PuppetMoves.versionFor(kind, oneLeg))
        // the hop stands on its one foot between hops
        val h = PuppetSolve.height(oneLeg)
        val ground = PuppetSolve.bonePlaces(oneLeg, PuppetSkeletons.standingPose(Skeleton.TWO_LEGS)).getValue(PuppetSkeletons.LEG_LEFT_LOWER).tip.y
        val feet = PuppetPlay.pictures(oneLeg, PuppetMoves.move(MoveKind.WALK, oneLeg)!!, fps).map { (ground - PuppetSolve.bonePlaces(oneLeg, it).getValue(PuppetSkeletons.LEG_LEFT_LOWER).tip.y) / h }
        assertEquals("its foot comes down on the ground", 0f, feet.min(), 0.01f)
        assertTrue("and leaves it", feet.max() > 0.08f)
        // a four-legged one with one leg missing still walks on the others
        assertEquals(MoveVersion.AS_WRITTEN, PuppetMoves.versionFor(MoveKind.WALK, fourNoNearFront))
    }

    @Test
    fun withoutTheWavingArmItWavesTheOtherAndWithoutArmsItWiggles() {
        assertEquals(MoveVersion.AS_WRITTEN, PuppetMoves.versionFor(MoveKind.WAVE, two))
        assertEquals(MoveVersion.OTHER_SIDE, PuppetMoves.versionFor(MoveKind.WAVE, rightArmOnly))
        assertEquals(MoveVersion.WHOLE_BODY, PuppetMoves.versionFor(MoveKind.WAVE, noArms))
        assertEquals(MoveVersion.WHOLE_BODY, PuppetMoves.versionFor(MoveKind.WAVE, bodyAndHead))
        // the right arm goes up above its shoulder
        val wave = PuppetMoves.move(MoveKind.WAVE, rightArmOnly)!!
        val up = PuppetPlay.pictures(rightArmOnly, wave, fps).count { pose ->
            val b = PuppetSolve.bonePlaces(rightArmOnly, pose)
            b.getValue(PuppetSkeletons.ARM_RIGHT_LOWER).tip.y < b.getValue(PuppetSkeletons.ARM_RIGHT_UPPER).joint.y
        }
        assertTrue("the right arm waves ($up pictures up)", up > 10)
        // with no arms, the whole body rocks from side to side
        for (p in listOf(noArms, bodyAndHead)) {
            val turns = PuppetPlay.pictures(p, PuppetMoves.move(MoveKind.WAVE, p)!!, fps).map { it.shift.turn }
            assertTrue("${p.id}: it wiggles (${turns.min()}..${turns.max()})", turns.min() < -6f && turns.max() > 6f)
        }
        // on four legs: no near front leg, it waves the far one; no front legs, it wiggles
        assertEquals(MoveVersion.OTHER_SIDE, PuppetMoves.versionFor(MoveKind.WAVE, fourNoNearFront))
        assertEquals(MoveVersion.WHOLE_BODY, PuppetMoves.versionFor(MoveKind.WAVE, fourNoFront))
        fun pawUp(p: Puppet, upper: String, lower: String) = PuppetPlay.pictures(p, PuppetMoves.move(MoveKind.WAVE, p)!!, fps).maxOf { pose ->
            val b = PuppetSolve.bonePlaces(p, pose)
            (b.getValue(upper).joint.y - b.getValue(lower).tip.y) / PuppetSolve.height(p)
        }
        val paw = pawUp(fourNoNearFront, PuppetSkeletons.FRONT_LEG_2_UPPER, PuppetSkeletons.FRONT_LEG_2_LOWER)
        val near = pawUp(four, PuppetSkeletons.FRONT_LEG_1_UPPER, PuppetSkeletons.FRONT_LEG_1_LOWER)
        assertEquals("the far front paw comes up as the near one does ($paw, $near)", near, paw, 0.02f)
    }
}
