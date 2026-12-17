package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

// Animation A2: puppets on disk, under the app's files:
//
//   kid-puppets/<id>/puppet.json       A1's Puppet as JSON ("version": 1)
//   kid-puppets/<id>/parts/<name>.png  each part's picture, cut to its paint (Part.file, Part.box)
//   kid-puppets/<id>/thumb.png         a small picture of it as drawn
//
// One puppet per character drawing: its folder's name (the drawing's folder's name) is the id.
// Anything else in a puppet's folder (his own moves, later) is kept when the puppet is made again.
//
// Making one from the open drawing: the engine writes every paint layer as a full-size PNG
// (CanvasSession.exportLayerPngs; see KidPuppet), and [PuppetStore.make] reads them one at a time:
// each is measured (an AlphaGrid for the auto-rig, and the exact box of its paint), cut to that box
// and let go, so at most one full-size layer (about 15 MB on the tablet) is held at once.

/** What making a puppet gave. */
sealed class PuppetMade {
    /** The puppet with its pictures ([loaded]); [rules]: how each part's joint was found; [millis]: how long reading and rigging took. */
    class Ok(val loaded: LoadedPuppet, val rules: Map<String, JointRule>, val millis: Long) : PuppetMade()

    /** Nothing drawn on the Body. */
    data object NoBody : PuppetMade()
}

/** One layer measured: its [grid] for the rig, and its paint cut out ([picture], from [box]; null if it has none). */
class MeasuredLayer(val grid: AlphaGrid, val box: PartBox?, val picture: Bitmap?)

/** What a kept puppet is before making one again. */
sealed class PuppetBefore {
    /** None kept (or a broken one, now set aside). */
    data object None : PuppetBefore()

    /** The one kept: its hand-placed joints are kept. */
    data class Ok(val puppet: Puppet) : PuppetBefore()

    /** Made by a newer app: left untouched, nothing made. */
    data object TooNew : PuppetBefore()
}

/**
 * Puppets kept under [root], one folder each. Every change is made whole or not at all, and what
 * else a puppet's folder holds (his moves) is never deleted except by [forget]. A save cut off
 * half way (the app killed between two renames) is put right the next time that puppet is
 * touched ([recover]). [rename] is File.renameTo (tests make it fail).
 */
class PuppetStore(val root: File, private val rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) }) {
    fun folder(id: String): File = File(root, id)

    /** Whether a puppet is kept for [id]. */
    fun has(id: String): Boolean {
        synchronized(this) {
            recover(id)
            return File(folder(id), FILE).isFile
        }
    }

    /** The puppet kept for [id], as read (null if there is none). Never throws. */
    fun read(id: String): PuppetRead<Puppet>? {
        synchronized(this) { recover(id) }
        val f = File(folder(id), FILE)
        if (!f.isFile) return null
        val text = runCatching { f.readText() }.getOrElse { return PuppetRead.Broken("can't read ${f.name}: ${it.message}") }
        return Puppet.fromJson(text)
    }

    /** The puppet kept for [id] with its pictures, or null (none, or not readable). A picture that is missing is left out. */
    fun load(id: String): LoadedPuppet? {
        val puppet = (read(id) as? PuppetRead.Ok)?.value ?: return null
        val dir = folder(id)
        val pictures = HashMap<String, Bitmap>()
        for (part in puppet.parts) {
            val f = File(dir, part.file)
            if (!f.isFile) continue
            BitmapFactory.decodeFile(f.path)?.let { pictures[part.file] = it }
        }
        return LoadedPuppet(puppet, pictures)
    }

    /** The small picture kept with [id], or null. */
    fun thumbnail(id: String): Bitmap? = File(folder(id), THUMB).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    /**
     * Before making [id]'s puppet again: the one kept ([PuppetBefore.Ok]), none, or one made by a
     * newer app ([PuppetBefore.TooNew]: left alone). A broken one is set aside (its folder renamed
     * `<id>.broken-<n>`, never deleted) and counts as none.
     */
    fun before(id: String): PuppetBefore {
        synchronized(this) {
            return when (val r = read(id)) {
            null -> PuppetBefore.None
            is PuppetRead.Ok -> PuppetBefore.Ok(r.value)
            is PuppetRead.TooNew -> PuppetBefore.TooNew
            is PuppetRead.Broken -> {
                Log.w(TAG, "puppet $id is broken (${r.why}): set aside")
                val aside = File(root, "$id$BROKEN${System.nanoTime()}")
                if (!rename(folder(id), aside)) error("can't set the broken puppet aside")
                PuppetBefore.None
            }
            }
        }
    }

