package io.github.drtomasito.doodleden

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Animation A2: the auto-rig, as plain logic (no Android, no engine). A character drawn in Character
// mode, one layer per part, becomes a Puppet (PuppetSolve and PuppetPlay make it move).
//
// Each layer's paint comes in as an AlphaGrid: how opaque each cell of a reduced copy of the canvas
// is (about 400 cells on the long side). A cell at least a quarter opaque counts as paint. From
// that each part is measured (its middle, its long axis, its two ends), and the joints are found by
// three rules, in order:
//   (a) where two parts OVERLAP, the joint is the middle of the overlap (children draw arms into the
//       body), if that is near the end of the limb that meets the body;
//   (b) else the end of the limb NEARER the part it hangs from;
//   (c) else, or if the result is absurd (outside both parts, or the limb drawn far off), where the
//       guide's MANNEQUIN has it (PuppetSkeletons.defaultBones).
// An arm or leg in one piece becomes two bones, split where it bends (else halfway along it); a
// tail is a chain of three along its length; a head, a wing turn where they meet the body; faces
// ride on the head. "Front legs" and "Back legs" drawn as two separate pieces are two legs.
//
// Ideas and small pieces ported from Bone-2D's src/core/autorig.ts (MIT, research/Bone-2D): a long
// shape's two ends found along its main axis and set half a width inside (`ends`), the joint in the
// overlap of two parts (`overlap`, `join`), the middle line of a limb at a share of its length
// (`middleAt`) and the bend of a limb drawn in one piece (`bend`), and how far a part reaches
// (`tip`). Rigby2D's autorig.js (MIT/Apache, research/rigby2d) gave the idea of measuring each part
// once on a reduced grid and of cutting one arm layer into two bones. See ATTRIBUTION.md.

/**
 * A layer's paint, measured on a grid covering the whole canvas from its top left corner: [width] ×
 * [height] cells, each [cell] canvas pixels square, holding how opaque that cell is (0..255; the most
 * opaque pixel in it, so a thin line is not lost).
 */
class AlphaGrid(val width: Int, val height: Int, val cell: Float, val alpha: ByteArray) {
    init {
        require(width > 0 && height > 0 && alpha.size == width * height) { "an alpha grid of $width × $height needs ${width * height} cells" }
    }

    fun at(x: Int, y: Int): Int = alpha[y * width + x].toInt() and 0xFF

    /** Whether the cell holds paint (at least [PuppetRig.OPAQUE]). */
    fun painted(i: Int): Boolean = (alpha[i].toInt() and 0xFF) >= PuppetRig.OPAQUE

    companion object {
        /** The cell size, in whole canvas pixels, for a [canvasWidth] × [canvasHeight] canvas: about [PuppetRig.GRID_SIDE] cells on the long side. */
        fun cellFor(canvasWidth: Int, canvasHeight: Int): Int = max(1, ceil(max(canvasWidth, canvasHeight) / PuppetRig.GRID_SIDE.toFloat()).toInt())

        /** An empty grid for a [canvasWidth] × [canvasHeight] canvas, cells of [cell] pixels. */
        fun empty(canvasWidth: Int, canvasHeight: Int, cell: Int = cellFor(canvasWidth, canvasHeight)): AlphaGrid {
            val w = ceil(canvasWidth / cell.toFloat()).toInt().coerceAtLeast(1)
            val h = ceil(canvasHeight / cell.toFloat()).toInt().coerceAtLeast(1)
            return AlphaGrid(w, h, cell.toFloat(), ByteArray(w * h))
        }
    }
}

/** How a part's joint was found. */
enum class JointRule { OVERLAP, NEARER_END, MANNEQUIN, HAND_PLACED }

/**
 * One picture the puppet is made of: [name] (the Part's layer: the layer's name, or "Front legs 1"
 * for a piece of one), cut from layer [layer], in [box] (canvas pixels, from the grid; the maker
 * cuts it exactly to the paint). [owns] (canvas pixels), for a piece of a layer holding two: whether
 * a pixel is this piece's (null: the whole layer is).
 */
