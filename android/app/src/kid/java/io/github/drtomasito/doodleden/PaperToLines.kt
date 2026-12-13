package io.github.drtomasito.doodleden

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Milestone 4, scan a drawing: a photo of a paper drawing turned into lines on see-through paper,
// as plain logic on pixel arrays (no Android, no AI), so it can be tested on its own. KidScan runs
// it off the main thread and puts the result on a coloring picture's Outline layer.
//
// How: the picture as brightness; the paper's own brightness estimated nearby (the brightest
// around each spot, from a small blurred map), so a shadow across the page isn't taken for ink;
// the picture divided by it, which leaves 0 for paper and more for darker ink; that darkness made
// opacity (dark lines solid, light pencil soft); and small specks taken out.

/** A scanned page as darkness, 0 (paper) to 1 (black ink), the paper's own shading divided out; [width] × [height], row by row. */
class PaperDarkness(val width: Int, val height: Int, val dark: FloatArray)

/** Where a picture goes on a canvas: its left and top edges and its size there, in canvas pixels. */
data class Placement(val left: Float, val top: Float, val width: Float, val height: Float)

object PaperToLines {
    /** The long side the lines are worked out at, at most (in pixels). */
    const val MOST_SIDE = 2048

    /** The long side of the preview, at most: quick to work out again as a slider moves. */
    const val PREVIEW_SIDE = 1024

    /** The lines' colour, sRGB 0xRRGGBB: the palette's black. */
    const val LINE_RGB = 0x1E1E1E

    /** Where the "Lighter / darker lines" slider starts. */
    const val DEFAULT_DARKER = 0.5f

    /** Where the "Clean up specks" slider starts. */
    const val DEFAULT_SPECKS = 0.3f

    /** The size [width] × [height] scaled down (never up) so its long side is at most [most]; at least 1 × 1. */
    fun sizeWithin(width: Int, height: Int, most: Int): Pair<Int, Int> {
        val long = max(width, height)
        if (long <= most || long <= 0) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val k = most.toDouble() / long
        return (width * k).roundToInt().coerceIn(1, most) to (height * k).roundToInt().coerceIn(1, most)
    }

    // ---- darkness ----

