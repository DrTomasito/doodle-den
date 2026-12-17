package io.github.drtomasito.doodleden

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Animation A1: where everything is. From a puppet and a pose: every bone's joint and tip on the
// page, and for each part what a renderer needs to draw it (a matrix for a stiff part; a function
// moving any point of the picture for a bending one or a skin). Dragging a hand (the elbow solver,
// with limits), moving a joint or a tip, mirroring a pose, limits. Conventions as in Puppet.kt.
//
// Three spaces:
// - canvas: the drawing as drawn (bones' joint and tip, parts' boxes);
// - pose space: canvas pixels with the bones turned to the pose, the character not moved, turned,
//   sized or flipped (PuppetSolve.angles gives each bone's direction here);
// - page: where it shows (the Stage, a movie picture). Pose space becomes page by the pose's shift
//   (PoseShift, character heights) and then the actor's place (PuppetPlace, page pixels), both
//   flipping, squashing, sizing and turning about the feet (PuppetSolve.anchor).
//
// Every bone has one TURN against its parent (PuppetSolve.turns): for an arm or leg bone its
// direction minus its parent's; for any other bone, how far it is turned from the angle it was
// drawn at to its parent; for the root, how far it is turned from as drawn. Limits, blending and
// dragging all work on turns, so whatever hangs from a bone turns with it.
//
// Ideas (not code) from research/ (permissive): the two-bone elbow solver with a chosen bend side
// (Rigby2D's pose.rs solve_ik, Bone-2D's ik.ts), limits applied after the solve (ToonCraft's
// bones/ik.rs), the round bend of one picture across two bones, and distance weights for a skin
// (Rigby2D's autoWeights in src/core/meshgeom.js).

/** Angle helpers, in degrees. */
object PuppetMath {
    /** [a] in 0 until 360. */
    fun wrap360(a: Float): Float {
        val r = a % 360f
        // + 0f turns -0.0 into 0.0, so a mirrored 0 equals 0.
        return if (r < 0f) r + 360f else r + 0f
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
    open fun mesh(columns: Int, rows: Int): FloatArray {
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

    /**
     * One picture following many bones at once (a skin): each point follows the bones near it,
     * nearer bones more (its four nearest, weighted 1 / (distance + 1)^4 to the bone as drawn,
     * shared out to make 1: the idea of Rigby2D's autoWeights). The weights of a mesh are worked
     * out once per puppet and mesh size, not every frame.
     */
    class Skin internal constructor(override val part: Part, private val carriers: List<PuppetSolve.Posed>, private val page: PuppetMatrix) : PartDraw() {
        private val rests: List<Bone> = carriers.map { it.rest }

        private fun place(px: Float, py: Float, w: SkinWeights, at: Int): PuppetPoint {
            var sx = 0f
            var sy = 0f
            val p = PuppetPoint(px, py)
            for (k in 0 until SkinWeights.MOST) {
                val wt = w.weight[at * SkinWeights.MOST + k]
                if (wt <= 0f) continue
                val q = carriers[w.bone[at * SkinWeights.MOST + k]].carry(p)
                sx += wt * q.x
                sy += wt * q.y
            }
            return page.map(sx, sy)
        }

        override fun map(x: Float, y: Float): PuppetPoint {
            val px = part.box.left + x
            val py = part.box.top + y
            return place(px, py, SkinWeights.of(rests, listOf(PuppetPoint(px, py))), 0)
        }

        override fun mesh(columns: Int, rows: Int): FloatArray {
            val cols = columns.coerceAtLeast(1)
            val rws = rows.coerceAtLeast(1)
            val w = SkinWeights.forMesh(part, rests, cols, rws)
            val out = FloatArray((cols + 1) * (rws + 1) * 2)
            var k = 0
            for (r in 0..rws) {
                val py = part.box.top + part.box.height * r / rws.toFloat()
                for (col in 0..cols) {
                    val p = place(part.box.left + part.box.width * col / cols.toFloat(), py, w, k / 2)
                    out[k++] = p.x
                    out[k++] = p.y
                }
            }
            return out
        }
    }
}

/** A skin's weights: for each point its [MOST] strongest bones (indexes into the carriers) and their shares. */
internal class SkinWeights(val bone: IntArray, val weight: FloatArray) {
    companion object {
        const val MOST = 4

        private data class Key(val part: Part, val rests: List<Bone>, val columns: Int, val rows: Int)

        private val cache = object : LinkedHashMap<Key, SkinWeights>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, SkinWeights>?): Boolean = size > 32
        }

        /** The weights of [part]'s mesh corners, kept for the next frame (the last 32 meshes). */
        fun forMesh(part: Part, rests: List<Bone>, columns: Int, rows: Int): SkinWeights {
            val key = Key(part, rests, columns, rows)
            synchronized(cache) { cache[key]?.let { return it } }
            val points = ArrayList<PuppetPoint>((columns + 1) * (rows + 1))
            for (r in 0..rows) for (c in 0..columns) {
                points += PuppetPoint(part.box.left + part.box.width * c / columns.toFloat(), part.box.top + part.box.height * r / rows.toFloat())
            }
            val w = of(rests, points)
            synchronized(cache) { cache[key] = w }
            return w
        }

        /** The weights of canvas [points] among the bones [rests] (as drawn). */
        fun of(rests: List<Bone>, points: List<PuppetPoint>): SkinWeights {
            val n = rests.size
            val bone = IntArray(points.size * MOST)
            val weight = FloatArray(points.size * MOST)
            val raw = FloatArray(n)
            for ((i, p) in points.withIndex()) {
                for (j in 0 until n) {
                    val d = PuppetSolve.distanceToSegment(p, rests[j].joint, rests[j].tip) + 1f
                    val d2 = d * d
                    raw[j] = 1f / (d2 * d2)
                }
                // The strongest, in order; ties keep the bone listed first.
                val picked = (0 until n).sortedByDescending { raw[it] }.take(MOST)
                val total = picked.sumOf { raw[it].toDouble() }.toFloat()
                picked.forEachIndexed { k, j ->
                    bone[i * MOST + k] = j
                    weight[i * MOST + k] = if (total > 0f) raw[j] / total else if (k == 0) 1f else 0f
                }
            }
            return SkinWeights(bone, weight)
        }
    }
}


