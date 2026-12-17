package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Animation A1: the three skeletons' tables are whole, and the default puppet fits any canvas. */
class PuppetSkeletonsTest {
    @Test
    fun theBoneNamesAreTheFixedOnes() {
        assertEquals(
            listOf(
                "body", "head", "arm_left_upper", "arm_left_lower", "arm_right_upper", "arm_right_lower",
                "leg_left_upper", "leg_left_lower", "leg_right_upper", "leg_right_lower", "tail_1", "tail_2", "tail_3",
            ),
            PuppetSkeletons.boneNames(Skeleton.TWO_LEGS),
        )
        assertEquals(PuppetSkeletons.boneNames(Skeleton.TWO_LEGS) + listOf("wing_left", "wing_right"), PuppetSkeletons.boneNames(Skeleton.WINGS))
        assertEquals(
            listOf(
                "body", "head",
                "front_leg_1_upper", "front_leg_1_lower", "front_leg_2_upper", "front_leg_2_lower",
                "back_leg_1_upper", "back_leg_1_lower", "back_leg_2_upper", "back_leg_2_lower",
                "tail_1", "tail_2", "tail_3",
            ),
            PuppetSkeletons.boneNames(Skeleton.FOUR_LEGS),
        )
    }

    @Test
    fun everyTableIsWhole() {
        for (s in Skeleton.entries) {
            val t = PuppetSkeletons.table(s)
            val names = t.bones.map { it.name }
            assertEquals("$s: no bone twice", names.size, names.toSet().size)
            assertEquals("$s: one root", 1, t.bones.count { it.parent == null })
            t.bones.forEachIndexed { i, b ->
                if (b.parent != null) {
                    val at = names.indexOf(b.parent)
                    assertTrue("$s: ${b.name}'s parent ${b.parent} exists, before it", at in 0 until i)
                    assertNotNull("$s: ${b.name} has a limit", b.limit)
                } else {
                    assertNull("$s: the root turns freely", b.limit)
                }
            }
            // Every part and every face is in the table (not the body's fallback), and its bones exist.
            for (part in CharacterRules.parts(s) + CharacterRules.FACES) {
                assertTrue("$s: ${part.layerName} is in the table", PuppetSkeletons.carries(s, part.layerName))
                val bones = PuppetSkeletons.bonesFor(s, part.layerName)
                assertTrue("$s: ${part.layerName} has a bone", bones.isNotEmpty())
                for (b in bones) assertNotNull("$s: ${part.layerName}'s bone $b exists", t.bone(b))
                for (piece in PuppetSkeletons.pieces(s, part)) {
                    assertTrue("$s: $piece is in the table", PuppetSkeletons.carries(s, piece))
                    for (b in PuppetSkeletons.bonesFor(s, piece)) assertNotNull("$s: $piece's bone $b exists", t.bone(b))
                    assertNotNull("$s: $piece has a place in the stack", PuppetSkeletons.stackPlace(s, piece))
                }
                assertNotNull("$s: ${part.layerName} has a place in the stack", PuppetSkeletons.stackPlace(s, part.layerName))
            }
            // A part's bones run root first, each the parent of the next.
            for ((layer, bones) in t.carriers) {
                for (k in 1 until bones.size) assertEquals("$s: $layer's bones are a chain", bones[k - 1], t.bone(bones[k])!!.parent)
            }
            // Every handle names a bone, its chain ends with it and runs parent to child.
            for (h in t.handles) {
                assertNotNull("$s: handle ${h.bone}", t.bone(h.bone))
                assertEquals("$s: handle ${h.bone}'s chain ends with it", h.bone, h.chain.last())
                for (k in 1 until h.chain.size) assertEquals("$s: handle ${h.bone}'s chain", h.chain[k - 1], t.bone(h.chain[k])!!.parent)
                if (h.chain.size == 2) assertTrue("$s: ${h.bone} bends one way", PuppetSkeletons.bendWay(s, h.bone) != 0)
            }
            // Arms and legs are limbs (a pose says where they point); the body, head, tails and wings are not.
            for (b in t.bones) {
                val limb = t.handles.any { it.chain.size == 2 && b.name in it.chain }
                assertEquals("$s: ${b.name} is a limb", limb, PuppetSkeletons.isLimb(s, b.name))
            }
            // Standing, and the doll as drawn, are within every limit.
            val doll = PuppetSkeletons.defaultPuppet(s, 2400, 1600)
            assertEquals("$s: standing is within the limits", emptyList<String>(), PuppetSolve.pastLimits(doll, PuppetSkeletons.standingPose(s)))
            assertEquals("$s: the doll as drawn is within the limits", emptyList<String>(), PuppetSolve.pastLimits(doll, Pose()))
            // A two-leg skeleton has no wings: its table does not pretend to carry them.
            if (s == Skeleton.TWO_LEGS) assertFalse(PuppetSkeletons.carries(s, "Left wing"))
            // Mirror pairs exist; for facing-you skeletons their limits are each other's mirror.
            for ((l, r) in t.mirrorPairs) {
                val a = t.bone(l)!!
                val b = t.bone(r)!!
                if (t.mirrorTurns) {
                    val m = a.limit!!.mirrored()
                    assertEquals("$s: $l and $r limits mirror", 0f, PuppetMath.normalize(m.from - b.limit!!.from), 1e-3f)
                    assertEquals("$s: $l and $r limits mirror", m.to - m.from, b.limit!!.to - b.limit!!.from, 1e-3f)
                    val sum = if (a.limb) 180f - a.standing - b.standing else a.standing + b.standing
                    assertEquals("$s: $l and $r stand as mirrors", 0f, PuppetMath.normalize(sum), 1e-3f)
                }
            }
        }
    }