class RigPiece(val name: String, val layer: String, val box: PartBox, val owns: ((Int, Int) -> Boolean)?)

/** What the auto-rig made. */
sealed class RigResult {
    /** The [puppet], the [pieces] to cut its pictures from, and how each part's joint was found ([rules]: bone name to rule). */
    class Rigged(val puppet: Puppet, val pieces: List<RigPiece>, val rules: Map<String, JointRule>) : RigResult()

    /** Nothing is drawn on the Body: there is nothing to hang the rest from. */
    data object NoBody : RigResult()
}

object PuppetRig {
    /** A cell at least this opaque (of 255: about a quarter) is paint. */
    const val OPAQUE = 64

    /** About this many cells on the canvas's long side. */
    const val GRID_SIDE = 400

    /** A part with fewer painted cells than this is treated as empty (a stray dot). */
    const val FEWEST_CELLS = 4

    /** A part at least this many times as long as it is wide has two ends; a rounder one meets its parent where it is nearest. */
    private const val LONG = 1.6f

    /**
     * The puppet of a character of [skeleton] drawn on a [width] × [height] canvas, from [layers]
     * (layer name to its paint; layers of other names, and empty ones, are left out). [before], the
     * puppet made last time from this drawing, gives the joints he placed by hand, kept unless their
     * part's paint has moved a long way. [id] and [drawing] go into the puppet.
     */
    fun rig(
        skeleton: Skeleton,
        width: Int,
        height: Int,
        layers: Map<String, AlphaGrid>,
        id: String,
        drawing: String,
        before: Puppet? = null,
    ): RigResult {
        val grids = layers.filterKeys { PuppetSkeletons.carries(skeleton, it) && PuppetSkeletons.basePart(it) != null }
            .mapKeys { (k, _) -> PuppetSkeletons.basePart(k)!! }
        val sample = grids.values.firstOrNull() ?: return RigResult.NoBody
        for (g in grids.values) require(g.width == sample.width && g.height == sample.height && g.cell == sample.cell) { "every layer's grid must be the same size" }
        val shapes = HashMap<CharacterPart, Shape>()
        for ((part, g) in grids) Shape.of(g)?.let { shapes[part] = it }
        val body = shapes[CharacterPart.BODY] ?: return RigResult.NoBody
        return Builder(skeleton, width, height, sample, shapes, body, id, drawing).build(before)
    }

    /** The cut of a part's paint into the pieces a skeleton wants: two legs drawn apart in one layer are two; anything else is one. */
    internal fun split(shape: Shape, count: Int): List<Shape> {
        if (count < 2) return listOf(shape)
        val comps = shape.components()
        if (comps.size < 2) return listOf(shape)
        val sorted = comps.sortedByDescending { it.size }
        val big = sorted[0].size
        val second = sorted[1].size
        if (second < max(FEWEST_CELLS * 2, (big * 0.2f).toInt())) return listOf(shape)
        // the rest (specks) go with whichever of the two is nearer
        val a = ArrayList(sorted[0])
        val b = ArrayList(sorted[1])
        val ca = shape.meanOf(a)
        val cb = shape.meanOf(b)
        for (k in 2 until sorted.size) {
            val c = shape.meanOf(sorted[k])
            if (c.distanceTo(ca) <= c.distanceTo(cb)) a += sorted[k] else b += sorted[k]
        }
        return listOf(shape.sub(a), shape.sub(b))
    }

    // ---- one part's paint ----

    /** The painted cells of one layer (or piece), as canvas points of their middles. */
    internal class Shape(val grid: AlphaGrid, val cells: IntArray) {
        val cell: Float get() = grid.cell
        val size: Int get() = cells.size

        fun point(i: Int): PuppetPoint = PuppetPoint((i % grid.width + 0.5f) * cell, (i / grid.width + 0.5f) * cell)

        val points: List<PuppetPoint> by lazy { cells.map(::point) }

        val set: HashSet<Int> by lazy { cells.toHashSet() }