/** A puppet worked out for a pose: every bone on the page, and the parts to draw bottom to top (only the face showing). */
data class PuppetFrame(val bones: Map<String, BonePlace>, val parts: List<PartDraw>, val face: CharacterPart?) {
    /** Where handle [bone]'s point is on the page (its tip), or null. */
    fun handlePoint(bone: String): PuppetPoint? = bones[bone]?.tip
}

/** A puppet's bones parent first, with what solving needs to know about each. */
internal class Rig(val puppet: Puppet) {
    private val byName: Map<String, Bone> = puppet.bones.associateBy { it.name }

    /** Each bone's parent, if the puppet has it (a bone whose parent is missing, or in a loop, is a root). */
    val parent: Map<String, Bone?>

    /** Every bone, each after its parent. */
    val order: List<Bone>

    private val limbs: Set<String> = puppet.bones.filter { PuppetSkeletons.isLimb(puppet.skeleton, it.name) }.map { it.name }.toSet()

    init {
        val p = HashMap<String, Bone?>()
        for (b in puppet.bones) p[b.name] = b.parent?.let { byName[it] }?.takeIf { it.name != b.name }
        val out = ArrayList<Bone>(puppet.bones.size)
        val state = HashMap<String, Int>()
        fun visit(b: Bone) {
            if (state[b.name] != null) return
            state[b.name] = 1
            val par = p[b.name]
            if (par != null) {
                if (state[par.name] == 1) p[b.name] = null else visit(par)
            }
            state[b.name] = 2
            out += b
        }
        for (b in puppet.bones) visit(b)
        parent = p
        order = out
    }

    fun bone(name: String): Bone? = byName[name]

    fun isLimb(b: Bone): Boolean = b.name in limbs

    /** The angle [b] was drawn at to its parent (a root: its own drawn angle). */
    fun drawnRel(b: Bone): Float = parent[b.name]?.let { PuppetMath.normalize(b.drawnAngle - it.drawnAngle) } ?: b.drawnAngle