    /**
     * [loaded] kept: its JSON, every picture and a thumbnail, written to a new folder that then
     * takes the old one's place; what else the old one held (his moves) is moved across after.
     */
    fun save(loaded: LoadedPuppet) {
        val id = loaded.puppet.id
        root.mkdirs()
        val fresh = File(root, "$id$NEW${System.nanoTime()}")
        synchronized(this) { inProgress += fresh.name }
        try {
            File(fresh, PARTS).mkdirs()
            for (part in loaded.puppet.parts) {
                val bmp = loaded.picture(part) ?: continue
                writePng(bmp, File(fresh, part.file))
            }
            writePng(PuppetCanvas.thumbnail(loaded, THUMB_SIDE), File(fresh, THUMB))
            File(fresh, FILE).writeText(loaded.puppet.toJson())
            synchronized(this) { swapIn(id, fresh) }
        } finally {
            // (a new folder never holds his moves: they are only ever moved into the real one)
            if (fresh.exists()) fresh.deleteRecursively()
            synchronized(this) { inProgress -= fresh.name }
        }
    }

    /** New folders being written now (not leftovers of a save cut off). */
    private val inProgress = HashSet<String>()

    /** (tests) [name] is a new folder being written now. */
    internal fun writing(name: String) = synchronized(this) { inProgress += name }

    /**
     * [fresh] (a whole new puppet) put in [id]'s place: the old folder renamed aside, [fresh]
     * renamed in, then what else the old held moved across and the old (only the old puppet's
     * own files left) deleted. A failure on the way leaves the old folder whole, in place or
     * aside, where [recover] finds it.
     */
    internal fun swapIn(id: String, fresh: File) {
        recover(id)
        val dir = folder(id)
        var old: File? = null
        if (dir.exists()) {
            old = File(root, "$id$OLD${System.nanoTime()}")
            if (!rename(dir, old)) error("can't move the old puppet aside")
        }
        if (!rename(fresh, dir)) {
            if (old != null && !rename(old, dir)) Log.e(TAG, "the old puppet $id is left aside; it is put back next time")
            error("can't put the new puppet in place")
        }
        if (old != null) settle(old, dir)
    }

    /**
     * After a cut-off save: [id]'s folder missing with an old one aside: the old put back; with
     * both: what else the old held (his moves) moved into the real one, and the old deleted once
     * only its own puppet files are left. Half-written new folders are deleted.
     */
    internal fun recover(id: String) {
        if (!valid(id)) return
        val dir = folder(id)
        val all = root.listFiles() ?: return
        val olds = all.filter { it.name.startsWith("$id$OLD") }.sortedByDescending { it.name.substringAfterLast('-').toLongOrNull() ?: 0L }
        for (o in olds) {
            if (!dir.exists()) {
                if (rename(o, dir)) continue
            } else {
                settle(o, dir)
            }
        }
        all.filter { it.name.startsWith("$id$NEW") && it.name !in inProgress }.forEach { it.deleteRecursively() }
    }

    /** What [old] holds besides the puppet's own files moved into [dir] (a folder merged into one of the same name); [old] deleted if nothing else is left in it. */
    private fun settle(old: File, dir: File) {
        val keep = old.listFiles()?.filter { it.name !in OWN }.orEmpty()
        for (f in keep) merge(f, File(dir, f.name))
        if (old.listFiles()?.none { it.name !in OWN } != false) old.deleteRecursively()
    }

    private fun merge(from: File, to: File) {
        if (!to.exists()) {
            rename(from, to)
            return
        }
        if (from.isDirectory && to.isDirectory) {
            from.listFiles()?.forEach { merge(it, File(to, it.name)) }
            if (from.listFiles()?.isEmpty() == true) from.delete()
        }
        // (the same file in both: the newer folder's stays; the other is left where it is)
    }

    /** Only [puppet]'s JSON written again (its joints fixed): its pictures stay as they are. */
    fun saveJson(puppet: Puppet) {
        synchronized(this) { recover(puppet.id) }
        val dir = folder(puppet.id)
        dir.mkdirs()
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(puppet.toJson())
        if (!rename(tmp, File(dir, FILE))) {
            File(dir, FILE).delete()
            if (!rename(tmp, File(dir, FILE))) error("can't write ${puppet.id}'s file")
        }
    }

