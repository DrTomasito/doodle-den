package io.github.drtomasito.doodleden

// Animation A3: gliding through a move's frames in one flowing curve (Move.curve, with Smooth
// "A little"), as an animator's spline does, instead of easing to a stop at every frame.
//
// Smooth "A little" eases into and out of each frame: right for a pose he made, but a walk's arms
// would stop at the middle of every swing. Here every number of the pose (each bone's turn, the
// shift's place, size, turn and squash) follows a monotone cubic through the frames (Fritsch and
// Butland's slopes, using each frame's own time): it keeps moving through a frame that lies between
// its neighbours, stops at a frame where it turns back (the top of a wave, the bottom of a crouch),
// and never goes past a frame, so a bone stays within its limit and a hold stays still. A move
// played once starts and ends at rest; a looping one runs from its last frame into its first.

internal object PuppetGlide {
    /** Slopes this small count as flat (a frame repeated is a hold). */
    private const val FLAT = 1e-5f

    /**
     * The pose of [move] on [puppet], [s] (0..1) of the way through visit [k] of [order] (one
     * round's frames), in lap [lap]; [moreLaps] if the move goes round again after this one.
     */
    fun through(puppet: Puppet, move: Move, order: List<Int>, k: Int, lap: Int, moreLaps: Boolean, s: Float): Pose {
        val n = order.size
        val loops = move.end != SmoothEnd.ONCE
        val a = move.frames[order[k]]
        val b = move.frames[if (k + 1 < n) order[k + 1] else order[0]]
        val before = when {
            k > 0 -> move.frames[order[k - 1]]
            loops || lap > 0 -> move.frames[order[n - 1]]
            else -> null
        }
        val after = when {
            k + 2 < n -> move.frames[order[k + 2]]
            loops || moreLaps -> move.frames[order[(k + 2) % n]]
            else -> null
        }
        return between(puppet, before?.pose, a.pose, b.pose, after?.pose, before?.length?.toFloat() ?: 1f, a.length.toFloat(), b.length.toFloat(), s.coerceIn(0f, 1f))
    }

    /**
     * [s] of the way from [p1] to [p2] (taking [d1] ms), the curve's slopes set by the frames either
     * side: [p0] [d0] ms before [p1], and [p3] [d2] ms after [p2] (none: at rest there).
     */
    fun between(puppet: Puppet, p0: Pose?, p1: Pose, p2: Pose, p3: Pose?, d0: Float, d1: Float, d2: Float, s: Float): Pose {
        val rig = Rig(puppet)
        fun turnsOf(p: Pose) = PuppetSolve.turnsOf(rig, PuppetSolve.worlds(rig, p))
        val t0 = p0?.let { turnsOf(it) }
        val t1 = turnsOf(p1)
        val t2 = turnsOf(p2)
        val t3 = p3?.let { turnsOf(it) }
        val out = LinkedHashMap<String, Float>()
        for (bone in rig.order) {
            val name = bone.name
            val limit = bone.limit.takeIf { rig.parent[name] != null }
            out[name] = if (limit == null) {
                angle(t0?.get(name), t1.getValue(name), t2.getValue(name), t3?.get(name), d0, d1, d2, s)
            } else {
                val span = limit.to - limit.from
                val u = cubic(
                    t0?.get(name)?.let { along(limit, it) }, along(limit, t1.getValue(name)), along(limit, t2.getValue(name)),
                    t3?.get(name)?.let { along(limit, it) }, d0, d1, d2, s,
                )
                limit.from + u.coerceIn(0f, span)
            }
        }
        val a = p1.shift
        val b = p2.shift
        val c0 = p0?.shift
        val c3 = p3?.shift
        val shift = PoseShift(
            x = cubic(c0?.x, a.x, b.x, c3?.x, d0, d1, d2, s),
            y = cubic(c0?.y, a.y, b.y, c3?.y, d0, d1, d2, s),
            size = cubic(c0?.size, a.size, b.size, c3?.size, d0, d1, d2, s).coerceAtLeast(0.01f),
            turn = angle(c0?.turn, a.turn, b.turn, c3?.turn, d0, d1, d2, s),
            flipped = if (s < 0.5f) a.flipped else b.flipped,
            stretch = cubic(c0?.stretch, a.stretch, b.stretch, c3?.stretch, d0, d1, d2, s).coerceAtLeast(0.05f),
        )
        val base = Pose(shift = shift, face = if (s < 0.5f) p1.face else p2.face)
        return PuppetSolve.poseFrom(rig, PuppetSolve.worldsFromTurns(rig, out), base)
    }

    /** An angle along the curve, each step the short way round. */
    private fun angle(v0: Float?, v1: Float, v2: Float, v3: Float?, d0: Float, d1: Float, d2: Float, s: Float): Float {
        val b = v1 + PuppetMath.turn(v1, v2)
        val a = v0?.let { v1 - PuppetMath.turn(it, v1) }
        val c = v3?.let { b + PuppetMath.turn(v2, it) }
        return PuppetMath.normalize(cubic(a, v1, b, c, d0, d1, d2, s))
    }

    /** Where [turn] lies along [limit]'s allowed range, 0 at its start (as PuppetPlay's blend measures it). */
    private fun along(limit: Limit, turn: Float): Float {
        val span = limit.to - limit.from
        val d = PuppetMath.wrap360(limit.clamp(turn) - limit.from)
        return when {
            d <= span -> d
            d > 180f + span / 2f -> 0f
            else -> span
        }
    }

    /** The monotone cubic from [v1] to [v2] at [s]: Hermite, with the slopes from [slope]. */
    fun cubic(v0: Float?, v1: Float, v2: Float, v3: Float?, d0: Float, d1: Float, d2: Float, s: Float): Float {
        if (s <= 0f) return v1
        if (s >= 1f) return v2
        val m1 = slope(v0, v1, v2, d0, d1) * d1
        val m2 = slope(v1, v2, v3, d1, d2) * d1
        val s2 = s * s
        val s3 = s2 * s
        return (2f * s3 - 3f * s2 + 1f) * v1 + (s3 - 2f * s2 + s) * m1 + (-2f * s3 + 3f * s2) * v2 + (s3 - s2) * m2
    }

    /**
     * The slope (per ms) at [c], between [p] ([dp] ms before) and [n] ([dn] ms after): 0 at an end
     * (none either side), a hold or a turning point; else Fritsch and Butland's weighted harmonic
     * mean, which never overshoots.
     */
    fun slope(p: Float?, c: Float, n: Float?, dp: Float, dn: Float): Float {
        if (p == null || n == null || dp <= 0f || dn <= 0f) return 0f
        val a = (c - p) / dp
        val b = (n - c) / dn
        if (kotlin.math.abs(a) < FLAT || kotlin.math.abs(b) < FLAT || (a > 0f) != (b > 0f)) return 0f
        return 3f * (dp + dn) / ((2f * dn + dp) / a + (dn + 2f * dp) / b)
    }
}