    /** The bone a limb's direction is given against: its nearest ancestor that is not a limb (the body). */
    fun frameOf(b: Bone): Bone? {
        var p = parent[b.name]
        var guard = 0
        while (p != null && isLimb(p) && guard++ < 64) p = parent[p.name]
        return p
    }

    /** Whether [b] is [ancestor] or hangs from it. */
    fun under(b: Bone, ancestor: String): Boolean {
        var p: Bone? = b
        var guard = 0
        while (p != null && guard++ < 64) {
            if (p.name == ancestor) return true
            p = parent[p.name]
        }
        return false
    }
}

object PuppetSolve {
    /** How much of the shorter bone, either side of an elbow or knee, a bending part blends over. */
    const val BEND_BLEND = 0.3f

    /** How near (canvas pixels) a bone's tip must be to the next bone's joint to count as the same joint. */
    const val JOINT_MEETS = 1.5f

    /** How far (degrees) the finger must be to one side of a tail's line before the tail curls to that side. */
    const val CURL_SIDE = 5f

    // ---- angles and turns ----

    private fun frameTurn(rig: Rig, b: Bone, w: Map<String, Float>): Float =
        rig.frameOf(b)?.let { w.getValue(it.name) - it.drawnAngle } ?: 0f

    /** Each bone's direction in pose space, parents first (see Pose for what its numbers mean). */
    internal fun worlds(rig: Rig, pose: Pose): Map<String, Float> {
        val w = LinkedHashMap<String, Float>()
        for (b in rig.order) {
            val v = pose.directions[b.name]?.takeIf { it.isFinite() }
            val p = rig.parent[b.name]
            w[b.name] = PuppetMath.normalize(
                when {
                    rig.isLimb(b) && v != null -> v + frameTurn(rig, b, w)
                    p == null -> b.drawnAngle + (v ?: 0f)
                    rig.isLimb(b) -> w.getValue(p.name) + rig.drawnRel(b)
                    else -> w.getValue(p.name) + rig.drawnRel(b) + (v ?: 0f)
                },
            )
        }
        return w
    }

    internal fun turnsOf(rig: Rig, w: Map<String, Float>): Map<String, Float> {
        val t = LinkedHashMap<String, Float>()
        for (b in rig.order) {
            val p = rig.parent[b.name]
            t[b.name] = PuppetMath.normalize(
                when {
                    p == null -> w.getValue(b.name) - b.drawnAngle
                    rig.isLimb(b) -> w.getValue(b.name) - w.getValue(p.name)
                    else -> w.getValue(b.name) - w.getValue(p.name) - rig.drawnRel(b)
                },
            )
        }
        return t
    }

    internal fun worldsFromTurns(rig: Rig, t: Map<String, Float>): Map<String, Float> {
        val w = LinkedHashMap<String, Float>()
        for (b in rig.order) {
            val p = rig.parent[b.name]
            val turn = t[b.name] ?: 0f
            w[b.name] = PuppetMath.normalize(
                when {
                    p == null -> b.drawnAngle + turn
                    rig.isLimb(b) -> w.getValue(p.name) + turn
                    else -> w.getValue(p.name) + rig.drawnRel(b) + turn
                },
            )
        }
        return w
    }

    /** The pose (every bone named) whose directions are [w]; its shift and face from [base]. */
    internal fun poseFrom(rig: Rig, w: Map<String, Float>, base: Pose): Pose {
        val v = LinkedHashMap<String, Float>()
        for (b in rig.order) {
            val p = rig.parent[b.name]
            v[b.name] = PuppetMath.normalize(
                when {
                    rig.isLimb(b) -> w.getValue(b.name) - frameTurn(rig, b, w)
                    p == null -> w.getValue(b.name) - b.drawnAngle
                    else -> w.getValue(b.name) - w.getValue(p.name) - rig.drawnRel(b)
                },
            )
        }
        return base.copy(directions = v)
    }

