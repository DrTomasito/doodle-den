package io.github.drtomasito.doodleden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Milestone 9, a flip book from paper, on the engine: the pages as they are scanned (each cleaned
// as Keep my colors cleans a scan, placed on the flip book's canvas and kept as a picture file in
// the cache until the flip book is made), and the calls that make each page after the first a
// frame of the new drawing. KidScan holds the pages ([KidScan.paper]); PaperFlipScreens.kt shows
// them; the rules are in PaperFlipBook.kt.

/** A page cleaned: its picture the flip book's canvas's size (a PNG file in the cache), and a small copy to show. */
internal class PaperPage(val file: File, val thumbnail: ImageBitmap)

/** The pages of a flip book from paper, scanned so far. */
internal class PaperFlipPages(context: Context) {
    private val app: Context = context.applicationContext
    private val dir: File get() = File(app.cacheDir, DIR)

    /** The pages, in the order scanned. */
    var pages by mutableStateOf<List<PaperPage>>(emptyList())
        private set

    /** What is said of the last pages read (some didn't work, or there were more than fit), if anything. */
    var note by mutableStateOf<String?>(null)
        private set

    /** While pages are being cleaned: which ("Getting page 2 of 5 ready…"). */
    var cleaning by mutableStateOf<String?>(null)
        private set

    /** The flip book's canvas (0 × 0 until the first page is in), and where the first page went on it. */
    var canvasWidth = 0
        private set
    var canvasHeight = 0
        private set
    private var first: Placement? = null

    /** The canvas's width over its height, for the pages' cards. */
    val ratio: Float get() = PaperFlipBook.ratio(canvasWidth, canvasHeight)

    /** Another page can be added. */
    val canAdd: Boolean get() = PaperFlipBook.roomFor(pages.size) > 0

    /** All the pages let go of, their files deleted. */
    fun clear() {
        pages = emptyList()
        note = null
        cleaning = null
        first = null
        canvasWidth = 0
        canvasHeight = 0
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    /** P3: page [index] taken out (its file deleted), the others kept in their order. */
    fun remove(index: Int) {
        val page = pages.getOrNull(index) ?: return
        pages = pages.filterIndexed { i, _ -> i != index }
        note = null
        runCatching { page.file.delete() }
    }

    /** The pages' files handed over (to make the flip book of): the pages forgotten here, the files left for [deleteFiles]. */
    fun takeFiles(): List<File> {
        val files = pages.map { it.file }
        pages = emptyList()
        note = null
        first = null
        canvasWidth = 0
        canvasHeight = 0
        return files
    }

    /**
     * The pictures at [uris] (in the order scanned) read with [decode], cleaned and added one after
     * another, off the main thread, as many as there is room for; on a screen [screenWidth] ×
     * [screenHeight] (the canvas's size, decided by the first page). A page that can't be read is
     * left out (the others stay) and said so in [note].
     */
    suspend fun add(uris: List<Uri>, screenWidth: Int, screenHeight: Int, decode: (Uri) -> Bitmap?) {
        if (pages.isEmpty()) runCatching { dir.listFiles()?.forEach { it.delete() } }
        val taken = PaperFlipBook.take(pages.size, uris)
        var failed = 0
        taken.forEachIndexed { i, uri ->
            cleaning = PaperFlipBook.cleaningLabel(i + 1, taken.size)
            val page = withContext(Dispatchers.Default) {
                try {
                    clean(uri, screenWidth, screenHeight, decode)
                } catch (e: Throwable) {
                    // (out of memory included: one page too big is no reason to lose the others)
                    AppLog.e(TAG, "a flip book page couldn't be cleaned", e)
                    null
                }
            }
            if (page == null) failed++ else pages = pages + page
        }
        cleaning = null
        note = PaperFlipBook.note(failed, uris.size - taken.size)
    }

    /** The page at [uri] read, cleaned (Keep my colors, at the sliders' starting places) and placed on the canvas, kept as a file; null if it can't be read. */
    private fun clean(uri: Uri, screenWidth: Int, screenHeight: Int, decode: (Uri) -> Bitmap?): PaperPage? {
        val picture = decode(uri) ?: return null
        val w = picture.width
        val h = picture.height
        val argb = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        picture.recycle()
        val colors = ScanSource(argb, w, h).argb(ScanMode.COLORS, PaperToLines.DEFAULT_DARKER, PaperToLines.DEFAULT_SPECKS)
        val cleaned = Bitmap.createBitmap(colors, w, h, Bitmap.Config.ARGB_8888)
        // the first page decides the canvas
        val (cw, ch) = if (first == null) {
            PaperFlipBook.canvasFor(w, h, screenWidth.coerceAtLeast(1), screenHeight.coerceAtLeast(1))
        } else {
            canvasWidth to canvasHeight
        }
        val at = PaperFlipBook.place(w, h, first, cw, ch)
        val canvas = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        try {
            android.graphics.Canvas(canvas).drawBitmap(cleaned, null, RectF(at.left, at.top, at.left + at.width, at.top + at.height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            cleaned.recycle()
            dir.mkdirs()
            val file = File(dir, "page-${System.nanoTime()}.png")
            file.outputStream().use { canvas.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val (tw, th) = PaperFlipBook.thumbSize(cw, ch)
            val thumb = Bitmap.createScaledBitmap(canvas, tw, th, true)
            if (first == null) {
                canvasWidth = cw
                canvasHeight = ch
                first = at
            }
            return PaperPage(file, thumb.asImageBitmap())
        } finally {
            canvas.recycle()
        }
    }

    companion object {
        private const val TAG = "kid-scan"
        private const val DIR = "kid-paper-flip"

        /** [files] deleted (once the flip book is made of them, or it couldn't be). */
        fun deleteFiles(files: List<File>) {
            files.forEach { runCatching { it.delete() } }
        }

        /** The picture in [file] as the engine takes a picture: straight RGBA, in sRGB; null if it can't be read. */
        fun framePicture(file: File): ThumbnailImage? {
            return try {
                val options = BitmapFactory.Options().apply {
                    inPremultiplied = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                }
                val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
                val buffer = ByteBuffer.allocate(bitmap.width * bitmap.height * 4)
                bitmap.copyPixelsToBuffer(buffer)
                ThumbnailImage(bitmap.width.toUInt(), bitmap.height.toUInt(), buffer.array()).also { bitmap.recycle() }
            } catch (e: Throwable) {
                AppLog.e(TAG, "a flip book page couldn't be read back", e)
                null
            }
        }
    }
}

/**
 * The new flip book's session's calls, for [PaperFlipSetup]: each page after the first ([files],
 * from 0) read back and put in as a frame above the current one (off the main thread), as
 * ProCraft puts in a video's frames; then Animation Assist turned on with a new flip book's
 * settings, as a new kid flip book starts.
 */
internal class SessionFrames(private val vm: CanvasViewModel, private val s: CanvasSession, private val files: List<File>) : FrameSteps {
    override fun ids(): List<ULong> = s.layers().map { it.id }

    override fun select(id: ULong) {
        s.selectLayer(id)
    }

    override suspend fun addFrame(page: Int): FrameAdded = withContext(Dispatchers.IO) {
        val file = files.getOrNull(page) ?: return@withContext FrameAdded.Unreadable
        val picture = PaperFlipPages.framePicture(file) ?: return@withContext FrameAdded.Unreadable
        val id = s.insertFrame(picture, false) ?: return@withContext FrameAdded.NoRoom
        FrameAdded.Made(id)
    }

    override fun flipBookOn() {
        if (vm.animation == null) vm.changeAnimationAssist(true)
        vm.changeAnimation { KidFlipEngine.kidStart(it) }
    }
}