    /** The puppet of [id] gone (its drawing was deleted), with anything left aside for it. An odd id (a path, empty, "." or "..") does nothing. */
    fun forget(id: String) {
        if (!valid(id)) return
        synchronized(this) {
            recover(id)
            folder(id).deleteRecursively()
            root.listFiles()?.filter { it.name.startsWith("$id$OLD") || it.name.startsWith("$id$NEW") || it.name.startsWith("$id$BROKEN") }?.forEach { it.deleteRecursively() }
        }
    }

    companion object {
        private const val TAG = "kid-puppet"
        const val FILE = "puppet.json"
        const val THUMB = "thumb.png"
        const val PARTS = "parts"
        const val THUMB_SIDE = 256
        private val OWN = setOf(FILE, THUMB, PARTS, "$FILE.tmp")
        private const val OLD = ".old-"
        private const val NEW = ".new-"
        private const val BROKEN = ".broken-"

        /** A puppet id that names one folder in the store. */
        fun valid(id: String): Boolean = id.isNotBlank() && id != "." && id != ".." && !id.contains('/') && !id.contains('\\') && !id.contains('\u0000')

        private fun writePng(bmp: Bitmap, f: File) {
            f.parentFile?.mkdirs()
            f.outputStream().use { if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) error("can't write ${f.name}") }
        }

        /**
         * A puppet of [skeleton] from a [width] × [height] canvas's layers, each a full-size PNG in
         * [layerFiles] named after its layer ("Left arm.png"; others are ignored): measured, rigged
         * ([PuppetRig]) and each part cut to its paint. [before] (the puppet made last time) keeps
         * the joints he placed by hand. Not on the main thread.
         */
        fun make(layerFiles: List<File>, skeleton: Skeleton, width: Int, height: Int, id: String, drawing: String, before: Puppet? = null): PuppetMade {
            val start = System.nanoTime()
            val cell = AlphaGrid.cellFor(width, height)
            val measured = LinkedHashMap<String, MeasuredLayer>()
            for (f in layerFiles) {
                val name = f.nameWithoutExtension
                if (!PuppetSkeletons.carries(skeleton, name) || PuppetSkeletons.basePart(name) == null) continue
                val full = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: continue
                try {
                    measured[name] = measure(full, width, height, cell)
                } finally {
                    full.recycle()
                }
            }
            val made = make(measured, skeleton, width, height, id, drawing, before)
            if (made is PuppetMade.Ok) {
                val ms = (System.nanoTime() - start) / 1_000_000
                Log.i(TAG, "layers read and rigged in $ms ms (${measured.size} layers)")
                return PuppetMade.Ok(made.loaded, made.rules, ms)
            }
            return made
        }

        /** A puppet from layers already [measured] (layer name to its grid and cut-out paint). */
        fun make(measured: Map<String, MeasuredLayer>, skeleton: Skeleton, width: Int, height: Int, id: String, drawing: String, before: Puppet? = null): PuppetMade {
            val start = System.nanoTime()
            val rigged = PuppetRig.rig(skeleton, width, height, measured.mapValues { it.value.grid }, id, drawing, before)
            if (rigged !is RigResult.Rigged) return PuppetMade.NoBody
            val pictures = HashMap<String, Bitmap>()
            val boxes = HashMap<String, PartBox>()
            for (piece in rigged.pieces) {
                val layer = measured[piece.layer] ?: continue
                val pic = layer.picture ?: continue
                val box = layer.box ?: continue
                val owns = piece.owns
                if (owns == null) {
                    pictures["$PARTS/${piece.name}.png"] = pic
                    boxes[piece.name] = box
                    continue
                }
                val cut = cutPiece(pic, box, piece.box, layer.grid, owns) ?: continue
                pictures["$PARTS/${piece.name}.png"] = cut.second
                boxes[piece.name] = cut.first
            }
            val puppet = rigged.puppet.copy(parts = rigged.puppet.parts.filter { it.layer in boxes }.map { it.copy(box = boxes.getValue(it.layer)) })
            return PuppetMade.Ok(LoadedPuppet(puppet, pictures), rigged.rules, (System.nanoTime() - start) / 1_000_000)
        }

