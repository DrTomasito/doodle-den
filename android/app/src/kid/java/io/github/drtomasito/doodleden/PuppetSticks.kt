package io.github.drtomasito.doodleden

// Animation A3: a puppet in a pose as a stick figure (bones as lines, the head as a circle, a
// one-piece character as the outline of its picture, the ground as a line). Plain geometry: the
// Moves buttons draw it with Compose, the tests draw contact sheets of every move with it.

/** Which side a stick is on: the character's left (four legs: the near side), its right (the far side), or the middle. */
enum class StickSide { LEFT, RIGHT, MIDDLE }

/** A bone as a line from ([x1], [y1]) to ([x2], [y2]). */
data class StickLine(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val side: StickSide, val bone: String)

/** A stick figure: its [lines], its [head] (centre and radius) if it has one, the [outline] of a one-piece picture, and where the [ground] is (y). */
data class StickFigure(
    val lines: List<StickLine>,
    val head: Triple<Float, Float, Float>?,
    val outline: List<PuppetPoint>,
    val ground: Float,
) {
    /** The smallest box around it, as (left, top, right, bottom). */
    fun bounds(): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        fun add(x: Float, y: Float) {
            b[0] = minOf(b[0], x); b[1] = minOf(b[1], y); b[2] = maxOf(b[2], x); b[3] = maxOf(b[3], y)
        }
        for (l in lines) { add(l.x1, l.y1); add(l.x2, l.y2) }
        head?.let { (x, y, r) -> add(x - r, y - r); add(x + r, y + r) }
        for (p in outline) add(p.x, p.y)
        b[3] = maxOf(b[3], ground)
        return b
    }

    /** The same figure scaled by [k] and moved by ([dx], [dy]). */
    fun moved(k: Float, dx: Float, dy: Float): StickFigure = StickFigure(
        lines.map { it.copy(x1 = it.x1 * k + dx, y1 = it.y1 * k + dy, x2 = it.x2 * k + dx, y2 = it.y2 * k + dy) },
        head?.let { (x, y, r) -> Triple(x * k + dx, y * k + dy, r * k) },
        outline.map { PuppetPoint(it.x * k + dx, it.y * k + dy) },
        ground * k + dy,
    )
}

object PuppetSticks {
    /** [puppet] in [pose] as a stick figure, on the page as placed at [at]. */
    fun figure(puppet: Puppet, pose: Pose, at: PuppetPlace = PuppetSolve.asDrawn(puppet)): StickFigure {
        val frame = PuppetSolve.solve(puppet, pose, at)
        val lines = ArrayList<StickLine>()
        var head: Triple<Float, Float, Float>? = null
        for ((name, b) in frame.bones) {
            if (name == PuppetSkeletons.HEAD) {
                val c = (b.joint + b.tip) * 0.5f
                head = Triple(c.x, c.y, b.joint.distanceTo(b.tip) / 2f)
                continue
            }
            if (puppet.bones.size < 2) continue
            lines += StickLine(b.joint.x, b.joint.y, b.tip.x, b.tip.y, sideOf(name), name)
        }
        val outline = if (puppet.bones.size < 2) {
            frame.parts.flatMap { d ->
                val w = d.part.box.width.toFloat()
                val h = d.part.box.height.toFloat()
                listOf(d.map(0f, 0f), d.map(w, 0f), d.map(w, h), d.map(0f, h))
            }
        } else {
            emptyList()
        }
        return StickFigure(lines, head, outline, at.y)
    }

    /** The side a bone is on, by its name. */
    fun sideOf(bone: String): StickSide = when {
        "left" in bone || "_1_" in bone -> StickSide.LEFT
        "right" in bone || "_2_" in bone -> StickSide.RIGHT
        else -> StickSide.MIDDLE
    }

    /** One box (left, top, right, bottom) around every figure in [figures]. */
    fun bounds(figures: List<StickFigure>): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (f in figures) {
            val o = f.bounds()
            b[0] = minOf(b[0], o[0]); b[1] = minOf(b[1], o[1]); b[2] = maxOf(b[2], o[2]); b[3] = maxOf(b[3], o[3])
        }
        return b
    }

    /** [figure] scaled to fit a [width] × [height] box with [margin] all round, centred. */
    fun fitted(figure: StickFigure, width: Float, height: Float, margin: Float): StickFigure {
        val b = figure.bounds()
        val k = minOf((width - 2 * margin) / (b[2] - b[0]).coerceAtLeast(1e-3f), (height - 2 * margin) / (b[3] - b[1]).coerceAtLeast(1e-3f))
        val dx = width / 2f - (b[0] + b[2]) / 2f * k
        val dy = height / 2f - (b[1] + b[3]) / 2f * k
        return figure.moved(k, dx, dy)
    }

    /** The picture on [kind]'s button for a character of [rig]: its doll in the move's key picture, fitted to a 1 × 1 box. */
    fun buttonFigure(kind: MoveKind, rig: MoveRig): StickFigure? {
        val move = PuppetMoves.move(kind, rig) ?: return null
        val doll = PuppetMoves.doll(rig)
        val i = PuppetMoves.keyPicture(kind, rig).coerceIn(0, move.frames.size - 1)
        return fitted(figure(doll, move.frames[i].pose), 1f, 1f, 0.08f)
    }
}