        val middle: PuppetPoint by lazy { meanOf(cells.asList()) }

        fun meanOf(list: Collection<Int>): PuppetPoint {
            var x = 0.0
            var y = 0.0
            for (i in list) {
                val p = point(i)
                x += p.x
                y += p.y
            }
            val n = list.size.coerceAtLeast(1)
            return PuppetPoint((x / n).toFloat(), (y / n).toFloat())
        }

        fun sub(list: List<Int>): Shape = Shape(grid, list.toIntArray())

        /** The main axis through the middle (a unit vector). */
        val axis: PuppetPoint by lazy {
            var xx = 0.0
            var xy = 0.0
            var yy = 0.0
            for (p in points) {
                val dx = (p.x - middle.x).toDouble()
                val dy = (p.y - middle.y).toDouble()
                xx += dx * dx
                xy += dx * dy
                yy += dy * dy
            }
            val a = atan2(2 * xy, xx - yy) / 2
            PuppetPoint(cos(a).toFloat(), sin(a).toFloat())
        }

        private fun along(p: PuppetPoint, u: PuppetPoint) = (p.x - middle.x) * u.x + (p.y - middle.y) * u.y

        /** Its length along [u] (the main axis if not given). */
        fun length(u: PuppetPoint = axis): Float {
            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (p in points) {
                val a = along(p, u)
                lo = min(lo, a)
                hi = max(hi, a)
            }
            return hi - lo + cell
        }

        /** Its width across the main axis (an evenly filled strip of width w spreads w / √12 about its middle). */
        val width: Float by lazy {
            val u = axis
            var s = 0.0
            for (p in points) {
                val c = (p.y - middle.y) * u.x - (p.x - middle.x) * u.y
                s += c * c
            }
            sqrt(12 * s / points.size.coerceAtLeast(1)).toFloat() + cell / 2
        }

        val long: Boolean get() = length() >= LONG * width

        /**
         * Its two ends along [u] (the main axis if not given), each where a joint would be: the
         * middle of the last 12% of its length, set half a width inside (Bone-2D's `ends`). The end
         * at the low side of [u] first.
         */
        fun ends(u: PuppetPoint = axis): Pair<PuppetPoint, PuppetPoint> {
            val al = FloatArray(points.size) { along(points[it], u) }
            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (a in al) {
                lo = min(lo, a)
                hi = max(hi, a)
            }
            val length = hi - lo + cell
            val inset = min(width / 2, length * 0.2f)
            fun end(from: Float, inward: Int): PuppetPoint {
                val slice = ArrayList<PuppetPoint>()
                val deep = min(length * 0.12f, width / 2 + cell)
                for (k in points.indices) if ((al[k] - from) * inward <= deep) slice += points[k]
                val m = mean(slice)
                val depth = (along(m, u) - from) * inward + cell / 2
                return m + u * (max(0f, inset - depth) * inward)
            }
            return end(lo, 1) to end(hi, -1)
        }

        /**
         * One of its ends ([e], from [ends]) set again from the paint near it alone (within 40% of
         * its length): a bent limb's main axis runs across the bend, but each end has its own way.
         */
        fun localEnd(e: PuppetPoint): PuppetPoint {
            val reach = 0.4f * length()
            val near = cells.filter { point(it).distanceTo(e) <= reach }
            if (near.size < 8 || near.size == cells.size) return e
            val (a, b) = sub(near).ends()
            return if (a.distanceTo(e) <= b.distanceTo(e)) a else b
        }

        /** The middle of the paint about a share [t] of the way from [a] to [b] (Bone-2D's `middleAt`). */
        fun middleAt(a: PuppetPoint, b: PuppetPoint, t: Float): PuppetPoint {
            val d = b - a
            val l2 = (d.x * d.x + d.y * d.y).takeIf { it > 0f } ?: 1f
            val slice = points.filter { abs(((it.x - a.x) * d.x + (it.y - a.y) * d.y) / l2 - t) <= 0.05f }
            return if (slice.isNotEmpty()) mean(slice) else a + d * t
        }

