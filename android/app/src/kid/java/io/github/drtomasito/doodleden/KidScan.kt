package io.github.drtomasito.doodleden

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.CanvasSession
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Milestone 4, scan a drawing, on the engine: Google's document scanner (or the camera app, if
 * the scanner can't be had), the photo made into lines ([PaperToLines]) with a preview, and the
 * lines made into a new coloring picture, on its Outline layer, opened on Color. KidEngine holds
 * one ([KidEngine.scan]); ScanScreens.kt shows it.
 *
 * Milestone 5, keep my colors: the preview's choice ([mode]); with Keep my colors the photo keeps
 * its own colours, the paper made see-through ([PaperToColors]), and becomes the locked bottom
 * layer of a new plain drawing, a blank layer above it chosen ([ScanSetup]).
 *
 * How the picture starts with nothing to undo: the lines (fitted into a picture the canvas's size)
 * become a new drawing of their own, as ProCraft's "new from a picture" makes one; Background and
 * Color are made below them before the drawing screen shows ([ScanGate] waits for [finishSetup]),
 * when no change is an undo step yet (as with a new coloring picture, see [KidColoring]).
 *
 * Milestone 9, a flip book from paper: asked first ([kind]), the scanner takes up to 12 pages;
 * each is cleaned as Keep my colors cleans a scan and kept ([paper], KidPaperFlip.kt), shown on
 * the pages screen (more can be added, by scanner or camera), and made into a new flip book: the
 * first page its one layer, the others made frames before it shows ([finishSetup]).
 */
class KidScan internal constructor(private val vm: CanvasViewModel, context: Context) {
    private val app: Context = context.applicationContext
    private val scope get() = vm.viewModelScope

    /** Where scanning is. */
    enum class Stage {
        /** Nothing under way. */
        IDLE,

        /** M9: asked what the scan is for, one drawing or flip book pages (the scanner is told how many pages). */
        CHOOSING,

        /** The scanner asked for (Play services may be fetching it): it opens when ready. */
        STARTING,

        /** The scanner is open. */
        SCANNING,

        /** The scanner couldn't be had: a photo offered instead. */
        CANT_SCAN,

        /** The camera app asked for. */
        CAMERA_WANTED,

        /** The camera app is open. */
        PHOTOGRAPHING,

        /** The scan or photo being read and made into lines. */
        READING,

        /** His lines shown, with the two sliders. */
        PREVIEW,

        /** M9: a flip book's pages shown, to make it of or to add more to. */
        PAGES,

        /** The coloring picture being made. */
        MAKING,
    }

    var stage by mutableStateOf(Stage.IDLE)
        private set

    /** The preview of the lines (null while it is worked out the first time). */
    var preview by mutableStateOf<ImageBitmap?>(null)
        private set

    /** The scan's width over its height. */
    var ratio by mutableStateOf(1f)
        private set

    /** The "Lighter / darker lines" slider, 0..1. */
    var darker by mutableStateOf(PaperToLines.DEFAULT_DARKER)
        private set

    /** The "Clean up specks" slider, 0..1. */
    var specks by mutableStateOf(PaperToLines.DEFAULT_SPECKS)
        private set

    /** M5: what the scan becomes, as chosen on the preview (Just my lines to start with). */
    var mode by mutableStateOf(ScanMode.LINES)
        private set

    /** M5: what [preview] shows (it follows [mode] once worked out). */
    var shownMode by mutableStateOf(ScanMode.LINES)
        private set

    /** M5: what the new drawing being made is to become, once its session is there. */
    private var setupMode = ScanMode.LINES

    /** M5: a new plain drawing was made from a scan: it starts with the default brush, as a new drawing does (see [takeFreshDrawing]). */
    private var freshDrawing = false

    /** M9: what the scan is for, as chosen first. */
    var kind by mutableStateOf(ScanKind.ONE_DRAWING)
        private set

    /** M9: a flip book's pages, scanned so far. */
    internal val paper = PaperFlipPages(context)

    /** M9: the new drawing being made is a flip book from paper, of these pages' files (the first is its one layer). */
    private var flipFiles: List<File>? = null

    /** M9: its frames are being made. */
    private var flipSetupRunning = false

    /** M9: a flip book from paper is being made (its frames, before it shows). */
    val makingFlipBook: Boolean get() = flipFiles != null

    /** A new coloring picture from a scan asked for: its layers are made once its session is there, before it shows. */
    var setupPending by mutableStateOf(false)
        private set

    /** The last picture came from the camera app (Try again opens it again), not the scanner. */
    private var fromCamera = false

    /** The screen's size as scanning started, for the canvas's. */
    private var screenWidth = 1
    private var screenHeight = 1

    /** The scan at up to [PaperToLines.MOST_SIDE] on its long side, and the preview's picture (with its lines and colours). */
    private var full: Bitmap? = null
    private var small: ScanSource? = null

    // ---- starting ----

    /** "Scan a drawing": the scanner opened, for a canvas the size of the screen [width] × [height]. */
    fun start(width: Int, height: Int) {
        if (stage != Stage.IDLE || vm.opening || vm.session != null) return
        screenWidth = width.coerceAtLeast(1)
        screenHeight = height.coerceAtLeast(1)
        darker = PaperToLines.DEFAULT_DARKER
        specks = PaperToLines.DEFAULT_SPECKS
        mode = ScanMode.LINES // M5: Just my lines to start with
        fromCamera = false
        kind = ScanKind.ONE_DRAWING // M9: what it is for, asked first
        paper.clear()
        stage = Stage.CHOOSING
    }

    /** M9: "One drawing" or "Flip book" chosen: the scanner opens. */
    fun choose(k: ScanKind) {
        if (stage != Stage.CHOOSING) return
        kind = k
        stage = Stage.STARTING
    }

    /** M9: the last page came from the camera app (adding another opens it again), not the scanner. */
    val byCamera: Boolean get() = fromCamera

    /** M9: making a flip book from paper (else one drawing). */
    private val flip: Boolean get() = kind == ScanKind.FLIP_BOOK

    /** M9: where a scanner or camera put away goes back to: a flip book's pages, if it has some, else the home screen. */
    private fun putAway(): Stage = if (flip && paper.pages.isNotEmpty()) Stage.PAGES else Stage.IDLE

    /** M9: "Add more pages" (or "Add another page" after a photo): the scanner (or the camera app) again. */
    fun addPages() {
        if (stage != Stage.PAGES || !paper.canAdd) return
        stage = if (fromCamera) Stage.CAMERA_WANTED else Stage.STARTING
    }

    /**
     * The scanner asked of Play services from [activity] (it fetches it the first time): [launch]
     * opens it. If it can't be had, or doesn't come within [SCANNER_WAIT_MS], a photo is offered.
     */
    internal fun askScanner(activity: Activity, launch: (IntentSender) -> Unit) {
        if (stage != Stage.STARTING) return
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setPageLimit(if (flip) PaperFlipBook.scannerLimit(paper.pages.size) else 1) // M9: a flip book's pages
            .setGalleryImportAllowed(true)
            .build()
        try {
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { sender ->
                    if (stage != Stage.STARTING) return@addOnSuccessListener
                    stage = Stage.SCANNING
                    try {
                        launch(sender)
                    } catch (e: Exception) {
                        cantScan("the scanner wouldn't open", e)
                    }
                }
                .addOnFailureListener { e -> if (stage == Stage.STARTING) cantScan("the scanner isn't there", e) }
        } catch (e: Throwable) {
            // (no Play services at all, say)
            cantScan("the scanner couldn't be asked for", e)
            return
        }
        scope.launch {
            delay(SCANNER_WAIT_MS)
            if (stage == Stage.STARTING) cantScan("the scanner took too long", null)
        }
    }

    private fun cantScan(why: String, e: Throwable?) {
        AppLog.e(TAG, why, e)
        stage = Stage.CANT_SCAN
    }

    /** The scanner closed: its page read, or (put away) nothing. */
    internal fun scanned(resultCode: Int, data: android.content.Intent?) {
        if (stage != Stage.SCANNING) return
        if (resultCode != Activity.RESULT_OK) {
            stage = putAway() // M9
            return
        }
        if (flip) { // M9: every page, in the order scanned
            val uris = runCatching { GmsDocumentScanningResult.fromActivityResultIntent(data)?.pages?.mapNotNull { it.imageUri } }
                .onFailure { AppLog.e(TAG, "the scanner's result couldn't be read", it) }
                .getOrNull()
            if (uris.isNullOrEmpty()) cantScan("the scanner gave no pages", null) else readPages(uris)
            return
        }
        val uri = runCatching { GmsDocumentScanningResult.fromActivityResultIntent(data)?.pages?.firstOrNull()?.imageUri }
            .onFailure { AppLog.e(TAG, "the scanner's result couldn't be read", it) }
            .getOrNull()
        if (uri == null) {
            cantScan("the scanner gave no page", null)
            return
        }
        read(uri)
    }

    /** "Take a photo instead" (or Try again after one): the camera app asked for. */
    fun photoInstead() {
        if (stage != Stage.CANT_SCAN && stage != Stage.PREVIEW && stage != Stage.IDLE && stage != Stage.PAGES) return
        fromCamera = true
        stage = Stage.CAMERA_WANTED
    }

    /** Where the camera app writes its photo: a file of ours it is given leave to write (as ProCraft's own Take a photo). */
    internal fun photoUri(): Uri {
        val dir = File(app.cacheDir, "exports").apply { mkdirs() }
        return FileProvider.getUriForFile(app, app.packageName + ".files", File(dir, PHOTO_FILE))
    }

    /** The camera app is being opened. */
    internal fun photographing() {
        if (stage == Stage.CAMERA_WANTED) stage = Stage.PHOTOGRAPHING
    }

    /** No camera app on the tablet. */
    internal fun noCamera() {
        stage = putAway() // M9
        vm.message = "There's no camera app to take a photo with."
    }

    /** The camera app closed: [taken] or not. */
    internal fun photographed(taken: Boolean) {
        if (stage != Stage.PHOTOGRAPHING) return
        if (!taken) {
            stage = putAway() // M9
            return
        }
        if (flip) readPages(listOf(photoUri())) else read(photoUri()) // M9: a flip book's page
    }

    /** "Not now": back to the home screen. */
    fun cancel() {
        if (stage == Stage.MAKING || stage == Stage.READING) return
        // M9: the scanner put away while adding pages goes back to them; from the pages, they go
        if (stage != Stage.PAGES && putAway() == Stage.PAGES) {
            stage = Stage.PAGES
            return
        }
        paper.clear()
        forget()
        stage = Stage.IDLE
    }

    /** P3: page [index] of a flip book's pages taken out; the last one taken out, back to the home screen. */
    fun removePage(index: Int) {
        if (stage != Stage.PAGES) return
        paper.remove(index)
        if (paper.pages.isEmpty()) cancel()
    }

    /** "Try again": the scanner (or the camera app) again. */
    fun tryAgain() {
        if (stage != Stage.PREVIEW) return
        forget()
        if (fromCamera) {
            stage = Stage.CAMERA_WANTED
        } else {
            stage = Stage.STARTING
        }
    }

    private fun forget() {
        full = null
        small = null
        preview = null
    }

    // ---- the preview ----

    /** The picture at [uri] read, turned upright, made smaller, and its lines worked out for the preview. */
    private fun read(uri: Uri) {
        stage = Stage.READING
        forget()
        val dk = darker
        val sp = specks
        val md = mode
        scope.launch {
            val read = withContext(Dispatchers.Default) {
                try {
                    val picture = decode(uri) ?: return@withContext null
                    val (pw, ph) = PaperToLines.sizeWithin(picture.width, picture.height, PaperToLines.PREVIEW_SIDE)
                    val shrunk = if (pw == picture.width && ph == picture.height) picture else Bitmap.createScaledBitmap(picture, pw, ph, true)
                    val source = ScanSource(pixels(shrunk), pw, ph)
                    if (shrunk !== picture) shrunk.recycle()
                    Read(picture, source, render(source, md, dk, sp), md)
                } catch (e: Throwable) {
                    // (out of memory included: a picture too big is no reason to close the app)
                    AppLog.e(TAG, "the picture couldn't be read", e)
                    null
                }
            }
            if (stage != Stage.READING) return@launch
            if (read == null) {
                forget()
                stage = Stage.IDLE
                vm.message = "Oops, that picture didn't work. Try again."
                return@launch
            }
            full = read.picture
            small = read.source
            ratio = read.picture.width / read.picture.height.toFloat()
            preview = read.preview
            shownMode = read.mode
            stage = Stage.PREVIEW
        }
    }

    /**
     * M9: a flip book's pages at [uris] read and cleaned, one after another, added to [paper] (the
     * pages screen says which is being cleaned); then the pages shown. A page that doesn't work
     * leaves the others.
     */
    private fun readPages(uris: List<Uri>) {
        stage = Stage.READING
        val sw = screenWidth
        val sh = screenHeight
        scope.launch {
            paper.add(uris, sw, sh, ::decode)
            if (stage != Stage.READING) return@launch
            if (paper.pages.isEmpty()) {
                paper.clear()
                stage = Stage.IDLE
                vm.message = "Oops, those pages didn't work. Try again."
                return@launch
            }
            stage = Stage.PAGES
        }
    }

    /**
     * M9: "Make my flip book": the first page opens as a new drawing (as "Use it" opens a scan);
     * the other pages are made its frames, and it a flip book, before it shows ([finishSetup]).
     */
    fun makeFlipBook() {
        if (stage != Stage.PAGES || paper.pages.isEmpty()) return
        if (vm.opening || vm.session != null) return
        stage = Stage.MAKING
        val files = paper.pages.map { it.file }
        flipFiles = files
        setupPending = true
        vm.newFromPicture(Uri.fromFile(files.first()))
        scope.launch {
            val opened = withTimeoutOrNull(OPEN_WAIT_MS) { snapshotFlow { vm.screen }.first { it == Screen.CANVAS } }
            if (opened == null) {
                // (ProCraft said why, if it could)
                AppLog.i(TAG, "the flip book from paper didn't open")
                flipFiles = null
                setupPending = false
                stage = Stage.PAGES
                return@launch
            }
            stage = Stage.IDLE
        }
    }

    /** A picture read: at full size, the preview's picture, and the preview (made as [mode] makes it). */
    private class Read(val picture: Bitmap, val source: ScanSource, val preview: ImageBitmap, val mode: ScanMode)

    fun changeDarker(v: Float) {
        darker = v.coerceIn(0f, 1f)
    }

    fun changeSpecks(v: Float) {
        specks = v.coerceIn(0f, 1f)
    }

    /** M5: "Just my lines" or "Keep my colors" chosen on the preview. */
    fun changeMode(m: ScanMode) {
        if (stage != Stage.PREVIEW) return
        mode = m
    }

    /**
     * While the preview shows: it follows the choice and the sliders, worked out again (off the
     * main thread) as they change, as often as it can be.
     */
    internal suspend fun followSliders() {
        snapshotFlow { Triple(mode, darker, specks) }.conflate().collect { (md, dk, sp) ->
            val source = small ?: return@collect
            val shown = withContext(Dispatchers.Default) { runCatching { render(source, md, dk, sp) }.getOrNull() }
            if (shown != null && stage == Stage.PREVIEW && small === source) {
                preview = shown
                shownMode = md
            }
        }
    }

    private fun render(source: ScanSource, md: ScanMode, dk: Float, sp: Float): ImageBitmap =
        Bitmap.createBitmap(source.argb(md, dk, sp), source.width, source.height, Bitmap.Config.ARGB_8888).asImageBitmap()

    // ---- into a coloring picture ----

    /**
     * "Use it": the lines (or, with Keep my colors, the colours) worked out at full size and fitted
     * into a picture the canvas's size (lying down or standing up as the scan does), which opens as
     * a new drawing; its layers are made before it shows ([finishSetup]).
     */
    fun use() {
        if (stage != Stage.PREVIEW) return
        val picture = full ?: return
        if (vm.opening || vm.session != null) return
        stage = Stage.MAKING
        val dk = darker
        val sp = specks
        val md = mode
        scope.launch {
            val file = withContext(Dispatchers.Default) {
                try {
                    canvasPicture(picture, md, dk, sp)
                } catch (e: Throwable) {
                    AppLog.e(TAG, "the coloring picture couldn't be made", e)
                    null
                }
            }
            if (file == null) {
                stage = Stage.PREVIEW
                vm.message = "Oops, that didn't work. Try again."
                return@launch
            }
            setupMode = md // M5
            setupPending = true
            vm.newFromPicture(Uri.fromFile(file))
            val opened = withTimeoutOrNull(OPEN_WAIT_MS) { snapshotFlow { vm.screen }.first { it == Screen.CANVAS } }
            withContext(Dispatchers.IO) { file.delete() }
            if (opened == null) {
                // (ProCraft said why, if it could)
                AppLog.i(TAG, "the scanned picture didn't open")
                setupPending = false
                stage = Stage.PREVIEW
                return@launch
            }
            forget()
            stage = Stage.IDLE
        }
    }

    /** The lines (or colours, as [md] says) of [picture] at full size, fitted into a transparent picture the canvas's size, as a PNG file in the cache. */
    private fun canvasPicture(picture: Bitmap, md: ScanMode, dk: Float, sp: Float): File {
        val colors = ScanSource(pixels(picture), picture.width, picture.height).argb(md, dk, sp)
        val lines = Bitmap.createBitmap(colors, picture.width, picture.height, Bitmap.Config.ARGB_8888)
        val (cw, ch) = PaperToLines.canvasFor(picture.width, picture.height, screenWidth, screenHeight)
        val at = PaperToLines.fit(lines.width, lines.height, cw, ch)
        val canvas = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(canvas).drawBitmap(lines, null, RectF(at.left, at.top, at.left + at.width, at.top + at.height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        lines.recycle()
        val dir = File(app.cacheDir, "kid-scan").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "scan-${System.nanoTime()}.png")
        file.outputStream().use { canvas.compress(Bitmap.CompressFormat.PNG, 100, it) }
        canvas.recycle()
        return file
    }

    /**
     * The new drawing's one layer (the scan) made into what was chosen ([ScanSetup.run]): with Just
     * my lines, Outline, the reference layer, locked, with Background and Color made below it,
     * Color current; with Keep my colors (M5), the locked bottom layer of a plain drawing, a blank
     * layer above it current. Called before the drawing screen shows (its canvas not made yet), so
     * none of it is an undo step.
     */
    fun finishSetup() {
        if (!setupPending) return
        flipFiles?.let { // M9: a flip book from paper
            finishFlipBook(it)
            return
        }
        setupPending = false
        val s = vm.session ?: return
        val md = setupMode
        try {
            val made = ScanSetup.run(md, SessionSteps(s)) { AppLog.i(TAG, it) }
            if (!made) AppLog.i(TAG, "a scanned picture had ${s.layers().size} layers: left as it is")
            // M5: a plain drawing starts with the default brush in black, as "New drawing" does
            if (made && md == ScanMode.COLORS) freshDrawing = true
        } catch (e: Exception) {
            AppLog.e(TAG, "making a drawing of the scan failed", e)
            vm.message = if (md == ScanMode.LINES) "Oops, the coloring picture didn't work. Try again." else "Oops, that didn't work. Try again."
        } finally {
            vm.refresh()
        }
        if (vm.canUndo) AppLog.i(TAG, "making the scanned picture left undo steps")
    }

    /**
     * M9: the new drawing (the first page) made a flip book of [files] ([PaperFlipSetup]): each
     * other page a frame above it, in order, Animation Assist on, the first frame current. Its
     * canvas isn't made yet (the drawing screen waits, [ScanGate]), so none of it is an undo step;
     * the pages' pictures are read off the main thread meanwhile. The pages are let go of after.
     */
    private fun finishFlipBook(files: List<File>) {
        if (flipSetupRunning) return
        val s = vm.session
        if (s == null) {
            flipFiles = null
            paper.clear()
            setupPending = false
            return
        }
        flipSetupRunning = true
        scope.launch {
            var made: PaperFlipSetup.Made? = null
            try {
                made = PaperFlipSetup.run(files.size, SessionFrames(vm, s, files))
                if (made == null) {
                    AppLog.i(TAG, "a flip book from paper had ${s.layers().size} layers: left as it is")
                } else {
                    // it starts with the default brush in black, as a new flip book does
                    freshDrawing = true
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "making the flip book from paper failed", e)
                vm.message = "Oops, the flip book didn't work. Try again."
            } finally {
                vm.refresh()
                flipFiles = null
                paper.clear()
                flipSetupRunning = false
                setupPending = false
            }
            made?.let { PaperFlipBook.madeNote(it.frames, files.size) }?.let { vm.message = it }
            if (vm.canUndo) AppLog.i(TAG, "making the flip book from paper left undo steps")
        }
    }

    /** M5: whether the drawing just opened is a plain drawing made from a scan (asked once, as it opens: see KidEngine.canvasOpened). */
    fun takeFreshDrawing(): Boolean = freshDrawing.also { freshDrawing = false }

    /** The engine's session's layer calls, for [ScanSetup]. */
    private class SessionSteps(private val s: CanvasSession) : LayerSteps {
        override fun ids(): List<ULong> = s.layers().map { it.id }

        override fun select(id: ULong) {
            s.selectLayer(id)
        }

        override fun add(): ULong = s.addLayer()

        override fun move(id: ULong, index: UInt): Boolean = s.moveLayer(id, index)

        override fun rename(id: ULong, name: String) {
            s.renameLayer(id, name)
        }

        override fun reference(id: ULong, on: Boolean) {
            s.setLayerReference(id, on)
        }

        override fun lock(id: ULong, on: Boolean) {
            s.setLayerLocked(id, on)
        }
    }

    // ---- pictures ----

    /** The picture at [uri], upright, at most [PaperToLines.MOST_SIDE] on its long side; null if it can't be read. */
    private fun decode(uri: Uri): Bitmap? {
        val resolver = app.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        // halved while still at least the size wanted, then scaled down the rest of the way
        var sample = 1
        while (max(w, h) / (sample * 2) >= PaperToLines.MOST_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val turn = runCatching { resolver.openInputStream(uri)?.use { quarterTurns(ExifInterface(it)) } ?: 0 }.getOrDefault(0)
        val (tw, th) = PaperToLines.sizeWithin(decoded.width, decoded.height, PaperToLines.MOST_SIDE)
        if (turn == 0 && tw == decoded.width && th == decoded.height) return decoded
        val m = Matrix().apply {
            postScale(tw / decoded.width.toFloat(), th / decoded.height.toFloat())
            postRotate(90f * turn)
        }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also { if (it !== decoded) decoded.recycle() }
    }

    /** The quarter turns clockwise a photo's EXIF says it shows turned by. */
    private fun quarterTurns(exif: ExifInterface): Int = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 1
        ExifInterface.ORIENTATION_ROTATE_180 -> 2
        ExifInterface.ORIENTATION_ROTATE_270 -> 3
        else -> 0
    }

    private fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    companion object {
        private const val TAG = "kid-scan"
        private const val PHOTO_FILE = "kid-scan-camera.jpg"

        /** How long the scanner is waited for (Play services fetches it the first time). */
        private const val SCANNER_WAIT_MS = 90_000L

        /** How long the new picture is waited for, to open. */
        private const val OPEN_WAIT_MS = 20_000L
    }
}