    /** The way every bone of [puppet] points in [pose] (pose space: before the pose's shift and the stage place). */
    fun angles(puppet: Puppet, pose: Pose): Map<String, Float> = worlds(Rig(puppet), pose)

    /** Every bone's turn against its parent in [pose] (what its limit measures; see Bone). */
    fun turns(puppet: Puppet, pose: Pose): Map<String, Float> = Rig(puppet).let { turnsOf(it, worlds(it, pose)) }

    /** [pose] with every bone named, showing exactly the same. */
    fun named(puppet: Puppet, pose: Pose): Pose = Rig(puppet).let { poseFrom(it, worlds(it, pose), pose) }

    /** The pose showing [puppet] exactly as drawn (every bone named: arms and legs pointing as drawn, the rest 0). */
    fun drawnPose(puppet: Puppet): Pose = named(puppet, Pose())

    // ---- places ----

    /**
     * The puppet's feet: across, its root joint as drawn; down, the lowest point of the character
     * as drawn (its pictures and bones). Placements put it here and turn, size and squash about it.
     */
    fun anchor(puppet: Puppet): PuppetPoint {
        val x = puppet.root?.joint?.x ?: (puppet.width / 2f)
        var bottom = -Float.MAX_VALUE
        for (part in puppet.parts) bottom = maxOf(bottom, (part.box.top + part.box.height).toFloat())
        for (b in puppet.bones) bottom = maxOf(bottom, b.joint.y, b.tip.y)
        return PuppetPoint(x, if (bottom == -Float.MAX_VALUE) puppet.height / 2f else bottom)
    }

    /** The stage place that shows the puppet where it was drawn, at its drawn size. */
    fun asDrawn(puppet: Puppet): PuppetPlace = anchor(puppet).let { PuppetPlace(it.x, it.y) }

    /**
     * The character's height in canvas pixels: from its lowest to its highest bone end standing
     * (so the same however he drew the arms); a puppet of one bone (one piece) is as tall as its
     * pictures. Distances in poses are in these units.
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
            for (p in listOf(s.joint, s.tip())) { top = minOf(top, p.y); bottom = maxOf(bottom, p.y) }
        }
        return if (bottom > top) (bottom - top).coerceAtLeast(1f) else 1f
    }

    /** From pose space to the page: the pose's [shift] (character heights), then the stage place [at] (page pixels). */
    fun placementMatrix(puppet: Puppet, shift: PoseShift, at: PuppetPlace): PuppetMatrix {
        val a = anchor(puppet)
        val h = height(puppet)
        val own = around(a, shift.flipped, shift.size, shift.stretch, shift.turn).then(PuppetMatrix.translate(shift.x * h, shift.y * h))
        val page = around(a, at.flipped, at.size, at.stretch, at.turn).then(PuppetMatrix.translate(at.x - a.x, at.y - a.y))
        return own.then(page)
    }

    /** Flip, squash, size and turn about [a] (no move). */
    private fun around(a: PuppetPoint, flipped: Boolean, size: Float, stretch: Float, turn: Float): PuppetMatrix {
        var m = PuppetMatrix.translate(-a.x, -a.y)
        if (flipped) m = m.then(PuppetMatrix.FLIP_X)
        val s = if (stretch > 0f && stretch.isFinite()) sqrt(stretch) else 1f
        m = m.then(PuppetMatrix.scale(size / s, size * s)).then(PuppetMatrix.rotate(turn))
        return m.then(PuppetMatrix.translate(a.x, a.y))
    }

    // ---- forward: from a pose to places ----

    /** A bone in pose space: where its joint went ([joint]), and how far it turned from as drawn ([turn]). */
    internal data class Posed(val joint: PuppetPoint, val turn: Float, val rest: Bone) {
        val angle: Float get() = rest.drawnAngle + turn

        /** Where a canvas point carried by this bone goes. */
        fun carry(p: PuppetPoint): PuppetPoint = joint + rotate(p - rest.joint, turn)

        fun tip(): PuppetPoint = carry(rest.tip)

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

