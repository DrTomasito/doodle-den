package io.github.drtomasito.doodleden

import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Animation A3: contact sheets of every ready-made move, so they can be looked at: one PNG per
 * move and kind of character, a row of stick figures across the move (bones as thick round lines,
 * the head a circle, a one-piece character its picture's outline, the ground a line; the
 * character's left limbs blue, its right ones orange), into build/kid-sheets/a3/.
 */
class PuppetMovesSheetsTest {
    private val out = File(System.getProperty("sheets") ?: "build/kid-sheets", "a3")

    private val left = Color(0x2F6FDE)
    private val right = Color(0xF08C1E)
    private val middle = Color(0x2B2B2B)

    @Test
    fun everyMoveIsDrawnAsAContactSheet() {
        out.mkdirs()
        var drawn = 0
        for (rig in MoveRig.entries) {
            val doll = PuppetMoves.doll(rig)
            for (move in PuppetMoves.all(rig)) {
                val count = if (move.end == SmoothEnd.ONCE) 12 else 10
                val total = PuppetPlay.length(move).toFloat()
                // a looping move: one round, leaving out its end (it is its start); once: start to end
                val times = (0 until count).map { i -> if (move.end == SmoothEnd.ONCE) total * i / (count - 1) else total * i / count }
                val figures = times.map { PuppetSticks.figure(doll, PuppetPlay.poseAt(doll, move, it)) }
                val file = File(out, "${rig.name.lowercase()}-${move.id}.png")
                draw(figures, times, "${rig.name.lowercase().replace('_', ' ')}: ${move.name} (${if (move.end == SmoothEnd.ONCE) "once" else "loops"}, ${total.toInt()} ms)", file)
                assertTrue(file.length() > 0)
                drawn++
            }
        }
        assertTrue("sheets drawn: $drawn", drawn >= 30)
    }

    private fun draw(figures: List<StickFigure>, times: List<Float>, title: String, file: File) {
        val cell = 200
        val top = 40
        val img = BufferedImage(cell * figures.size, cell + top + 24, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0xFFF8E7)
        g.fillRect(0, 0, img.width, img.height)
        g.color = middle
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 20)
        g.drawString(title, 10, 28)
        // one scale for the whole row, so heights and positions can be compared
        val b = PuppetSticks.bounds(figures)
        val k = minOf((cell - 24f) / (b[2] - b[0]), (cell - 24f) / (b[3] - b[1]))
        val dx = cell / 2f - (b[0] + b[2]) / 2f * k
        val dy = top + 12f - b[1] * k
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 14)
        for ((i, f0) in figures.withIndex()) {
            val f = f0.moved(k, dx + i * cell, dy)
            g.color = Color(0xD8D0C0)
            g.drawLine(i * cell, top, i * cell, top + cell)
            g.color = Color(0x9A8F7A)
            g.stroke = BasicStroke(3f)
            g.draw(Line2D.Float(i * cell + 8f, f.ground, (i + 1) * cell - 8f, f.ground))
            if (f.outline.isNotEmpty()) {
                val p = Path2D.Float()
                p.moveTo(f.outline[0].x, f.outline[0].y)
                for (q in f.outline.drop(1)) p.lineTo(q.x, q.y)
                p.closePath()
                g.color = Color(0xF5C542)
                g.fill(p)
                g.color = middle
                g.stroke = BasicStroke(4f)
                g.draw(p)
            }
            // far side first, then the middle, then the near side
            for (side in listOf(StickSide.RIGHT, StickSide.MIDDLE, StickSide.LEFT)) {
                for (l in f.lines.filter { it.side == side }) {
                    val extra = l.bone.startsWith("tail") || l.bone.startsWith("wing")
                    g.color = when {
                        extra -> Color(0x8A9A5B)
                        side == StickSide.LEFT -> left
                        side == StickSide.RIGHT -> right
                        else -> middle
                    }
                    val w = if (l.bone == PuppetSkeletons.BODY) 14f else if (l.bone.startsWith("tail") || l.bone.startsWith("wing")) 6f else 9f
                    g.stroke = BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                    g.draw(Line2D.Float(l.x1, l.y1, l.x2, l.y2))
                }
            }
            f.head?.let { (x, y, r) ->
                g.color = Color(0xFFFFFF)
                g.fill(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r))
                g.color = middle
                g.stroke = BasicStroke(4f)
                g.draw(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r))
            }
            g.color = middle
            g.drawString("${times[i].toInt()} ms", i * cell + 8, top + cell + 18)
        }
        g.dispose()
        ImageIO.write(img, "png", file)
    }
}