        /**
         * Where a limb drawn in one piece bends: where its middle line is furthest from straight,
         * else (drawn straight) a share [straight] of the way along (Bone-2D's `bend`, which takes halfway).
         */
        fun bend(a: PuppetPoint, b: PuppetPoint, straight: Float = 0.5f): PuppetPoint {
            val length = a.distanceTo(b)
            if (length < 1e-3f) return a
            val u = (b - a) * (1f / length)
            var best = middleAt(a, b, straight)
            var furthest = length * 0.08f
            var t = 0.3f
            while (t <= 0.701f) {
                val m = middleAt(a, b, t)
                val off = abs((m.x - a.x) * u.y - (m.y - a.y) * u.x)
                if (off > furthest) {
                    furthest = off
                    best = m
                }
                t += 0.05f
            }
            return best
        }

        /** How far it reaches from [joint] the way of [toward] (a unit vector) (Bone-2D's `tip`). */
        fun tip(joint: PuppetPoint, toward: PuppetPoint): PuppetPoint {
            var reach = 0f
            for (p in points) reach = max(reach, (p.x - joint.x) * toward.x + (p.y - joint.y) * toward.y)
            return joint + toward * reach
        }

        /** How far [p] is from its nearest painted cell's middle, canvas pixels. */
        fun distanceTo(p: PuppetPoint): Float {
            var best = Float.MAX_VALUE
            for (q in points) best = min(best, q.distanceTo(p))
            return best
        }

        /** Its pieces that don't touch (8 neighbours), each a list of cells. */
        fun components(): List<List<Int>> {
            val w = grid.width
            val h = grid.height
            val seen = HashSet<Int>()
            val out = ArrayList<List<Int>>()
            for (start in cells) {
                if (!seen.add(start)) continue
                val comp = ArrayList<Int>()
                val queue = ArrayDeque<Int>()
                queue += start
                while (queue.isNotEmpty()) {
                    val i = queue.removeFirst()
                    comp += i
                    val x = i % w
                    val y = i / w
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                        val j = ny * w + nx
                        if (j in set && seen.add(j)) queue += j
                    }
                }
                out += comp
            }
            return out
        }

