package io.github.drtomasito.doodleden

// Animation A3: the whole-body versions of the moves that need legs, for a character drawn without
// them (or, for Walk, Run and Karate kick, with only one leg). It hops, rocks and spins as a
// one-piece character does (OnePieceMoves), standing on its whole shape (or its one foot), and the
// parts it does have join in: arms swing out and fly up, a tail sways, wings lift on the way up,
// the head tilts against the rocking. Parts it lacks are dropped when the move is fitted to it.

internal object WholeBodyMoves {
    /** How far the wings fold down (as in TwoLegMoves). */
    private const val FOLD = 35f

    /** The arms (page directions as if upright, as TwoLegMoves writes them): left upper and forearm, right upper and forearm. */
    private data class Arms(val armL: Float, val foreL: Float, val armR: Float, val foreR: Float)

    private val DOWN = Arms(90f, 90f, 90f, 90f)
    private val TUCK = Arms(104f, 96f, 76f, 84f)
    private val UP = Arms(-55f, -75f, 235f, 255f)
    private val WIDE = Arms(5f, -10f, 175f, 190f)
    private val OUT = Arms(40f, 30f, 140f, 150f)

    /** The arms swing out to one side ([side] -1: the left arm out, 1: the right), by [far]. */
    private fun swing(side: Int, far: Float) = if (side < 0) {
        Arms(90f - far, 90f - far * 1.2f, 90f + far * 0.3f, 90f + far * 0.3f)
    } else {
        Arms(90f - far * 0.3f, 90f - far * 0.3f, 90f + far, 90f + far * 1.2f)
    }

    /** [kind] as a whole-body move for a character of [rig] (with whatever parts it has), or null if the move has no such version. */
    fun keys(kind: MoveKind, rig: MoveRig): List<Key>? {
        val base = OnePieceMoves.keys(kind) ?: return null
        return base.mapIndexed { i, k ->
            val s = k.pose.shift
            val lifted = (k.ground as? Ground.Shape)?.lift ?: 0f
            val p = when (rig) {
                MoveRig.FOUR_LEGS -> FourLegMoves.pose(head = -s.turn * 0.6f + if (lifted > 0.1f) -6f else 0f, tail = tailOf(kind, i, s.turn, lifted))
                else -> {
                    val a = armsOf(kind, i, s.turn, lifted)
                    TwoLegMoves.pose(
                        head = -s.turn * 0.6f,
                        armL = a.armL, foreL = a.foreL, armR = a.armR, foreR = a.foreR,
                        tail = tailOf(kind, i, s.turn, lifted),
                        wings = if (lifted > 0.05f) FOLD - 30f else FOLD,
                    )
                }
            }
            k.copy(pose = Pose(p.directions, s, k.pose.face))
        }
    }

    /** The arms at key [i] of [kind]'s whole-body version, which leans by [turn] and is [lift] off the ground. */
    private fun armsOf(kind: MoveKind, i: Int, turn: Float, lift: Float): Arms = when (kind) {
        // the arms swing out on the side it leans to, and lift a little on each hop
        MoveKind.WALK -> if (lift > 0f) Arms(78f, 74f, 102f, 106f) else swing(if (turn < 0f) -1 else 1, 45f)
        MoveKind.RUN -> if (lift > 0f) Arms(70f, 60f, 110f, 120f) else swing(if (turn < 0f) -1 else 1, 70f)
        // tucked in the crouch, up to the sky going up and at the top, wide coming down, out on landing
        MoveKind.JUMP -> when (i) {
            1, 5 -> if (i == 1) TUCK else OUT
            2, 3 -> UP
            4 -> WIDE
            else -> DOWN
        }
        // tucked in the crouch and the squash, flung wide through the spin
        MoveKind.KARATE_KICK -> when (i) {
            1, 6 -> TUCK
            2, 3, 4, 5 -> WIDE
            else -> DOWN
        }
        // a wiggle: the arms (if it has some) swing with it
        MoveKind.WAVE -> if (turn < -1f) swing(-1, 30f) else if (turn > 1f) swing(1, 30f) else DOWN
        else -> DOWN
    }

    /** The tail at key [i]: swaying against the lean, up at the top of a jump. */
    private fun tailOf(kind: MoveKind, i: Int, turn: Float, lift: Float): Float = when (kind) {
        MoveKind.JUMP -> when (i) {
            1, 5 -> -20f
            3 -> 25f
            else -> 0f
        }
        MoveKind.KARATE_KICK -> if (lift > 0f) 30f else 0f
        else -> (-turn * 2f).coerceIn(-30f, 30f)
    }
}