    /** [argb] (0xAARRGGBB, [width] × [height], row by row) as darkness, with the paper's shading divided out. */
    fun darkness(argb: IntArray, width: Int, height: Int): PaperDarkness {
        require(width > 0 && height > 0 && argb.size >= width * height) { "no picture" }
        val n = width * height
        val light = FloatArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            light[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        val paper = paperLight(light, width, height)
        val dark = FloatArray(n)
        for (i in 0 until n) {
            val p = max(paper[i], MIN_PAPER)
            dark[i] = (1f - light[i] / p).coerceIn(0f, 1f)
        }
        return PaperDarkness(width, height, dark)
    }

    /**
     * How bright the paper is around each pixel: the brightest in each block (a block about a 64th
     * of the long side); a block much darker than the brightest near it is all ink (a thick line, a
     * patch colored in), and takes its paper from the blocks around it; smoothed, then spread back
     * over the pixels between the blocks' middles.
     */
    internal fun paperLight(light: FloatArray, width: Int, height: Int): FloatArray {
        val block = max(MIN_BLOCK, max(width, height) / BLOCKS_ALONG)
        val bw = ceil(width / block.toDouble()).toInt()
        val bh = ceil(height / block.toDouble()).toInt()
        var map = FloatArray(bw * bh)
        for (y in 0 until height) {
            val row = (y / block) * bw
            val at = y * width
            for (x in 0 until width) {
                val k = row + x / block
                val v = light[at + x]
                if (v > map[k]) map[k] = v
            }
        }
        map = inkFilled(map, bw, bh)
        map = smoothed(map, bw, bh)
        // spread back: each pixel between the four nearest blocks' middles
        val out = FloatArray(width * height)
        for (y in 0 until height) {
            val fy = ((y + 0.5f) / block - 0.5f).coerceIn(0f, (bh - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = min(y0 + 1, bh - 1)
            val ty = fy - y0
            for (x in 0 until width) {
                val fx = ((x + 0.5f) / block - 0.5f).coerceIn(0f, (bw - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = min(x0 + 1, bw - 1)
                val tx = fx - x0
                val top = map[y0 * bw + x0] * (1 - tx) + map[y0 * bw + x1] * tx
                val bottom = map[y1 * bw + x0] * (1 - tx) + map[y1 * bw + x1] * tx
                out[y * width + x] = top * (1 - ty) + bottom * ty
            }
        }
        return out
    }

    /**
     * [map] (each block's brightest) with each block that is all ink given the paper of the blocks
     * around it: the average of its paper neighbours, spreading inwards a ring at a time. A block
     * is all ink if it is darker than [INK_SHARE] of the brightest within two blocks, or touches
     * one that is and is that much darker than the paper that one was measured against (so a big
     * patch colored in is ink all through, not only at its edges; a shadow, lighter, isn't).
     */
    private fun inkFilled(map: FloatArray, w: Int, h: Int): FloatArray {
        val out = map.copyOf()
        val known = BooleanArray(map.size) { true }
        val paperOf = FloatArray(map.size)
        val queue = IntArray(map.size)
        var tail = 0
        for (y in 0 until h) for (x in 0 until w) {
            var near = 0f
            for (dy in -2..2) for (dx in -2..2) {
                val yy = y + dy
                val xx = x + dx
                if (yy in 0 until h && xx in 0 until w) near = max(near, map[yy * w + xx])
            }
            val k = y * w + x
            if (map[k] < INK_SHARE * near) {
                known[k] = false
                paperOf[k] = near
                queue[tail++] = k
            }
        }
        var head = 0
        while (head < tail) {
            val k = queue[head++]
            val x = k % w
            val y = k / w
            for (dy in -1..1) for (dx in -1..1) {
                val yy = y + dy
                val xx = x + dx
                if (yy !in 0 until h || xx !in 0 until w) continue
                val q = yy * w + xx
                if (known[q] && map[q] < INK_SHARE * paperOf[k]) {
                    known[q] = false
                    paperOf[q] = paperOf[k]
                    queue[tail++] = q
                }
            }
        }
        var unknown = known.count { !it }
        while (unknown > 0) {
            val was = known.copyOf()
            for (y in 0 until h) for (x in 0 until w) {
                val k = y * w + x
                if (was[k]) continue
                var sum = 0f
                var count = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val yy = y + dy
                    val xx = x + dx
                    if (yy in 0 until h && xx in 0 until w && was[yy * w + xx]) {
                        sum += out[yy * w + xx]
                        count++
                    }
                }
                if (count > 0) {
                    out[k] = sum / count
                    known[k] = true
                    unknown--
                }
            }
            // (none known at all: a page all ink is left as it is)
            if (known.contentEquals(was)) break
        }
        return out
    }

    /** Each cell the average of itself and its neighbours (those inside). */
    private fun smoothed(map: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(map.size)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0f
            var count = 0
            for (dy in -1..1) for (dx in -1..1) {
                val yy = y + dy
                val xx = x + dx
                if (yy in 0 until h && xx in 0 until w) {
                    sum += map[yy * w + xx]
                    count++
                }
            }
            out[y * w + x] = sum / count
        }
        return out
    }

    // ---- lines ----

    /** Darkness below this is paper, for the "Lighter / darker lines" slider at [darker] (0 lighter, 1 darker). */
    fun threshold(darker: Float): Float = lerp(0.32f, 0.08f, darker.coerceIn(0f, 1f))

    /** Darkness at and above this is solid, for the slider at [darker]. */
    fun solidAt(darker: Float): Float = lerp(0.75f, 0.40f, darker.coerceIn(0f, 1f))

    /** Specks smaller than this many pixels are taken out, on a [width] × [height] picture, for the "Clean up specks" slider at [specks] (0 none, 1 most). */
    fun speckPixels(specks: Float, width: Int, height: Int): Int {
        val s = specks.coerceIn(0f, 1f)
        return (s * s * width.toLong() * height / SPECK_AREA_SHARE).roundToInt()
    }

    /**
     * The lines' opacity (0..255 as unsigned bytes, row by row) of [d], for the sliders at [darker]
     * and [specks]: dark lines solid, light pencil soft, paper clear, specks taken out.
     */
    fun lines(d: PaperDarkness, darker: Float, specks: Float): ByteArray {
        val t = threshold(darker)
        val span = max(solidAt(darker) - t, 0.01f)
        val n = d.width * d.height
        val alpha = ByteArray(n)
        for (i in 0 until n) {
            val a = ((d.dark[i] - t) / span).coerceIn(0f, 1f)
            alpha[i] = (a * 255f + 0.5f).toInt().toByte()
        }
        removeSpecks(alpha, d.width, d.height, speckPixels(specks, d.width, d.height))
        return alpha
    }

    /** Every patch of touching (8 ways) non-clear pixels of fewer than [fewest] pixels made clear. */
    fun removeSpecks(alpha: ByteArray, width: Int, height: Int, fewest: Int) {
        if (fewest <= 1) return
        val n = width * height
        val seen = BooleanArray(n)
        var stack = IntArray(4096)
        val members = IntArray(fewest)
        for (start in 0 until n) {
            if (seen[start] || alpha[start].toInt() == 0) continue
            seen[start] = true
            var top = 0
            stack[top++] = start
            var count = 0
            while (top > 0) {
                val p = stack[--top]
                if (count < fewest) members[count] = p
                count++
                val px = p % width
                val py = p / width
                for (dy in -1..1) {
                    val yy = py + dy
                    if (yy < 0 || yy >= height) continue
                    for (dx in -1..1) {
                        val xx = px + dx
                        if (xx < 0 || xx >= width) continue
                        val q = yy * width + xx
                        if (seen[q] || alpha[q].toInt() == 0) continue
                        seen[q] = true
                        if (top == stack.size) stack = stack.copyOf(stack.size * 2)
                        stack[top++] = q
                    }
                }
            }
            if (count < fewest) for (k in 0 until count) alpha[members[k]] = 0
        }
    }

    /** [alpha] as colours (0xAARRGGBB, not premultiplied): the line colour at each opacity. */
    fun colors(alpha: ByteArray): IntArray = IntArray(alpha.size) { i -> ((alpha[i].toInt() and 0xFF) shl 24) or LINE_RGB }

    // ---- onto a canvas ----

    /**
     * The canvas a scan [scanWidth] × [scanHeight] goes on, for a screen [screenWidth] ×
     * [screenHeight]: the screen's size, lying down (wider than tall) for a scan wider than tall
     * or square, else standing up.
     */
    fun canvasFor(scanWidth: Int, scanHeight: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
        val long = max(screenWidth, screenHeight).coerceAtLeast(1)
        val short = min(screenWidth, screenHeight).coerceAtLeast(1)
        return if (scanWidth >= scanHeight) long to short else short to long
    }

    /** A picture [width] × [height] scaled to fit a canvas [canvasWidth] × [canvasHeight] (up or down), in its middle. */
    fun fit(width: Int, height: Int, canvasWidth: Int, canvasHeight: Int): Placement {
        val k = min(canvasWidth / width.coerceAtLeast(1).toFloat(), canvasHeight / height.coerceAtLeast(1).toFloat())
        val w = width * k
        val h = height * k
        return Placement((canvasWidth - w) / 2f, (canvasHeight - h) / 2f, w, h)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** The paper taken as at least this bright (a page nearly black is no page). */
    private const val MIN_PAPER = 0.12f
    private const val MIN_BLOCK = 4
    private const val BLOCKS_ALONG = 64

    /** A block darker than this share of the brightest near it is all ink, not paper in shadow. */
    private const val INK_SHARE = 0.85f

    /** At the slider's top, specks up to the picture's area over this are taken out (about 22 × 22 pixels at 2048 × 1448). */
    private const val SPECK_AREA_SHARE = 6000f
}
