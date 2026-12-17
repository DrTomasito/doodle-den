package io.github.drtomasito.doodleden

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

// Animation A1: where everything is. From a puppet and a pose: every bone's joint and tip on the
// page, and for each part what a renderer needs to draw it (a matrix for a stiff part; a function
// moving any point of the picture for a bending one). Dragging a hand (the elbow solver, with
// limits), moving a joint, mirroring a pose. Conventions as in Puppet.kt (degrees clockwise, y down).
//
// Three spaces:
// - canvas: the drawing as drawn (bones' joint and tip, parts' boxes);
// - pose space: canvas pixels with the bones turned to the pose, the character upright, not moved,
//   not flipped. A pose's directions are angles in this space;
// - page: where it shows (the Stage, a movie picture). Pose space becomes page by the pose's own
//   placement (in character heights) and then the actor's placement (page pixels), both turning,
//   sizing and flipping about the puppet's anchor (its root joint as drawn).
//
// Ideas (not code) from research/ (permissive): the two-bone elbow solver with a chosen bend side
// (Rigby2D's pose.rs solve_ik, Bone-2D's ik.ts), limits applied after the solve (ToonCraft's
// bones/ik.rs), and the round bend of one picture across two bones.

/** Angle helpers, in degrees. */
object PuppetMath {
    /** [a] in 0 until 360. */
    fun wrap360(a: Float): Float {
        val r = a % 360f
        return if (r < 0f) r + 360f else r
    }

    /** [a] in (-180, 180]. */
    fun normalize(a: Float): Float {
        val r = wrap360(a)
        return if (r > 180f) r - 360f else r
    }

    /** The short turn from [from] to [to], in (-180, 180]. */
    fun turn(from: Float, to: Float): Float = normalize(to - from)

    /** [amount] of the way from [a] to [b], the short way round ([amount] outside 0..1 goes past). */
    fun lerpAngle(a: Float, b: Float, amount: Float): Float = a + turn(a, b) * amount

    /** The unit vector pointing [angle] degrees. */
    fun dir(angle: Float): PuppetPoint {
        val r = Math.toRadians(angle.toDouble())
        return PuppetPoint(cos(r).toFloat(), sin(r).toFloat())
    }