    @Test
    fun handlesAreHandsFeetHeadTailAndWings() {
        assertEquals(
            setOf("arm_left_lower", "arm_right_lower", "leg_left_lower", "leg_right_lower", "head", "tail_3"),
            PuppetSkeletons.handles(Skeleton.TWO_LEGS).map { it.bone }.toSet(),
        )
        assertEquals(
            setOf("arm_left_lower", "arm_right_lower", "leg_left_lower", "leg_right_lower", "head", "tail_3", "wing_left", "wing_right"),
            PuppetSkeletons.handles(Skeleton.WINGS).map { it.bone }.toSet(),
        )
        assertEquals(
            setOf("front_leg_1_lower", "front_leg_2_lower", "back_leg_1_lower", "back_leg_2_lower", "head", "tail_3"),
            PuppetSkeletons.handles(Skeleton.FOUR_LEGS).map { it.bone }.toSet(),
        )
    }

    @Test
    fun elbowsAndKneesBendOneWayAndNeverFoldFlat() {
        for (s in Skeleton.entries) {
            for (h in PuppetSkeletons.handles(s).filter { it.chain.size == 2 }) {
                val limit = PuppetSkeletons.limit(s, h.bone)!!
                val way = PuppetSkeletons.bendWay(s, h.bone)
                assertTrue("$s ${h.bone}: straight is allowed", limit.allows(0f))
                assertTrue("$s ${h.bone}: bends its own way", limit.allows(way * 90f))
                assertTrue("$s ${h.bone}: never the other way", !limit.allows(-way * 10f))
                assertTrue("$s ${h.bone}: never folds flat", !limit.allows(way * 175f))
            }
        }
    }

    @Test
    fun piecesAndLayersReadBack() {
        assertEquals(CharacterPart.FRONT_LEGS, PuppetSkeletons.basePart("Front legs 2"))
        assertEquals(CharacterPart.LEFT_ARM, PuppetSkeletons.basePart("Left arm"))
        assertNull(PuppetSkeletons.basePart("Sky"))
        assertEquals(listOf("front_leg_2_upper", "front_leg_2_lower"), PuppetSkeletons.bonesFor(Skeleton.FOUR_LEGS, "Front legs 2"))
        assertEquals(listOf("head"), PuppetSkeletons.bonesFor(Skeleton.TWO_LEGS, "Face sad"))
        // Pieces stack where their layer does: the far one below, the near one above.
        val far = PuppetSkeletons.stackPlace(Skeleton.FOUR_LEGS, "Back legs 2")!!
        val near = PuppetSkeletons.stackPlace(Skeleton.FOUR_LEGS, "Back legs 1")!!
        val body = PuppetSkeletons.stackPlace(Skeleton.FOUR_LEGS, "Body")!!
        assertTrue(far < near && near < body)
        // Character mode's order is kept: the far arm behind the body, the near one in front, the faces on top.
        val two = { l: String -> PuppetSkeletons.stackPlace(Skeleton.TWO_LEGS, l)!! }
        assertTrue(two("Left arm") < two("Body") && two("Body") < two("Right arm") && two("Head") < two("Face happy"))
    }

    @Test
    fun theDefaultPuppetFitsEveryCanvas() {
        for (s in Skeleton.entries) {
            for ((w, h) in listOf(2400 to 1600, 1200 to 2000)) {
                val p = PuppetSkeletons.defaultPuppet(s, w, h)
                val side = minOf(w, h).toFloat()
                assertEquals(PuppetSkeletons.boneNames(s), p.bones.map { it.name })
                for (b in p.bones) {
                    for (pt in listOf(b.joint, b.tip)) {
                        assertTrue("$s $w×$h: ${b.name} inside", pt.x in 0f..w.toFloat() && pt.y in 0f..h.toFloat())
                    }
                    assertTrue("$s $w×$h: ${b.name} is ${b.length} long", b.length in side * 0.03f..side * 0.5f)
                }
                // The lower bone of each limb starts where the upper one ends.
                for (hd in PuppetSkeletons.handles(s).filter { it.chain.size >= 2 }) {
                    for (k in 1 until hd.chain.size) {
                        assertEquals(0f, p.bone(hd.chain[k - 1])!!.tip.distanceTo(p.bone(hd.chain[k])!!.joint), 0.01f)
                    }
                }
                for (part in p.parts) {
                    val box = part.box
                    assertTrue("$s $w×$h: ${part.layer}'s box", box.left >= 0 && box.top >= 0 && box.width > 0 && box.height > 0 && box.left + box.width <= w && box.top + box.height <= h)
                    for (b in part.bones) assertNotNull(p.bone(b))
                }
                assertEquals("$s: three faces", CharacterRules.FACES, p.faces)
                assertEquals("$s: stacked by order", p.parts.sortedBy { it.order }, p.parts)
                val layers = p.parts.map { it.layer }.toSet()
                for (part in CharacterRules.parts(s)) {
                    val pieces = PuppetSkeletons.pieces(s, part)
                    if (pieces.isEmpty()) assertTrue("$s: ${part.layerName}", part.layerName in layers) else assertTrue("$s: $pieces", layers.containsAll(pieces))
                }
                // Its height is the character's, from feet to the top of the head, a good part of the canvas.
                val height = PuppetSolve.height(p)
                assertTrue("$s $w×$h: height $height", height in side * 0.3f..side * 0.95f)
            }
        }
    }
}
