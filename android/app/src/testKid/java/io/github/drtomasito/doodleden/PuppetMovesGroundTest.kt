package io.github.drtomasito.doodleden

import org.junit.Assert.assertTrue
import org.junit.Test

/** Animation A3: no ready-made move puts any of the character under the ground, at any picture of a saved movie. */
class PuppetMovesGroundTest {
    private val fps = FilmPlans.FPS

    private val feet = listOf(
        PuppetSkeletons.LEG_LEFT_LOWER, PuppetSkeletons.LEG_RIGHT_LOWER,
        PuppetSkeletons.FRONT_LEG_1_LOWER, PuppetSkeletons.FRONT_LEG_2_LOWER, PuppetSkeletons.BACK_LEG_1_LOWER, PuppetSkeletons.BACK_LEG_2_LOWER,
    )

    /** The lowest point (page y) of [pose]: every bone end, and every corner of a picture the body or head alone carries. */
    private fun lowest(puppet: Puppet, pose: Pose): Float {
        val frame = PuppetSolve.solve(puppet, pose)
        var low = -Float.MAX_VALUE
        for (b in frame.bones.values) low = maxOf(low, b.joint.y, b.tip.y)
        for (d in frame.parts) {
            if (d.part.bones.isNotEmpty() && !setOf(PuppetSkeletons.BODY, PuppetSkeletons.HEAD).containsAll(d.part.bones)) continue
            val w = d.part.box.width.toFloat()
            val h = d.part.box.height.toFloat()
            for ((x, y) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) low = maxOf(low, d.map(x, y).y)
        }
        return low
    }

    /** Where [puppet] stands (page y): its lowest foot standing, or with no feet its lowest point standing (one piece: as drawn). */
    private fun ground(puppet: Puppet): Float {
        val has = puppet.bones.map { it.name }.filter { it in feet }
        if (has.isEmpty()) return lowest(puppet, if (puppet.bones.size < 2) Pose() else PuppetSkeletons.standingPose(puppet.skeleton))
        val places = PuppetSolve.bonePlaces(puppet, PuppetSkeletons.standingPose(puppet.skeleton))
        return has.maxOf { places.getValue(it).tip.y }
    }

    /** Every move [puppet] is offered, and how deep under the ground (character heights) it goes at its worst picture. */
    internal fun deepest(puppet: Puppet): List<Triple<String, Int, Float>> {
        val h = PuppetSolve.height(puppet)
        val g = ground(puppet)
        return PuppetMoves.kindsFor(puppet).map { kind ->
            val move = PuppetMoves.move(kind, puppet)!!
            val pics = PuppetPlay.pictures(puppet, move, fps)
            val depth = pics.map { (lowest(puppet, it) - g) / h }
            val i = depth.indices.maxBy { depth[it] }
            Triple(kind.id, i, depth[i])
        }
    }

    @Test
    fun noMoveSinksIntoTheGroundBetweenItsKeys() {
        val bad = ArrayList<String>()
        for (rig in MoveRig.entries) {
            val doll = PuppetMoves.doll(rig)
            for ((id, i, depth) in deepest(doll)) {
                if (depth > 0.01f) bad += "$rig $id: ${"%.3f".format(depth)} deep at ${"%.0f".format(i * 1000f / fps)} ms"
            }
        }
        assertTrue("under the ground:\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
