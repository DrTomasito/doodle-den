package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max

// Animation A2: a wooden doll, a puppet for each skeleton made in code from Character mode's own
// guide shapes (CharacterGuide.shapes), each part painted as plain rounded shapes in warm wood
// colours, with a peg at each joint and a simple face (Happy, Sad and Surprised). Used by the tests
// now, and by later screens as a character that is always there. Our own art: nothing copied.

object PuppetDoll {
    /** The doll's canvas, as a character drawn on a small landscape canvas. */
    const val WIDTH = 1200
    const val HEIGHT = 800

    private const val OUTLINE = 0xFF7A4E26.toInt()
    private const val PEG = 0xFF9C6A3A.toInt()
    private const val FEATURE = 0xFF4A2E16.toInt()

    /** A part's wood. */
    private fun wood(part: CharacterPart): Int = when (part) {
        CharacterPart.HEAD -> 0xFFEBC48F
        CharacterPart.BODY -> 0xFFE0B27C
        CharacterPart.LEFT_ARM, CharacterPart.RIGHT_ARM -> 0xFFD9A066
        CharacterPart.LEFT_LEG, CharacterPart.RIGHT_LEG, CharacterPart.FRONT_LEGS, CharacterPart.BACK_LEGS -> 0xFFCB9258
        CharacterPart.TAIL -> 0xFFC0844A
        CharacterPart.LEFT_WING, CharacterPart.RIGHT_WING -> 0xFFF0D2A0
        else -> 0x00000000
    }.toInt()

    /** The doll of [skeleton] (its id "doll-<skeleton>"), its bones and boxes the guide mannequin's. */
    fun puppet(skeleton: Skeleton, width: Int = WIDTH, height: Int = HEIGHT): Puppet =
        PuppetSkeletons.defaultPuppet(skeleton, width, height, id = "doll-${skeleton.id}", drawing = "")

    /** The doll of [skeleton] with its pictures painted. */
    fun make(skeleton: Skeleton, width: Int = WIDTH, height: Int = HEIGHT): LoadedPuppet {
        val p = puppet(skeleton, width, height)
        return LoadedPuppet(p, p.parts.associate { it.file to paint(p, it) })
    }

    /** The doll's picture of [part]: its guide shapes (one of a pair for a cut piece), wood with an outline, pegs at its joints, or a face. */
    fun paint(puppet: Puppet, part: Part): Bitmap {
        val box = part.box
        val bmp = Bitmap.createBitmap(box.width.coerceAtLeast(1), box.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(-box.left.toFloat(), -box.top.toFloat())
        val at = CharacterGuide.place(puppet.width, puppet.height)
        val base = part.characterPart ?: return bmp
        val all = CharacterGuide.shapes(puppet.skeleton)[base].orEmpty()
        val pieces = PuppetSkeletons.pieces(puppet.skeleton, base)
        val shapes = pieces.indexOf(part.layer).takeIf { it >= 0 && pieces.size == all.size }?.let { listOf(all[it]) } ?: all
        val line = max(2f, at.side * 0.008f)
        if (base.isFace) {
            for (s in shapes) if (s is GuideShape.Circle) face(c, base, at.left + s.x * at.side, at.top + s.y * at.side, s.r * at.side, line)
            return bmp
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        // the outline: each shape whole, dark; then the wood a line's width inside it; then a
        // lighter stripe along its top, as if lit from above
        for (s in shapes) shape(c, s, at, 0f, OUTLINE)
        for (s in shapes) shape(c, s, at, line, wood(base))
        for (s in shapes) shape(c, s, at, line * 2.5f, 0x30FFFFFF, shine = true)
        // a peg at each joint the part turns at
        fill.color = PEG
        for (name in part.bones) {
            val b = puppet.bone(name) ?: continue
            if (b.joint.x in box.left.toFloat()..(box.left + box.width).toFloat() && b.joint.y in box.top.toFloat()..(box.top + box.height).toFloat()) {
                c.drawCircle(b.joint.x, b.joint.y, line * 1.8f, fill)
            }
        }
        return bmp
    }

    /** [s] painted on the canvas in [color], [inset] pixels smaller all round; [shine]: only a stripe along its top (a highlight). */
    private fun shape(c: Canvas, s: GuideShape, at: GuidePlace, inset: Float, color: Int, shine: Boolean = false) {
        fun x(v: Float) = at.left + v * at.side
        fun y(v: Float) = at.top + v * at.side
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        when (s) {
            is GuideShape.Circle, is GuideShape.Oval -> {
                val (cx, cy) = if (s is GuideShape.Circle) s.x to s.y else (s as GuideShape.Oval).x to s.y
                val rx = (if (s is GuideShape.Circle) s.r else (s as GuideShape.Oval).rx) * at.side - inset
                val ry = (if (s is GuideShape.Circle) s.r else (s as GuideShape.Oval).ry) * at.side - inset
                if (rx <= 0f || ry <= 0f) return
                val r = RectF(x(cx) - rx, y(cy) - ry, x(cx) + rx, y(cy) + ry)
                if (shine) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = minOf(rx, ry) * 0.25f
                    paint.strokeCap = Paint.Cap.ROUND
                    c.drawArc(RectF(r.left + paint.strokeWidth, r.top + paint.strokeWidth, r.right - paint.strokeWidth, r.bottom - paint.strokeWidth), 215f, 110f, false, paint)
                } else {
                    c.drawOval(r, paint)
                }
            }
            is GuideShape.Bar -> {
                val r = s.r * at.side - inset
                if (r <= 0f) return
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = if (shine) r * 0.6f else r * 2f
                val off = if (shine) -r * 0.4f else 0f
                c.drawLine(x(s.x1), y(s.y1) + off, x(s.x2), y(s.y2) + off, paint)
            }
        }
    }

    /** A simple face in a circle of radius [r] about ([cx], [cy]): two eyes and a mouth for [which]. */
    private fun face(c: Canvas, which: CharacterPart, cx: Float, cy: Float, r: Float, line: Float) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FEATURE }
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = FEATURE
            style = Paint.Style.STROKE
            strokeWidth = max(line * 1.2f, r * 0.11f)
            strokeCap = Paint.Cap.ROUND
        }
        val eye = if (which == CharacterPart.FACE_SURPRISED) r * 0.16f else r * 0.12f
        c.drawCircle(cx - r * 0.38f, cy - r * 0.18f, eye, ink)
        c.drawCircle(cx + r * 0.38f, cy - r * 0.18f, eye, ink)
        when (which) {
            CharacterPart.FACE_HAPPY -> c.drawArc(RectF(cx - r * 0.5f, cy - r * 0.25f, cx + r * 0.5f, cy + r * 0.6f), 25f, 130f, false, pen)
            CharacterPart.FACE_SAD -> c.drawArc(RectF(cx - r * 0.45f, cy + r * 0.3f, cx + r * 0.45f, cy + r * 0.95f), 205f, 130f, false, pen)
            else -> c.drawCircle(cx, cy + r * 0.42f, r * 0.2f, pen)
        }
    }
}