    /** 0 below [lo], 1 above [hi], an S-curve between. */
    fun smoothstep(lo: Float, hi: Float, x: Float): Float {
        if (hi <= lo) return if (x < lo) 0f else 1f
        val t = ((x - lo) / (hi - lo)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * A 2D transform: (x, y) becomes (a·x + c·y + tx, b·x + d·y + ty). For Android,
 * `android.graphics.Matrix().apply { setValues(m.androidValues()) }`.
 */
data class PuppetMatrix(val a: Float, val b: Float, val c: Float, val d: Float, val tx: Float, val ty: Float) {
    fun map(p: PuppetPoint): PuppetPoint = PuppetPoint(a * p.x + c * p.y + tx, b * p.x + d * p.y + ty)

    fun map(x: Float, y: Float): PuppetPoint = PuppetPoint(a * x + c * y + tx, b * x + d * y + ty)

    /** This, then [next]. */
    fun then(next: PuppetMatrix): PuppetMatrix = PuppetMatrix(
        a = next.a * a + next.c * b,
        b = next.b * a + next.d * b,
        c = next.a * c + next.c * d,
        d = next.b * c + next.d * d,
        tx = next.a * tx + next.c * ty + next.tx,
        ty = next.b * tx + next.d * ty + next.ty,
    )

    fun inverse(): PuppetMatrix {
        val det = a * d - b * c
        if (abs(det) < 1e-12f) return IDENTITY
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        return PuppetMatrix(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    /** Whether it mirrors (a flip). */
    val flips: Boolean get() = a * d - b * c < 0f

    /** The nine values of `android.graphics.Matrix.setValues`. */
    fun androidValues(): FloatArray = floatArrayOf(a, c, tx, b, d, ty, 0f, 0f, 1f)

    companion object {
        val IDENTITY = PuppetMatrix(1f, 0f, 0f, 1f, 0f, 0f)

        fun translate(x: Float, y: Float) = PuppetMatrix(1f, 0f, 0f, 1f, x, y)

        fun rotate(degrees: Float): PuppetMatrix {
            val r = Math.toRadians(degrees.toDouble())
            val co = cos(r).toFloat()
            val si = sin(r).toFloat()
            return PuppetMatrix(co, si, -si, co, 0f, 0f)
        }

        fun scale(k: Float) = PuppetMatrix(k, 0f, 0f, k, 0f, 0f)

        fun scale(x: Float, y: Float) = PuppetMatrix(x, 0f, 0f, y, 0f, 0f)

        /** Left and right swapped about x = 0. */
        val FLIP_X = PuppetMatrix(-1f, 0f, 0f, 1f, 0f, 0f)

        /** Turning by [degrees] about [center]. */
        fun rotateAbout(center: PuppetPoint, degrees: Float): PuppetMatrix =
            translate(-center.x, -center.y).then(rotate(degrees)).then(translate(center.x, center.y))
    }
}

/** A bone on the page: its [joint], its [tip], and the way it points there ([angle], degrees). */
data class BonePlace(val joint: PuppetPoint, val tip: PuppetPoint, val angle: Float)

/** How to draw a part. Its picture's own pixels run 0..box.width, 0..box.height. */
sealed class PartDraw {
    abstract val part: Part

    /** Where the picture's point ([x], [y]) shows on the page. */
    abstract fun map(x: Float, y: Float): PuppetPoint

    /**
     * The picture as a grid of [columns] × [rows] cells, each corner moved to the page: the
     * `verts` of `Canvas.drawBitmapMesh(bitmap, columns, rows, verts, 0, null, 0, null)` (x, y
     * pairs, row by row, top left first).
     */
    fun mesh(columns: Int, rows: Int): FloatArray {
        val cols = columns.coerceAtLeast(1)
        val rws = rows.coerceAtLeast(1)
        val out = FloatArray((cols + 1) * (rws + 1) * 2)
        var k = 0
        for (r in 0..rws) {
            val y = part.box.height * r / rws.toFloat()
            for (col in 0..cols) {
                val p = map(part.box.width * col / cols.toFloat(), y)
                out[k++] = p.x
                out[k++] = p.y
            }
        }
        return out
    }

    /** A part turned stiffly with one bone: [matrix] takes its picture's pixels to the page. */
    data class Rigid(override val part: Part, val matrix: PuppetMatrix) : PartDraw() {
        override fun map(x: Float, y: Float): PuppetPoint = matrix.map(x, y)
    }

    /**
     * A part bending along two or three bones (an arm, a leg, a tail): each point follows the bone
     * it lies along, blending smoothly between them around each elbow or knee so the bend is
     * round, not a fold. Draw it through a mesh ([mesh]).
     */
    class Bent internal constructor(override val part: Part, private val bend: (Float, Float) -> PuppetPoint) : PartDraw() {
        override fun map(x: Float, y: Float): PuppetPoint = bend(x, y)
    }
}

/** A puppet worked out for a pose: every bone on the page, and the parts to draw bottom to top (only the face showing). */
data class PuppetFrame(val bones: Map<String, BonePlace>, val parts: List<PartDraw>, val face: CharacterPart?) {
    /** Where handle [bone]'s point is on the page (its tip), or null. */
    fun handlePoint(bone: String): PuppetPoint? = bones[bone]?.tip
}

object PuppetSolve {
    /** How much of the shorter bone, either side of an elbow or knee, a bending part blends over. */
    const val BEND_BLEND = 0.3f

    // ---- places ----

    /** The puppet's anchor: its root joint as drawn. Placements turn, size and flip about it. */
    fun anchor(puppet: Puppet): PuppetPoint = puppet.root?.joint ?: PuppetPoint(puppet.width / 2f, puppet.height / 2f)

    /** The page placement that shows the puppet where it was drawn, at its drawn size. */
    fun asDrawn(puppet: Puppet): PuppetPlace = anchor(puppet).let { PuppetPlace(it.x, it.y) }

    /**
     * The character's height in canvas pixels: from its lowest to its highest bone end when it
     * just stands (so the same however he drew the arms). Distances in poses are in these units.
     * A puppet of one bone (one piece) is as tall as its pictures.
     */
    fun height(puppet: Puppet): Float {
        if (puppet.bones.size < 2 && puppet.parts.isNotEmpty()) {
            val top = puppet.parts.minOf { it.box.top }
            val bottom = puppet.parts.maxOf { it.box.top + it.box.height }
            return (bottom - top).toFloat().coerceAtLeast(1f)
        }
        val space = poseSpace(puppet, PuppetSkeletons.standingPose(puppet.skeleton))
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (b in puppet.bones) {
            val s = space[b.name] ?: continue
            for (p in listOf(s.joint, s.tip(b))) { top = minOf(top, p.y); bottom = maxOf(bottom, p.y) }
        }
        return if (bottom > top) (bottom - top).coerceAtLeast(1f) else 1f
    }

    /** From pose space to the page: the pose's own placement (character heights), then [at] (page pixels). */
    fun placementMatrix(puppet: Puppet, pose: PuppetPlace, at: PuppetPlace): PuppetMatrix {
        val a = anchor(puppet)
        val h = height(puppet)
        val own = around(a, pose).then(PuppetMatrix.translate(pose.x * h, pose.y * h))
        val page = around(a, at.copy(x = 0f, y = 0f)).then(PuppetMatrix.translate(at.x - a.x, at.y - a.y))
        return own.then(page)
    }

    /** Flip, squash, size and turn of [p] about [a] (no move). */
    private fun around(a: PuppetPoint, p: PuppetPlace): PuppetMatrix {
        var m = PuppetMatrix.translate(-a.x, -a.y)
        if (p.flipped) m = m.then(PuppetMatrix.FLIP_X)
        val s = if (p.stretch > 0f && p.stretch.isFinite()) kotlin.math.sqrt(p.stretch) else 1f
        m = m.then(PuppetMatrix.scale(p.size / s, p.size * s)).then(PuppetMatrix.rotate(p.turn))
        return m.then(PuppetMatrix.translate(a.x, a.y))
    }

    /** The pose that shows the puppet exactly as drawn: each bone pointing as drawn, at home, the first face. */
    fun drawnPose(puppet: Puppet): Pose = Pose(puppet.bones.associate { it.name to it.drawnAngle })

    // ---- forward: from a pose to places ----

    /** A bone in pose space: where its joint went ([joint]), and how far it turned from as drawn ([turn]). */
    internal data class Posed(val joint: PuppetPoint, val turn: Float, val rest: Bone) {
        val angle: Float get() = rest.drawnAngle + turn

        /** Where a canvas point carried by this bone goes. */
        fun carry(p: PuppetPoint): PuppetPoint = joint + rotate(p - rest.joint, turn)

        fun tip(b: Bone = rest): PuppetPoint = carry(b.tip)

        val matrix: PuppetMatrix get() =
            PuppetMatrix.translate(-rest.joint.x, -rest.joint.y).then(PuppetMatrix.rotate(turn)).then(PuppetMatrix.translate(joint.x, joint.y))
    }

    private fun rotate(v: PuppetPoint, degrees: Float): PuppetPoint {
        if (degrees == 0f) return v
        val r = Math.toRadians(degrees.toDouble())
        val co = cos(r).toFloat()
        val si = sin(r).toFloat()
        return PuppetPoint(co * v.x - si * v.y, si * v.x + co * v.y)
    }

    /** Every bone in pose space: the root stays at its joint; each bone hangs from its parent's turned picture. */
    internal fun poseSpace(puppet: Puppet, pose: Pose): Map<String, Posed> {
        val byName = puppet.bones.associateBy { it.name }
        val out = LinkedHashMap<String, Posed>()
        fun place(b: Bone, depth: Int): Posed {
            out[b.name]?.let { return it }
            val parent = b.parent?.let { byName[it] }?.takeIf { depth < 64 && it.name != b.name }
            val joint = if (parent == null) b.joint else place(parent, depth + 1).carry(b.joint)
            val angle = pose.direction(b.name, PuppetSkeletons.table(puppet.skeleton).bone(b.name)?.standing ?: b.drawnAngle)
            val posed = Posed(joint, PuppetMath.normalize(angle - b.drawnAngle), b)
            out[b.name] = posed
            return posed
        }
        for (b in puppet.bones) place(b, 0)
        return out
    }

    /** Every bone on the page for [pose], placed at [at]. */
    fun bonePlaces(puppet: Puppet, pose: Pose, at: PuppetPlace = asDrawn(puppet)): Map<String, BonePlace> {
        val m = placementMatrix(puppet, pose.placement, at)
        return poseSpace(puppet, pose).mapValues { (_, s) ->
            val j = m.map(s.joint)
            val t = m.map(s.tip())
            BonePlace(j, t, if (j == t) s.angle else (t - j).angle)
        }
    }

    /** Everything a renderer needs for [puppet] in [pose], placed on the page at [at]. */
    fun solve(puppet: Puppet, pose: Pose, at: PuppetPlace = asDrawn(puppet)): PuppetFrame {
        val m = placementMatrix(puppet, pose.placement, at)
        val space = poseSpace(puppet, pose)
        val bones = space.mapValues { (_, s) ->
            val j = m.map(s.joint)
            val t = m.map(s.tip())
            BonePlace(j, t, if (j == t) s.angle else (t - j).angle)
        }
        val face = pose.face?.takeIf { it in puppet.faces } ?: puppet.faces.firstOrNull()
        val draws = puppet.stacked.filter { it.face == null || it.face == face }.map { part -> draw(part, space, m) }
        return PuppetFrame(bones, draws, face)
    }

    private fun draw(part: Part, space: Map<String, Posed>, page: PuppetMatrix): PartDraw {
        val chain = part.bones.mapNotNull { space[it] }
        val toCanvas = PuppetMatrix.translate(part.box.left.toFloat(), part.box.top.toFloat())
        if (chain.isEmpty()) return PartDraw.Rigid(part, toCanvas.then(page))
        if (chain.size == 1) return PartDraw.Rigid(part, toCanvas.then(chain[0].matrix).then(page))
        if (part.skin) return skin(part, chain, page)
        val left = part.box.left.toFloat()
        val top = part.box.top.toFloat()
        // For each joint after the first: the turn from the bone before, the line across which the
        // blend happens (the halfway direction of the two bones as drawn), and how wide it is.
        val turns = FloatArray(chain.size)
        val across = arrayOfNulls<PuppetPoint>(chain.size)
        val half = FloatArray(chain.size)
        for (k in 1 until chain.size) {
            val before = chain[k - 1].rest
            val bone = chain[k].rest
            turns[k] = PuppetMath.normalize(chain[k].turn - chain[k - 1].turn)
            val sum = PuppetMath.dir(before.drawnAngle) + PuppetMath.dir(bone.drawnAngle)
            across[k] = if (sum.length < 1e-3f) PuppetMath.dir(bone.drawnAngle) else sum * (1f / sum.length)
            half[k] = (BEND_BLEND * minOf(before.length, bone.length)).coerceAtLeast(1f)
        }
        val first = chain[0]
        return PartDraw.Bent(part) { x, y ->
            val p = PuppetPoint(left + x, top + y)
            var q = first.carry(p)
            val joints = Array(chain.size) { k -> first.carry(chain[k].rest.joint) }
            for (k in 1 until chain.size) {
                val u = across[k]!!
                val rel = p - chain[k].rest.joint
                val w = PuppetMath.smoothstep(-half[k], half[k], rel.x * u.x + rel.y * u.y)
                val turn = w * turns[k]
                if (turn != 0f) {
                    val c = joints[k]
                    q = c + rotate(q - c, turn)
                    for (m2 in k + 1 until chain.size) joints[m2] = c + rotate(joints[m2] - c, turn)
                }
            }
            page.map(q)
        }
    }

    /**
     * A skin: each point of the picture follows every bone, weighted by nearness to the bone as
     * drawn (1 / (distance + 1)^4, then shared out to make 1: the idea of Rigby2D's autoWeights,
     * research/rigby2d/src/core/meshgeom.js), so it moves with the bones near it.
     */
    private fun skin(part: Part, chain: List<Posed>, page: PuppetMatrix): PartDraw {
        val left = part.box.left.toFloat()
        val top = part.box.top.toFloat()
        return PartDraw.Bent(part) { x, y ->
            val p = PuppetPoint(left + x, top + y)
            var total = 0f
            var sx = 0f
            var sy = 0f
            for (b in chain) {
                val d = distanceToSegment(p, b.rest.joint, b.rest.tip) + 1f
                val d2 = d * d
                val w = 1f / (d2 * d2)
                val q = b.carry(p)
                sx += w * q.x
                sy += w * q.y
                total += w
            }
            page.map(if (total > 0f) PuppetPoint(sx / total, sy / total) else p)
        }
    }

    /** How far [p] is from the segment [a]–[b]. */
    fun distanceToSegment(p: PuppetPoint, a: PuppetPoint, b: PuppetPoint): Float {
        val ab = b - a
        val len2 = ab.x * ab.x + ab.y * ab.y
        if (len2 <= 0f) return p.distanceTo(a)
        val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
        return p.distanceTo(a + ab * t)
    }

    // ---- dragging a handle ----

    /**
     * The pose with handle [bone]'s tip moved toward [target] (page pixels, the puppet placed at
     * [at]): a hand or foot bends its limb the way that elbow or knee bends; out of reach the limb
     * points straight at it; a head or wing turns toward it; a tail curls. Every bone stays within
     * its limit; at a limit it stays at the end it reached (never jumps to the other). Starting
     * from [pose] each time a finger moves, it follows smoothly without flipping.
     */
    fun reach(puppet: Puppet, pose: Pose, bone: String, target: PuppetPoint, at: PuppetPlace = asDrawn(puppet)): Pose {
        val handle = PuppetSkeletons.handles(puppet.skeleton).firstOrNull { it.bone == bone } ?: Handle(bone, listOf(bone))
        val chain = handle.chain.mapNotNull { puppet.bone(it) }
        if (chain.isEmpty() || chain.last().name != bone) return pose
        val goal = placementMatrix(puppet, pose.placement, at).inverse().map(target)
        val space = poseSpace(puppet, pose)
        val parentAngle = chain[0].parent?.let { space[it]?.angle }
        val current = chain.map { space.getValue(it.name).angle }
        val angles = when (chain.size) {
            1 -> turnToward(chain[0], space.getValue(chain[0].name).joint, goal, current[0], parentAngle)
            2 -> bendToward(puppet.skeleton, chain, space.getValue(chain[0].name).joint, goal, current, parentAngle)
            else -> curlToward(chain, space.getValue(chain[0].name).joint, goal, current, parentAngle)
        }
        var out = pose
        chain.forEachIndexed { k, b -> out = out.with(b.name, PuppetMath.normalize(angles[k])) }
        return out
    }

    /** The way [b] points with its turn against [parent] kept within its limit (from [current] if it was inside). */
    private fun limited(b: Bone, angle: Float, current: Float, parent: Float?): Float {
        val limit = b.limit ?: return angle
        if (parent == null) return angle
        val rel = PuppetMath.normalize(angle - parent)
        val cur = PuppetMath.normalize(current - parent)
        return parent + limit.clamp(rel, cur)
    }

    private fun turnToward(b: Bone, joint: PuppetPoint, goal: PuppetPoint, current: Float, parent: Float?): List<Float> {
        if (goal.distanceTo(joint) < 1e-3f) return listOf(current)
        return listOf(limited(b, (goal - joint).angle, current, parent))
    }

    /** An arm or leg: the elbow solver (the law of cosines), bending the skeleton's way, then limits. */
    private fun bendToward(skeleton: Skeleton, chain: List<Bone>, shoulder: PuppetPoint, goal: PuppetPoint, current: List<Float>, parent: Float?): List<Float> {
        val (upper, lower) = chain
        // The upper bone's own line may not run exactly to the lower's joint: solve along the
        // line that does (to the elbow), then turn back by the difference.
        val toElbow = lower.joint - upper.joint
        val s1 = toElbow.length
        val off = if (s1 < 1e-3f) 0f else PuppetMath.normalize(toElbow.angle - upper.drawnAngle)
        val s2 = lower.length
        if (s1 < 1e-3f) {
            // No upper bone to speak of: only the lower one turns.
            return listOf(current[0], turnToward(lower, shoulder, goal, current[1], current[0])[0])
        }
        val d = goal.distanceTo(shoulder)
        var way = PuppetSkeletons.bendWay(skeleton, lower.name)
        if (way == 0) way = if (PuppetMath.normalize(current[1] - current[0]) < 0f) -1 else 1
        val line = if (d < 1e-3f) current[0] + off else (goal - shoulder).angle
        val upperLine = if (d >= s1 + s2 || d < 1e-3f) {
            line
        } else {
            val cosA = ((s1 * s1 + d * d - s2 * s2) / (2f * s1 * d)).coerceIn(-1f, 1f)
            line - way * Math.toDegrees(acos(cosA).toDouble()).toFloat()
        }
        val a1 = limited(upper, upperLine - off, current[0], parent)
        val elbow = shoulder + PuppetMath.dir(a1 + off) * s1
        val a2raw = if (goal.distanceTo(elbow) < 1e-3f) a1 + PuppetMath.normalize(current[1] - current[0]) else (goal - elbow).angle
        val a2 = limited(lower, a2raw, current[1], a1)
        return listOf(a1, a2)
    }

    /** A tail: an even curl at every joint after the first, as much as reaches [goal], curling the way it already curls. */
    private fun curlToward(chain: List<Bone>, base: PuppetPoint, goal: PuppetPoint, current: List<Float>, parent: Float?): List<Float> {
        val n = chain.size
        val segs = FloatArray(n)
        val offs = FloatArray(n)
        for (k in 0 until n) {
            val v = if (k < n - 1) chain[k + 1].joint - chain[k].joint else chain[k].tip - chain[k].joint
            segs[k] = v.length
            offs[k] = if (v.length < 1e-3f) 0f else PuppetMath.normalize(v.angle - chain[k].drawnAngle)
        }
        val d = goal.distanceTo(base)
        if (d < 1e-3f) return current
        var curl = 0f
        for (k in 1 until n) curl += PuppetMath.normalize(current[k] - current[k - 1])
        val way = if (curl < -1f) -1 else 1
        var most = 170f
        for (k in 1 until n) {
            val l = chain[k].limit ?: continue
            most = minOf(most, if (way > 0) l.to else -l.from)
        }
        most = most.coerceIn(0f, 170f)
        fun tipAt(beta: Float): PuppetPoint {
            var p = PuppetPoint.ZERO
            for (k in 0 until n) p = p + PuppetMath.dir(k * way * beta) * segs[k]
            return p
        }
        val beta = when {
            d >= tipAt(0f).length -> 0f
            d <= tipAt(most).length -> most
            else -> {
                var lo = 0f
                var hi = most
                repeat(40) {
                    val mid = (lo + hi) / 2f
                    if (tipAt(mid).length > d) lo = mid else hi = mid
                }
                (lo + hi) / 2f
            }
        }
        val first = (goal - base).angle - tipAt(beta).angle
        val out = ArrayList<Float>(n)
        var before = parent
        for (k in 0 until n) {
            val want = first + k * way * beta - offs[k]
            val a = limited(chain[k], want, current[k], before)
            out += a
            before = a
        }
        return out
    }

    // ---- fixing joints ----

    /**
     * [puppet] with [bone]'s joint moved to [point] (canvas pixels, as drawn): the bone before it
     * (its parent) ends there too if it ended where the joint was (an elbow is the upper arm's tip
     * and the lower arm's joint). The bone is remembered as placed by hand.
     */
    fun moveJoint(puppet: Puppet, bone: String, point: PuppetPoint): Puppet {
        val b = puppet.bone(bone) ?: return puppet
        val old = b.joint
        val bones = puppet.bones.map {
            when {
                it.name == bone -> it.copy(joint = point)
                it.name == b.parent && it.tip.distanceTo(old) <= JOINT_MEETS -> it.copy(tip = point)
                else -> it
            }
        }
        return puppet.copy(bones = bones, handPlaced = puppet.handPlaced + bone)
    }

    /** How near (canvas pixels) a bone's tip must be to the next bone's joint to count as the same joint. */
    const val JOINT_MEETS = 1.5f

    // ---- poses ----

    /**
     * [pose] mirrored left to right. Facing-you skeletons (two legs, wings) swap left and right
     * bones and turn every direction as in a mirror (a placement's move and turn too), except the
     * tail, which is drawn on one side and stays as it is (turned to the other side it would hang
     * upside down through the body); side-on four legs swap each near leg with its far one. The
     * bones the pose does not name stay unnamed.
     */
    fun mirror(skeleton: Skeleton, pose: Pose): Pose {
        val t = PuppetSkeletons.table(skeleton)
        val swap = HashMap<String, String>()
        for ((l, r) in t.mirrorPairs) { swap[l] = r; swap[r] = l }
        val dirs = LinkedHashMap<String, Float>()
        for ((name, angle) in pose.directions) {
            val turns = t.mirrorTurns && name !in t.mirrorKeeps
            dirs[swap[name] ?: name] = if (turns) PuppetMath.normalize(180f - angle) else angle
        }
        val p = pose.placement
        val placement = if (t.mirrorTurns) p.copy(x = -p.x, turn = -p.turn) else p
        return pose.copy(directions = dirs, placement = placement)
    }

    /** [pose] with [bone] and every bone hanging from it turned [by] degrees (when the body turns, what hangs from it turns with it). */
    fun turnWithChildren(skeleton: Skeleton, pose: Pose, bone: String, by: Float): Pose {
        val t = PuppetSkeletons.table(skeleton)
        val moved = HashSet<String>().apply { add(bone) }
        for (b in t.bones) if (b.parent != null && b.parent in moved) moved += b.name
        val dirs = LinkedHashMap(pose.directions)
        for (b in t.bones) if (b.name in moved) dirs[b.name] = PuppetMath.normalize(pose.direction(b.name, b.standing) + by)
        return pose.copy(directions = dirs)
    }

    /** The bones of [pose] turned past their limits against their parents (by [skeleton]'s table). */
    fun pastLimits(skeleton: Skeleton, pose: Pose): List<String> {
        val t = PuppetSkeletons.table(skeleton)
        return t.bones.filter { b ->
            val limit = b.limit ?: return@filter false
            val parent = t.bone(b.parent ?: return@filter false) ?: return@filter false
            !limit.allows(pose.direction(b.name, b.standing) - pose.direction(parent.name, parent.standing))
        }.map { it.name }
    }

    /** [pose] with every bone brought within its limit (by [skeleton]'s table), parents first, each to its nearer end. */
    fun clampToLimits(skeleton: Skeleton, pose: Pose): Pose {
        val t = PuppetSkeletons.table(skeleton)
        var dirs: MutableMap<String, Float>? = null
        fun angle(name: String, standing: Float) = dirs?.get(name) ?: pose.direction(name, standing)
        for (b in t.bones) {
            val limit = b.limit ?: continue
            val parent = t.bone(b.parent ?: continue) ?: continue
            val pa = angle(parent.name, parent.standing)
            val rel = PuppetMath.normalize(angle(b.name, b.standing) - pa)
            if (limit.allows(rel)) {
                // Its parent may have moved: keep the bone where it pointed.
                continue
            }
            val m = dirs ?: LinkedHashMap(pose.directions).also { dirs = it }
            m[b.name] = PuppetMath.normalize(pa + limit.clamp(rel))
        }
        return dirs?.let { pose.copy(directions = it) } ?: pose
    }
}
