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
 * How the picture starts with nothing to undo: the lines (fitted into a picture the canvas's size)
 * become a new drawing of their own, as ProCraft's "new from a picture" makes one; Background and
 * Color are made below them before the drawing screen shows ([ScanGate] waits for [finishSetup]),
 * when no change is an undo step yet (as with a new coloring picture, see [KidColoring]).
 */
class KidScan internal constructor(private val vm: CanvasViewModel, context: Context) {
    private val app: Context = context.applicationContext
    private val scope get() = vm.viewModelScope

    /** Where scanning is. */
    enum class Stage {
        /** Nothing under way. */
        IDLE,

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

    /** A new coloring picture from a scan asked for: its layers are made once its session is there, before it shows. */
    var setupPending by mutableStateOf(false)
        private set

    /** The last picture came from the camera app (Try again opens it again), not the scanner. */
    private var fromCamera = false

    /** The screen's size as scanning started, for the canvas's. */
    private var screenWidth = 1
    private var screenHeight = 1

    /** The scan at up to [PaperToLines.MOST_SIDE] on its long side, and the preview's darkness. */
    private var full: Bitmap? = null
    private var small: PaperDarkness? = null

    // ---- starting ----

    /** "Scan a drawing": the scanner opened, for a canvas the size of the screen [width] × [height]. */
    fun start(width: Int, height: Int) {
        if (stage != Stage.IDLE || vm.opening || vm.session != null) return
        screenWidth = width.coerceAtLeast(1)
        screenHeight = height.coerceAtLeast(1)
        darker = PaperToLines.DEFAULT_DARKER
        specks = PaperToLines.DEFAULT_SPECKS
        fromCamera = false
        stage = Stage.STARTING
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
            .setPageLimit(1)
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
            stage = Stage.IDLE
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
        if (stage != Stage.CANT_SCAN && stage != Stage.PREVIEW && stage != Stage.IDLE) return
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
        stage = Stage.IDLE
        vm.message = "There's no camera app to take a photo with."
    }

    /** The camera app closed: [taken] or not. */
    internal fun photographed(taken: Boolean) {
        if (stage != Stage.PHOTOGRAPHING) return
        if (!taken) {
            stage = Stage.IDLE
            return
        }
        read(photoUri())
    }

    /** "Not now": back to the home screen. */
    fun cancel() {
        if (stage == Stage.MAKING || stage == Stage.READING) return
        forget()
        stage = Stage.IDLE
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
        scope.launch {
            val read = withContext(Dispatchers.Default) {
                try {
                    val picture = decode(uri) ?: return@withContext null
                    val (pw, ph) = PaperToLines.sizeWithin(picture.width, picture.height, PaperToLines.PREVIEW_SIDE)
                    val shrunk = if (pw == picture.width && ph == picture.height) picture else Bitmap.createScaledBitmap(picture, pw, ph, true)
                    val d = PaperToLines.darkness(pixels(shrunk), pw, ph)
                    Read(picture, d, render(d, dk, sp))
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
            small = read.darkness
            ratio = read.picture.width / read.picture.height.toFloat()
            preview = read.preview
            stage = Stage.PREVIEW
        }
    }

    /** A picture read: at full size, the preview's darkness, and the preview. */
    private class Read(val picture: Bitmap, val darkness: PaperDarkness, val preview: ImageBitmap)

    fun changeDarker(v: Float) {
        darker = v.coerceIn(0f, 1f)
    }

    fun changeSpecks(v: Float) {
        specks = v.coerceIn(0f, 1f)
    }

    /** While the preview shows: it follows the sliders, worked out again (off the main thread) as they move, as often as it can be. */
    internal suspend fun followSliders() {
        snapshotFlow { darker to specks }.conflate().collect { (dk, sp) ->
            val d = small ?: return@collect
            val shown = withContext(Dispatchers.Default) { runCatching { render(d, dk, sp) }.getOrNull() }
            if (shown != null && stage == Stage.PREVIEW) preview = shown
        }
    }

    private fun render(d: PaperDarkness, dk: Float, sp: Float): ImageBitmap {
        val colors = PaperToLines.colors(PaperToLines.lines(d, dk, sp))
        return Bitmap.createBitmap(colors, d.width, d.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    // ---- into a coloring picture ----

    /**
     * "Use it": the lines worked out at full size and fitted into a picture the canvas's size (lying
     * down or standing up as the scan does), which opens as a new drawing; its layers are made
     * before it shows ([finishSetup]).
     */
    fun use() {
        if (stage != Stage.PREVIEW) return
        val picture = full ?: return
        if (vm.opening || vm.session != null) return
        stage = Stage.MAKING
        val dk = darker
        val sp = specks
        scope.launch {
            val file = withContext(Dispatchers.Default) {
                try {
                    canvasPicture(picture, dk, sp)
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

    /** The lines of [picture] at full size, fitted into a transparent picture the canvas's size, as a PNG file in the cache. */
    private fun canvasPicture(picture: Bitmap, dk: Float, sp: Float): File {
        val d = PaperToLines.darkness(pixels(picture), picture.width, picture.height)
        val colors = PaperToLines.colors(PaperToLines.lines(d, dk, sp))
        val lines = Bitmap.createBitmap(colors, d.width, d.height, Bitmap.Config.ARGB_8888)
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
     * The new drawing's one layer (the lines) becomes Outline, the reference layer, locked, with
     * Background and Color made below it; Color is current, so he can color at once. Called before
     * the drawing screen shows (its canvas not made yet), so none of it is an undo step.
     */
    fun finishSetup() {
        if (!setupPending) return
        setupPending = false
        val s = vm.session ?: return
        try {
            val start = s.layers()
            if (start.size != 1) {
                AppLog.i(TAG, "a scanned picture had ${start.size} layers: left as it is")
                return
            }
            val lines = start.first().id
            s.selectLayer(lines)
            val background = s.addLayer()
            if (background == 0uL) error("no room for another layer")
            val color = s.addLayer()
            if (color == 0uL) error("no room for another layer")
            // the lines to the top (from the bottom, without them: Background, Color, then the lines)
            if (!s.moveLayer(lines, 2u)) AppLog.i(TAG, "the lines didn't move to the top")
            s.renameLayer(background, ColoringLayer.BACKGROUND.label)
            s.renameLayer(color, ColoringLayer.COLOR.label)
            s.renameLayer(lines, ColoringLayer.OUTLINE.label)
            s.setLayerReference(lines, true)
            // as the Color button leaves it: the Outline locked, so his lines can't be changed by accident
            s.setLayerLocked(lines, true)
            s.selectLayer(color)
        } catch (e: Exception) {
            AppLog.e(TAG, "making a coloring picture of the scan failed", e)
            vm.message = "Oops, the coloring picture didn't work. Try again."
        } finally {
            vm.refresh()
        }
        if (vm.canUndo) AppLog.i(TAG, "making the scanned picture left undo steps")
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