        /**
         * [full] (a whole layer, [width] × [height] canvas pixels) measured: its grid of cells
         * [cell] pixels square, each the most opaque pixel in it, and its paint cut out to the
         * exact box of every pixel not wholly see-through.
         */
        fun measure(full: Bitmap, width: Int, height: Int, cell: Int): MeasuredLayer {
            val grid = AlphaGrid.empty(width, height, cell)
            val w = min(full.width, width)
            val h = min(full.height, height)
            val (bytes, rowBytes) = alphaBytes(full)
            var x0 = Int.MAX_VALUE
            var y0 = Int.MAX_VALUE
            var x1 = -1
            var y1 = -1
            val ga = grid.alpha
            for (y in 0 until h) {
                val row = y * rowBytes
                val gRow = (y / cell) * grid.width
                var any = false
                for (x in 0 until w) {
                    val a = bytes[row + x].toInt() and 0xFF
                    if (a == 0) continue
                    any = true
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    val gi = gRow + x / cell
                    if (a > (ga[gi].toInt() and 0xFF)) ga[gi] = a.toByte()
                }
                if (any) {
                    if (y < y0) y0 = y
                    y1 = y
                }
            }
            if (x1 < 0) return MeasuredLayer(grid, null, null)
            val box = PartBox(x0, y0, x1 - x0 + 1, y1 - y0 + 1)
            val picture = Bitmap.createBitmap(full, box.left, box.top, box.width, box.height)
            return MeasuredLayer(grid, box, if (picture === full) full.copy(full.config ?: Bitmap.Config.ARGB_8888, false) else picture)
        }

        /** [bmp]'s alpha, one byte a pixel, and the bytes in a row (its own alpha copy, else read a row at a time). */
        private fun alphaBytes(bmp: Bitmap): Pair<ByteArray, Int> {
            runCatching {
                val alpha = bmp.extractAlpha()
                try {
                    val rowBytes = alpha.rowBytes
                    val bytes = ByteArray(rowBytes * alpha.height)
                    alpha.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
                    if (rowBytes >= bmp.width && alpha.height == bmp.height) return bytes to rowBytes
                } finally {
                    alpha.recycle()
                }
            }
            val w = bmp.width
            val bytes = ByteArray(w * bmp.height)
            val row = IntArray(w)
            for (y in 0 until bmp.height) {
                bmp.getPixels(row, 0, w, 0, y, w, 1)
                for (x in 0 until w) bytes[y * w + x] = (row[x] ushr 24).toByte()
            }
            return bytes to w
        }

        /**
         * One piece of a layer holding two (a pair of legs drawn apart): from [picture] (the
         * layer's paint, cut from [box]), only the cells of [grid] that [owns] says are the
         * piece's, within [pieceBox]; cut again to what is left. Null if nothing is.
         */
        internal fun cutPiece(picture: Bitmap, box: PartBox, pieceBox: PartBox, grid: AlphaGrid, owns: (Int, Int) -> Boolean): Pair<PartBox, Bitmap>? {
            val l = max(box.left, pieceBox.left)
            val t = max(box.top, pieceBox.top)
            val r = min(box.left + box.width, pieceBox.left + pieceBox.width + grid.cell.toInt() * 3)
            val b = min(box.top + box.height, pieceBox.top + pieceBox.height + grid.cell.toInt() * 3)
            val l2 = max(box.left, l - grid.cell.toInt() * 3)
            val t2 = max(box.top, t - grid.cell.toInt() * 3)
            if (r <= l2 || b <= t2) return null
            val out = Bitmap.createBitmap(r - l2, b - t2, Bitmap.Config.ARGB_8888, true, picture.colorSpace ?: android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            val c = Canvas(out)
            c.drawBitmap(picture, (box.left - l2).toFloat(), (box.top - t2).toFloat(), null)
            // the piece's cells as a mask over the whole grid, drawn at canvas size: what is not the piece's is cleared
            val mask = Bitmap.createBitmap(grid.width, grid.height, Bitmap.Config.ARGB_8888)
            val px = IntArray(grid.width * grid.height)
            for (gy in 0 until grid.height) for (gx in 0 until grid.width) {
                val cx = ((gx + 0.5f) * grid.cell).toInt()
                val cy = ((gy + 0.5f) * grid.cell).toInt()
                if (owns(cx, cy)) px[gy * grid.width + gx] = -0x1000000
            }
            mask.setPixels(px, 0, grid.width, 0, 0, grid.width, grid.height)
            val m = Matrix().apply {
                setScale(grid.cell, grid.cell)
                postTranslate(-l2.toFloat(), -t2.toFloat())
            }
            c.drawBitmap(mask, m, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
            mask.recycle()
            // cut to what is left
            val left = measure(out, out.width, out.height, 1)
            out.recycle()
            val lb = left.box ?: return null
            return PartBox(l2 + lb.left, t2 + lb.top, lb.width, lb.height) to left.picture!!
        }
    }
}