    private fun space(rig: Rig, w: Map<String, Float>): Map<String, Posed> {
        val out = LinkedHashMap<String, Posed>()
        for (b in rig.order) {
            val p = rig.parent[b.name]
            val joint = if (p == null) b.joint else out.getValue(p.name).carry(b.joint)
            out[b.name] = Posed(joint, PuppetMath.normalize(w.getValue(b.name) - b.drawnAngle), b)
        }
        return out
    }

    /** Every bone in pose space: the root stays at its joint; each bone hangs from its parent's turned picture. */
    internal fun poseSpace(puppet: Puppet, pose: Pose): Map<String, Posed> = Rig(puppet).let { space(it, worlds(it, pose)) }

    /** Every bone on the page for [pose], placed at [at]. */
    fun bonePlaces(puppet: Puppet, pose: Pose, at: PuppetPlace = asDrawn(puppet)): Map<String, BonePlace> {
        val m = placementMatrix(puppet, pose.shift, at)
        return poseSpace(puppet, pose).mapValues { (_, s) -> place(s, m) }
    }

    private fun place(s: Posed, m: PuppetMatrix): BonePlace {
        val j = m.map(s.joint)
        val t = m.map(s.tip())
        return BonePlace(j, t, if (j == t) s.angle else (t - j).angle)
    }

    /** Everything a renderer needs for [puppet] in [pose], placed on the page at [at]. */
    fun solve(puppet: Puppet, pose: Pose, at: PuppetPlace = asDrawn(puppet)): PuppetFrame {
        val m = placementMatrix(puppet, pose.shift, at)
        val space = poseSpace(puppet, pose)
        val bones = space.mapValues { (_, s) -> place(s, m) }
        val face = pose.face?.takeIf { it in puppet.faces } ?: puppet.faces.firstOrNull()
        val draws = puppet.stacked.filter { it.face == null || it.face == face }.map { part -> draw(part, space, m) }
        return PuppetFrame(bones, draws, face)
    }

