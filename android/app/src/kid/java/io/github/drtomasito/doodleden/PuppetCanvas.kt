package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Animation A2: a puppet drawn in a pose onto an android.graphics.Canvas, so the same code draws the
// Stage, a saved video's frame, a thumbnail and the tests' contact sheets. Stiff parts are drawn
// through a matrix; bending parts (arms, legs, tails) and skins through a grid of points
// (Canvas.drawBitmapMesh, hardware-accelerated since Android 4.3), the grid's points placed by A1's
// PartDraw.mesh. Parts go bottom to top, and only the face showing is drawn (PuppetSolve.solve).

/** A puppet with its pictures, ready to draw: [pictures] keyed by `Part.file`. */
class LoadedPuppet(val puppet: Puppet, val pictures: Map<String, Bitmap>) {
    fun picture(part: Part): Bitmap? = pictures[part.file]

    /** The same pictures on a changed puppet (its joints fixed, say). */
    fun with(puppet: Puppet): LoadedPuppet = LoadedPuppet(puppet, pictures)
}

object PuppetCanvas {
    /** A bending part's grid has this many cells along its longer side. */
    const val MESH_CELLS = 16

    /** The grid for [part]: [MESH_CELLS] along its longer side, in proportion (at least 2) along the shorter. */
    fun meshSize(part: Part): Pair<Int, Int> {
        val w = part.box.width.coerceAtLeast(1)
        val h = part.box.height.coerceAtLeast(1)
        val short = { a: Int, b: Int -> (MESH_CELLS * a / b.toFloat()).roundToInt().coerceIn(2, MESH_CELLS) }
        return if (w >= h) MESH_CELLS to short(h, w) else short(w, h) to MESH_CELLS
    }

    private fun picturePaint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    /**
     * [frame] drawn on [canvas] (page pixels are the canvas's), each part's picture from
     * [pictures]; at [alpha] (1 solid, less for a faint ghost: drawn as one picture, so where parts
     * overlap it is no darker).
     */
    fun draw(canvas: Canvas, frame: PuppetFrame, pictures: (Part) -> Bitmap?, alpha: Float = 1f) {
        val a = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        if (a == 0) return
        val layered = a < 255
        if (layered) canvas.saveLayerAlpha(null, a)
        val paint = picturePaint()
        val m = Matrix()
        for (d in frame.parts) {
            val bmp = pictures(d.part) ?: continue
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) continue
            when (d) {
                is PartDraw.Rigid -> {
                    m.setValues(d.matrix.androidValues())
                    // (a picture of another size than its box, a smaller copy say, is stretched to it)
                    if (bmp.width != d.part.box.width || bmp.height != d.part.box.height) {
                        m.preScale(d.part.box.width / bmp.width.toFloat(), d.part.box.height / bmp.height.toFloat())
                    }
                    canvas.save()
                    canvas.concat(m)
                    canvas.drawBitmap(bmp, 0f, 0f, paint)
                    canvas.restore()
                }
                else -> {
                    val (cols, rows) = meshSize(d.part)
                    canvas.drawBitmapMesh(bmp, cols, rows, d.mesh(cols, rows), 0, null, 0, paint)
                }
            }
        }
        if (layered) canvas.restore()
    }

    /** [loaded] in [pose], placed at [at], drawn on [canvas] (see [draw]). */
    fun draw(canvas: Canvas, loaded: LoadedPuppet, pose: Pose, at: PuppetPlace, alpha: Float = 1f): PuppetFrame {
        val frame = PuppetSolve.solve(loaded.puppet, pose, at)
        draw(canvas, frame, loaded::picture, alpha)
        return frame
    }

    /** Where [frame]'s pictures lie on the page (the corners of a coarse grid of each), or null if it has none. */
    fun bounds(frame: PuppetFrame): RectF? {
        var r: RectF? = null
        for (d in frame.parts) {
            val v = d.mesh(4, 4)
            var i = 0
            while (i < v.size) {
                val x = v[i]
                val y = v[i + 1]
                r = r?.apply { union(x, y) } ?: RectF(x, y, x, y)
                i += 2
            }
        }
        return r
    }

    /** A soft shadow on the ground under feet at ([x], [y]), [width] across. */
    fun shadow(canvas: Canvas, x: Float, y: Float, width: Float, alpha: Float = 1f) {
        if (width <= 0f) return
        val rx = width / 2f
        val ry = max(rx * 0.16f, 4f)
        val dark = (0x40 * alpha.coerceIn(0f, 1f)).roundToInt() shl 24
        val half = (0x20 * alpha.coerceIn(0f, 1f)).roundToInt() shl 24
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(dark, half, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
    }

    /**
     * The place that shows [puppet] with its canvas taken to the page by `page = canvas × scale +
     * (dx, dy)`, whatever its feet are: the same picture however its joints were moved.
     */
    fun mapping(puppet: Puppet, scale: Float, dx: Float, dy: Float): PuppetPlace {
        val a = PuppetSolve.anchor(puppet)
        return PuppetPlace(a.x * scale + dx, a.y * scale + dy, size = scale)
    }

    /** The box around [puppet]'s pictures as drawn (canvas pixels), or its whole canvas if it has none. */
    fun drawnBox(puppet: Puppet): RectF {
        if (puppet.parts.isEmpty()) return RectF(0f, 0f, puppet.width.toFloat(), puppet.height.toFloat())
        val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (p in puppet.parts) {
            r.left = min(r.left, p.box.left.toFloat())
            r.top = min(r.top, p.box.top.toFloat())
            r.right = max(r.right, (p.box.left + p.box.width).toFloat())
            r.bottom = max(r.bottom, (p.box.top + p.box.height).toFloat())
        }
        return r
    }

    /** A square picture [side] pixels across of [loaded] as drawn, on nothing (for a shelf or a button). */
    fun thumbnail(loaded: LoadedPuppet, side: Int = 256): Bitmap {
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val box = drawnBox(loaded.puppet)
        val s = side * 0.92f / max(box.width(), box.height()).coerceAtLeast(1f)
        val at = mapping(loaded.puppet, s, side / 2f - box.centerX() * s, side / 2f - box.centerY() * s)
        draw(Canvas(bmp), loaded, Pose(), at)
        return bmp
    }
}