        /** The box of its cells, canvas pixels, inside a [canvasW] × [canvasH] canvas. */
        fun box(canvasW: Int, canvasH: Int): PartBox {
            var x0 = Int.MAX_VALUE
            var y0 = Int.MAX_VALUE
            var x1 = -1
            var y1 = -1
            for (i in cells) {
                val x = i % grid.width
                val y = i / grid.width
                x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y)
            }
            val l = floor(x0 * cell).toInt().coerceIn(0, canvasW - 1)
            val t = floor(y0 * cell).toInt().coerceIn(0, canvasH - 1)
            val r = ceil((x1 + 1) * cell).toInt().coerceIn(l + 1, canvasW)
            val b = ceil((y1 + 1) * cell).toInt().coerceIn(t + 1, canvasH)
            return PartBox(l, t, r - l, b - t)
        }

        companion object {
            fun of(g: AlphaGrid): Shape? {
                var n = 0
                for (i in g.alpha.indices) if (g.painted(i)) n++
                if (n < FEWEST_CELLS) return null
                val cells = IntArray(n)
                var k = 0
                for (i in g.alpha.indices) if (g.painted(i)) cells[k++] = i
                return Shape(g, cells)
            }

            fun mean(list: List<PuppetPoint>): PuppetPoint {
                if (list.isEmpty()) return PuppetPoint.ZERO
                var x = 0.0
                var y = 0.0
                for (p in list) {
                    x += p.x
                    y += p.y
                }
                return PuppetPoint((x / list.size).toFloat(), (y / list.size).toFloat())
            }
        }
    }

    /** How far every cell is from a shape's paint (in cells; 0 on it), by a two-pass chamfer. */
    internal class Distances(private val shape: Shape) {
        private val w = shape.grid.width
        private val h = shape.grid.height
        private val d = FloatArray(w * h) { Float.MAX_VALUE / 4 }

        init {
            for (i in shape.cells) d[i] = 0f
            val s = sqrt(2f)
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                var v = d[i]
                if (x > 0) v = min(v, d[i - 1] + 1)
                if (y > 0) {
                    v = min(v, d[i - w] + 1)
                    if (x > 0) v = min(v, d[i - w - 1] + s)
                    if (x < w - 1) v = min(v, d[i - w + 1] + s)
                }
                d[i] = v
            }
            for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
                val i = y * w + x
                var v = d[i]
                if (x < w - 1) v = min(v, d[i + 1] + 1)
                if (y < h - 1) {
                    v = min(v, d[i + w] + 1)
                    if (x < w - 1) v = min(v, d[i + w + 1] + s)
                    if (x > 0) v = min(v, d[i + w - 1] + s)
                }
                d[i] = v
            }
        }

        /** In cells. */
        fun ofCell(i: Int): Float = d[i]

        /** From canvas point [p] to the paint, canvas pixels. */
        fun at(p: PuppetPoint): Float {
            val x = floor(p.x / shape.cell).toInt().coerceIn(0, w - 1)
            val y = floor(p.y / shape.cell).toInt().coerceIn(0, h - 1)
            val off = max(0f, max(abs(p.x / shape.cell - x - 0.5f), abs(p.y / shape.cell - y - 0.5f)) - 0.5f)
            return (d[y * w + x] + off) * shape.cell
        }
    }

    // ---- building the puppet ----

    private class Builder(
        val skeleton: Skeleton,
        val width: Int,
        val height: Int,
        val grid: AlphaGrid,
        val shapes: Map<CharacterPart, Shape>,
        val body: Shape,
        val id: String,
        val drawing: String,
    ) {
        val table = PuppetSkeletons.table(skeleton)
        val guide: Map<String, Bone> = PuppetSkeletons.defaultBones(skeleton, width, height).associateBy { it.name }
        val guideSide = CharacterGuide.place(width, height).side
        val bodyDistances = Distances(body)
        val bones = LinkedHashMap<String, Bone>()
        val rules = LinkedHashMap<String, JointRule>()
        val pieces = ArrayList<RigPiece>()

        fun limit(name: String): Limit? = table.bone(name)?.limit

        fun bone(name: String, joint: PuppetPoint, tip: PuppetPoint) {
            val spec = table.bone(name) ?: return
            bones[name] = Bone(name, spec.parent, joint, tip, spec.limit)
        }

        /**
         * Where [child] (carrying bone [bone]) joins the body, and by which rule: (a) the middle
         * of their overlap, if near the child's end that meets the body; (b) else that end; (c)
         * else, or if absurd, the mannequin's joint.
         */
        fun attach(child: Shape, bone: String): Pair<PuppetPoint, JointRule> {
            val mannequin = guide[bone]?.joint ?: child.middle
            val meets = meetingEnd(child)
            val reachLimit = max(0.75f * child.width, 0.3f * child.length())
            // (a)
            val shared = child.cells.filter { it in body.set }
            if (shared.size >= 3) {
                val o = onMiddleLine(child, child.meanOf(shared), meets)
                if (o.distanceTo(meets) <= reachLimit && !absurd(o, child)) return o to JointRule.OVERLAP
            }
            // (b)
            val gap = bodyDistances.at(meets)
            if (gap <= max(0.5f * child.length(), 0.06f * guideSide) && !absurd(meets, child)) return meets to JointRule.NEARER_END
            // (c)
            return mannequin to JointRule.MANNEQUIN
        }

        /**
         * [p] moved onto a long child's middle line near its end [meets] (the middle of an overlap
         * lies inside the body, off the limb's line; the joint belongs on it). A round child: [p].
         */
        fun onMiddleLine(child: Shape, p: PuppetPoint, meets: PuppetPoint): PuppetPoint {
            if (!child.long) return p
            val reach = 0.35f * child.length()
            val near = child.points.filter { it.distanceTo(meets) <= reach }
            if (near.size < 3) return p
            val d = Shape.mean(near) - meets
            val l = d.length
            if (l < child.cell) return p
            val u = d * (1f / l)
            val along = max(0f, (p.x - meets.x) * u.x + (p.y - meets.y) * u.y)
            return meets + u * along
        }

        /** The child's end that meets the body: of a long part, the end of its two nearer the body; of a round one, the edge nearest the body. */
        fun meetingEnd(child: Shape): PuppetPoint {
            if (child.long) {
                val (a, b) = child.ends().let { (a, b) -> child.localEnd(a) to child.localEnd(b) }
                val da = bodyDistances.at(a)
                val db = bodyDistances.at(b)
                if (abs(da - db) > child.cell * 0.5f) return if (da < db) a else b
                return if (a.distanceTo(body.middle) <= b.distanceTo(body.middle)) a else b
            }
            var least = Float.MAX_VALUE
            for (i in child.cells) least = min(least, bodyDistances.ofCell(i))
            val near = child.cells.filter { bodyDistances.ofCell(it) <= least + 1.5f }
            return child.meanOf(near)
        }

        /** A joint outside both the child and the body (more than two cells from each) is absurd. */
        fun absurd(p: PuppetPoint, child: Shape): Boolean {
            val near = 2.5f * child.cell
            return child.distanceTo(p) > near && bodyDistances.at(p) > near
        }

        /** The far end of [shape] from its joint [j]: the farther of a long part's two ends; else as far as it reaches through its middle. */
        fun farEnd(shape: Shape, j: PuppetPoint, fallback: PuppetPoint): PuppetPoint {
            if (shape.long) {
                val (a, b) = shape.ends().let { (a, b) -> shape.localEnd(a) to shape.localEnd(b) }
                return if (a.distanceTo(j) >= b.distanceTo(j)) a else b
            }
            val v = shape.middle - j
            val u = if (v.length > shape.cell) v * (1f / v.length) else (fallback - j).let { if (it.length > 0f) it * (1f / it.length) else PuppetPoint(0f, -1f) }
            return shape.tip(j, u)
        }

        /** A far end too near the joint to make a bone: the mannequin's way and length instead. */
        fun sensible(j: PuppetPoint, t: PuppetPoint, bone: String, cell: Float): PuppetPoint {
            if (j.distanceTo(t) >= 3 * cell) return t
            val g = guide[bone] ?: return j + PuppetPoint(0f, 3 * cell)
            return j + (g.tip - g.joint)
        }

        fun limb(shape: Shape, upper: String, lower: String) {
            val (j, rule) = attach(shape, upper)
            rules[upper] = rule
            val t = sensible(j, farEnd(shape, j, guide[lower]?.tip ?: j), upper, shape.cell)
            // drawn straight, it bends where the mannequin's does, in proportion
            val gu = guide[upper]?.let { it.joint.distanceTo(it.tip) } ?: 1f
            val gl = guide[lower]?.let { it.joint.distanceTo(it.tip) } ?: 1f
            val e = shape.bend(j, t, (gu / (gu + gl)).coerceIn(0.3f, 0.7f))
            bone(upper, j, e)
            bone(lower, e, t)
        }

        fun single(shape: Shape, name: String): PuppetPoint {
            val (j, rule) = attach(shape, name)
            rules[name] = rule
            val t = sensible(j, farEnd(shape, j, guide[name]?.tip ?: j), name, shape.cell)
            bone(name, j, t)
            return j
        }

        fun tail(shape: Shape) {
            val (j, rule) = attach(shape, PuppetSkeletons.TAIL_1)
            rules[PuppetSkeletons.TAIL_1] = rule
            val t = sensible(j, farEnd(shape, j, guide[PuppetSkeletons.TAIL_3]?.tip ?: j), PuppetSkeletons.TAIL_1, shape.cell)
            val a = shape.middleAt(j, t, 1f / 3f)
            val b = shape.middleAt(j, t, 2f / 3f)
            bone(PuppetSkeletons.TAIL_1, j, a)
            bone(PuppetSkeletons.TAIL_2, a, b)
            bone(PuppetSkeletons.TAIL_3, b, t)
        }

        fun piece(name: String, layer: String, shape: Shape, owns: ((Int, Int) -> Boolean)? = null) {
            pieces += RigPiece(name, layer, shape.box(width, height), owns)
        }

        /** Whether canvas pixel (x, y) is [mine]'s rather than [other]'s: the nearer of the two by a few cells around each. */
        fun owner(mine: Shape, other: Shape): (Int, Int) -> Boolean {
            val dm = Distances(mine)
            val dOther = Distances(other)
            val w = grid.width
            val h = grid.height
            return { x, y ->
                val gx = floor(x / grid.cell).toInt().coerceIn(0, w - 1)
                val gy = floor(y / grid.cell).toInt().coerceIn(0, h - 1)
                val i = gy * w + gx
                val a = dm.ofCell(i)
                a <= 3f && a <= dOther.ofCell(i)
            }
        }

        fun build(before: Puppet?): RigResult {
            val S = PuppetSkeletons
            val head = shapes[CharacterPart.HEAD] ?: CharacterRules.FACES.mapNotNull { shapes[it] }.let { faces ->
                if (faces.isEmpty()) null else Shape(grid, faces.flatMap { it.cells.asList() }.distinct().toIntArray())
            }
            if (skeleton == Skeleton.FOUR_LEGS) {
                val (back, front) = body.ends(PuppetPoint(1f, 0f))
                bone(S.BODY, back, front)
                piece(CharacterPart.BODY.layerName, CharacterPart.BODY.layerName, body)
                head?.let { single(it, S.HEAD) }
                legs(CharacterPart.FRONT_LEGS, S.FRONT_LEG_1_UPPER, S.FRONT_LEG_1_LOWER, S.FRONT_LEG_2_UPPER, S.FRONT_LEG_2_LOWER)
                legs(CharacterPart.BACK_LEGS, S.BACK_LEG_1_UPPER, S.BACK_LEG_1_LOWER, S.BACK_LEG_2_UPPER, S.BACK_LEG_2_LOWER)
            } else {
                val (top, bottom) = body.ends(PuppetPoint(0f, 1f))
                val neck = head?.let { single(it, S.HEAD) }
                bone(S.BODY, bottom, neck ?: top)
                piece(CharacterPart.BODY.layerName, CharacterPart.BODY.layerName, body)
                shapes[CharacterPart.LEFT_ARM]?.let { limb(it, S.ARM_LEFT_UPPER, S.ARM_LEFT_LOWER); whole(CharacterPart.LEFT_ARM, it) }
                shapes[CharacterPart.RIGHT_ARM]?.let { limb(it, S.ARM_RIGHT_UPPER, S.ARM_RIGHT_LOWER); whole(CharacterPart.RIGHT_ARM, it) }
                shapes[CharacterPart.LEFT_LEG]?.let { limb(it, S.LEG_LEFT_UPPER, S.LEG_LEFT_LOWER); whole(CharacterPart.LEFT_LEG, it) }
                shapes[CharacterPart.RIGHT_LEG]?.let { limb(it, S.LEG_RIGHT_UPPER, S.LEG_RIGHT_LOWER); whole(CharacterPart.RIGHT_LEG, it) }
                if (skeleton == Skeleton.WINGS) {
                    shapes[CharacterPart.LEFT_WING]?.let { single(it, S.WING_LEFT); whole(CharacterPart.LEFT_WING, it) }
                    shapes[CharacterPart.RIGHT_WING]?.let { single(it, S.WING_RIGHT); whole(CharacterPart.RIGHT_WING, it) }
                }
            }
            shapes[CharacterPart.TAIL]?.let { tail(it); whole(CharacterPart.TAIL, it) }
            if (head != null) {
                shapes[CharacterPart.HEAD]?.let { whole(CharacterPart.HEAD, it) }
                for (f in CharacterRules.FACES) shapes[f]?.let { whole(f, it) }
            }
            // parents before children, as the table lists them
            val ordered = table.bones.mapNotNull { bones[it.name] }
            var puppet = Puppet(
                id = id,
                skeleton = skeleton,
                drawing = drawing,
                width = width,
                height = height,
                bones = ordered,
                parts = pieces.map { p ->
                    val base = PuppetSkeletons.basePart(p.name)
                    Part(
                        layer = p.name,
                        file = "parts/${p.name}.png",
                        box = p.box,
                        order = S.stackPlace(skeleton, p.name) ?: 0,
                        bones = S.bonesFor(skeleton, p.name).filter { it in bones },
                        face = base?.takeIf { it.isFace },
                    )
                }.sortedBy { it.order },
            )
            puppet = keepHandPlaced(puppet, before)
            puppet = widenToDrawn(puppet)
            return RigResult.Rigged(puppet, pieces.toList(), rules.toMap())
        }

        fun whole(part: CharacterPart, shape: Shape) = piece(part.layerName, part.layerName, shape)

        /** A four-leg pair: two pieces drawn apart are two legs (piece 1 the one further left, as the guide has it); one piece is one leg. */
        fun legs(part: CharacterPart, u1: String, l1: String, u2: String, l2: String) {
            val shape = shapes[part] ?: return
            val split = split(shape, 2)
            if (split.size < 2) {
                limb(shape, u1, l1)
                whole(part, shape)
                return
            }
            val (one, two) = split.sortedBy { it.middle.x }
            val names = PuppetSkeletons.pieces(skeleton, part)
            limb(one, u1, l1)
            limb(two, u2, l2)
            piece(names[0], part.layerName, one, owner(one, two))
            piece(names[1], part.layerName, two, owner(two, one))
        }

        /** The joints and tips he placed by hand last time, where their part's paint stayed about where it was. */
        fun keepHandPlaced(puppet: Puppet, before: Puppet?): Puppet {
            if (before == null || before.skeleton != skeleton) return puppet
            var p = puppet
            fun stayed(bone: String): Boolean {
                val now = p.parts.firstOrNull { bone in it.bones && it.face == null } ?: return false
                val was = before.parts.firstOrNull { it.layer == now.layer } ?: return false
                val moved = PuppetPoint(now.box.left + now.box.width / 2f, now.box.top + now.box.height / 2f)
                    .distanceTo(PuppetPoint(was.box.left + was.box.width / 2f, was.box.top + was.box.height / 2f))
                return moved <= 0.5f * max(was.box.width, was.box.height)
            }
            for (name in before.handPlaced) {
                val b = before.bone(name) ?: continue
                if (p.bone(name) != null && stayed(name)) {
                    p = PuppetSolve.moveJoint(p, name, b.joint)
                    rules[name] = JointRule.HAND_PLACED
                }
            }
            for (name in before.handPlacedTips) {
                val b = before.bone(name) ?: continue
                if (p.bone(name) != null && stayed(name)) p = PuppetSolve.moveTip(p, name, b.tip)
            }
            return p
        }

        /** An arm or leg drawn past what its limit allows: the limit widened to take in the way it was drawn (the drawing is always a pose it can be in). */
        fun widenToDrawn(puppet: Puppet): Puppet {
            val turns = PuppetSolve.turns(puppet, Pose())
            val bones = puppet.bones.map { b ->
                val l = b.limit ?: return@map b
                val t = turns[b.name] ?: return@map b
                if (!PuppetSkeletons.isLimb(skeleton, b.name) || l.allows(t)) return@map b
                val past = PuppetMath.wrap360(t - l.to)
                val short = PuppetMath.wrap360(l.from - t)
                val wider = if (past <= short) Limit(l.from, l.to + past + MARGIN) else Limit(l.from - short - MARGIN, l.to)
                if (wider.to - wider.from >= 355f) b.copy(limit = null) else b.copy(limit = wider)
            }
            return puppet.copy(bones = bones)
        }
    }

    /** How far past the way it was drawn a widened limit goes, degrees. */
    private const val MARGIN = 5f
}