    private fun draw(part: Part, space: Map<String, Posed>, page: PuppetMatrix): PartDraw {
        val chain = part.bones.mapNotNull { space[it] }
        val toCanvas = PuppetMatrix.translate(part.box.left.toFloat(), part.box.top.toFloat())
        if (chain.isEmpty()) return PartDraw.Rigid(part, toCanvas.then(page))
        if (chain.size == 1) return PartDraw.Rigid(part, toCanvas.then(chain[0].matrix).then(page))
        if (part.skin) return PartDraw.Skin(part, chain, page)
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
     * points straight at it; a head or wing turns toward it; a tail curls toward the side the
     * finger is on. Every bone stays within its limit; at a limit it stays at the end it reached
     * (never jumps to the other). Starting from [pose] each time a finger moves, it follows
     * smoothly. A target that is not a number leaves the pose as it is. The pose returned names
     * every bone.
     */
    fun reach(puppet: Puppet, pose: Pose, bone: String, target: PuppetPoint, at: PuppetPlace = asDrawn(puppet)): Pose {
        if (!target.x.isFinite() || !target.y.isFinite()) return pose
        val rig = Rig(puppet)
        val handle = PuppetSkeletons.handles(puppet.skeleton).firstOrNull { it.bone == bone } ?: Handle(bone, listOf(bone))
        val chain = handle.chain.mapNotNull { rig.bone(it) }
        if (chain.isEmpty() || chain.last().name != bone) return pose
        val goal = placementMatrix(puppet, pose.shift, at).inverse().map(target)
        if (!goal.x.isFinite() || !goal.y.isFinite()) return pose
        val w = worlds(rig, pose)
        val space = space(rig, w)
        val parentW = rig.parent[chain[0].name]?.let { w.getValue(it.name) }
        val current = chain.map { w.getValue(it.name) }
        val base = space.getValue(chain[0].name).joint
        val angles = when (chain.size) {
            1 -> listOf(turnToward(rig, chain[0], base, goal, current[0], parentW))
            2 -> bendToward(rig, chain, base, goal, current, parentW)
            else -> curlToward(rig, chain, base, goal, current, parentW)
        }
        // The chain takes its new directions; everything else keeps its turn (so it hangs on).
        val turns = HashMap(turnsOf(rig, w))
        val fixed = HashMap<String, Float>()
        chain.forEachIndexed { k, b -> fixed[b.name] = angles[k] }
        val out = LinkedHashMap<String, Float>()
        for (b in rig.order) {
            val p = rig.parent[b.name]
            out[b.name] = fixed[b.name] ?: PuppetMath.normalize(
                when {
                    p == null -> b.drawnAngle + turns.getValue(b.name)
                    rig.isLimb(b) -> out.getValue(p.name) + turns.getValue(b.name)
                    else -> out.getValue(p.name) + rig.drawnRel(b) + turns.getValue(b.name)
                },
            )
        }
        return poseFrom(rig, out, pose)
    }

    /** The direction [wanted] for [b], its turn against its parent (pointing [parent]) kept within its limit, from [current] if that was inside. */
    private fun limited(rig: Rig, b: Bone, wanted: Float, current: Float, parent: Float?): Float {
        val limit = b.limit ?: return wanted
        if (parent == null) return wanted
        val off = if (rig.isLimb(b)) 0f else rig.drawnRel(b)
        val turn = PuppetMath.normalize(wanted - parent - off)
        val cur = PuppetMath.normalize(current - parent - off)
        return parent + off + limit.clamp(turn, cur)
    }

    private fun turnToward(rig: Rig, b: Bone, joint: PuppetPoint, goal: PuppetPoint, current: Float, parent: Float?): Float {
        if (goal.distanceTo(joint) < 1e-3f) return current
        return limited(rig, b, (goal - joint).angle, current, parent)
    }

    /** An arm or leg: the elbow solver (the law of cosines), bending the skeleton's way, then limits. */
    private fun bendToward(rig: Rig, chain: List<Bone>, shoulder: PuppetPoint, goal: PuppetPoint, current: List<Float>, parent: Float?): List<Float> {
        val (upper, lower) = chain
        // The upper bone's own line may not run exactly to the lower's joint: solve along the
        // line that does (to the elbow), then turn back by the difference.
        val toElbow = lower.joint - upper.joint
        val s1 = toElbow.length
        if (s1 < 1e-3f) return listOf(current[0], turnToward(rig, lower, shoulder, goal, current[1], current[0]))
        val off = PuppetMath.normalize(toElbow.angle - upper.drawnAngle)
        val s2 = lower.length
        val d = goal.distanceTo(shoulder)
        var way = PuppetSkeletons.bendWay(rig.puppet.skeleton, lower.name)
        if (way == 0) way = if (PuppetMath.normalize(current[1] - current[0]) < 0f) -1 else 1
        val line = if (d < 1e-3f) current[0] + off else (goal - shoulder).angle
        val upperLine = if (d >= s1 + s2 || d < 1e-3f) {
            line
        } else {
            val cosA = ((s1 * s1 + d * d - s2 * s2) / (2f * s1 * d)).coerceIn(-1f, 1f)
            line - way * Math.toDegrees(acos(cosA).toDouble()).toFloat()
        }
        val a1 = limited(rig, upper, upperLine - off, current[0], parent)
        val elbow = shoulder + PuppetMath.dir(a1 + off) * s1
        val a2raw = if (goal.distanceTo(elbow) < 1e-3f) a1 + PuppetMath.normalize(current[1] - current[0]) else (goal - elbow).angle
        val a2 = limited(rig, lower, a2raw, current[1], a1)
        return listOf(a1, a2)
    }

    /**
     * A tail: an even curl at every joint after the first, as much as reaches [goal], curling
     * toward the side of its unturned line the finger is on (on the line, the way it already curls).
     */
    private fun curlToward(rig: Rig, chain: List<Bone>, base: PuppetPoint, goal: PuppetPoint, current: List<Float>, parent: Float?): List<Float> {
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
        val straight = (parent ?: 0f) + (if (parent == null) chain[0].drawnAngle else rig.drawnRel(chain[0])) + offs[0]
        val side = PuppetMath.turn(straight, (goal - base).angle)
        val way = when {
            side > CURL_SIDE -> 1
            side < -CURL_SIDE -> -1
            curl < -1f -> -1
            else -> 1
        }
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
            val a = limited(rig, chain[k], want, current[k], before)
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
        if (!point.x.isFinite() || !point.y.isFinite()) return puppet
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

    /**
     * [puppet] with [bone]'s tip (a hand, a foot, the top of the head) moved to [point] (canvas
     * pixels, as drawn): a bone hanging from it starts there too if it started where the tip was
     * (moving the upper arm's tip moves the elbow). The tip is remembered as placed by hand.
     */
    fun moveTip(puppet: Puppet, bone: String, point: PuppetPoint): Puppet {
        val b = puppet.bone(bone) ?: return puppet
        if (!point.x.isFinite() || !point.y.isFinite()) return puppet
        val old = b.tip
        val bones = puppet.bones.map {
            when {
                it.name == bone -> it.copy(tip = point)
                it.parent == bone && it.joint.distanceTo(old) <= JOINT_MEETS -> it.copy(joint = point)
                else -> it
            }
        }
        return puppet.copy(bones = bones, handPlacedTips = puppet.handPlacedTips + bone)
    }

    // ---- poses ----

    private fun neg(v: Float): Float = if (v == 0f) 0f else -v

    /**
     * [pose] mirrored left to right. Facing-you skeletons (two legs, wings) swap left and right
     * bones; arms and legs point as in a mirror, and every other bone (body, head, tail, wings)
     * turns the other way from as drawn (so the tail stays on the side it was drawn, curling the
     * other way); the shift's move and turn mirror too. Side-on four legs swap each near leg with
     * its far one and change nothing else. The bones the pose does not name stay unnamed.
     */
    fun mirror(skeleton: Skeleton, pose: Pose): Pose {
        val t = PuppetSkeletons.table(skeleton)
        val swap = HashMap<String, String>()
        for ((l, r) in t.mirrorPairs) { swap[l] = r; swap[r] = l }
        val dirs = LinkedHashMap<String, Float>()
        for ((name, angle) in pose.directions) {
            dirs[swap[name] ?: name] = when {
                !t.mirrorTurns -> angle
                PuppetSkeletons.isLimb(skeleton, name) -> PuppetMath.normalize(180f - angle)
                else -> PuppetMath.normalize(neg(angle))
            }
        }
        val s = pose.shift
        val shift = if (t.mirrorTurns) s.copy(x = neg(s.x), turn = neg(s.turn)) else s
        return pose.copy(directions = dirs, shift = shift)
    }

    /** [pose] with [bone] and everything hanging from it turned [by] degrees together. The pose returned names every bone. */
    fun turnWithChildren(puppet: Puppet, pose: Pose, bone: String, by: Float): Pose {
        val rig = Rig(puppet)
        val w = HashMap(worlds(rig, pose))
        for (b in rig.order) if (rig.under(b, bone)) w[b.name] = PuppetMath.normalize(w.getValue(b.name) + by)
        return poseFrom(rig, w, pose)
    }

    /** The bones of [pose] turned past their limits (the puppet's own, Bone.limit). */
    fun pastLimits(puppet: Puppet, pose: Pose): List<String> {
        val rig = Rig(puppet)
        val t = turnsOf(rig, worlds(rig, pose))
        return rig.order.filter { b -> rig.parent[b.name] != null && b.limit?.allows(t.getValue(b.name)) == false }.map { it.name }
    }

    /**
     * [pose] with every bone brought within its limit (the puppet's own), parents first, each to
     * its nearer end; what hangs from a bone keeps its turn. Unchanged (the same object) if all are
     * within; otherwise every bone is named.
     */
    fun clampToLimits(puppet: Puppet, pose: Pose): Pose {
        val rig = Rig(puppet)
        val t = HashMap(turnsOf(rig, worlds(rig, pose)))
        var changed = false
        for (b in rig.order) {
            val limit = b.limit ?: continue
            if (rig.parent[b.name] == null) continue
            val turn = t.getValue(b.name)
            if (!limit.allows(turn)) {
                t[b.name] = limit.clamp(turn)
                changed = true
            }
        }
        return if (changed) poseFrom(rig, worldsFromTurns(rig, t), pose) else pose
    }
}
