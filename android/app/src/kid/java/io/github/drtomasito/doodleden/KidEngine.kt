package io.github.drtomasito.doodleden

import android.util.Log
import android.content.Context
import android.net.Uri
import android.view.SurfaceHolder
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasSurfaceView
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.BrushInfo
import io.github.artcraftandroid.procraft.core.BrushSetInfo
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.GesturePurpose // P5
import io.github.artcraftandroid.procraft.core.ToolKind
import io.github.artcraftandroid.procraft.gallery.Artwork
import io.github.artcraftandroid.procraft.ui.CanvasSpace
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The one doorway from the kid screens to the full app's model and engine: every call the kid
 * screens make goes through here, so a change upstream changes this file only. Its own state (a
 * message to show, saving under way, the recent colours) is Compose state, read by the screens.
 */
class KidEngine(private val vm: CanvasViewModel, context: Context) {
    private val app: Context = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope get() = vm.viewModelScope

    /** M2: smart coloring (coloring pictures, their layer buttons, Fill, Stay inside). */
    val coloring = KidColoring(vm, this, app)

    val flip = KidFlipEngine(vm, app) // flip book: its frames, playing and movies (KidFlipEngine.kt)

    val scan = KidScan(vm, app) // M4: scan a paper drawing into a coloring picture (KidScan.kt)

    val history = KidHistory(vm, this) // M6: the history strip's pictures, and going back to one (KidHistory.kt)
    internal val lapse = KidLapse(vm) // P3 (B38): no time-lapse in a drawing with a private layer (KidLapse.kt)
    internal val brushLooks = KidBrushLooks(vm) { brushes } // P3 (B11): the tray's brushes as real strokes (KidBrushLooks.kt)

    val comic = KidComic(vm, this, app) // M11: comic pages, their panels and speech bubbles (KidComic.kt)
    val character = KidCharacter(vm, this, app) // M12: Character mode, a character drawn in parts (KidCharacter.kt)
    val puppets = KidPuppet(vm, this, app) // A2: Make it move!, the Stage, the puppets kept (KidPuppet.kt)

    /** The app's name as the tablet shows it (given at build time). */
    val appLabel: String = runCatching { app.applicationInfo.loadLabel(app.packageManager).toString() }.getOrDefault(PhotoNames.FALLBACK_FOLDER)

    /** P5: the grown-ups' settings (KidSettings.kt); Draw with a finger is ProCraft's own "Painting with a finger" switch. */
    internal val settings = KidSettings(app) { on ->
        if (vm.gestures.isOn(GesturePurpose.GENERAL, "FINGER_PAINT") != on) vm.gestures.set(GesturePurpose.GENERAL, "FINGER_PAINT", on)
    }

    /** The kid settings of the pen and the fingers, once (see [KidDefaults]); P5: then the grown-ups' finger setting. */
    fun applyKidDefaults() {
        KidDefaults.applyOnce(app, vm)
        settings.applyFinger() // P5
    }

    // ---- where the app is ----

    /** A drawing is open (else the home screen shows). */
    val onCanvas: Boolean get() = vm.screen == Screen.CANVAS

    /** A drawing is being opened or made. */
    val opening: Boolean get() = vm.opening

    /**
     * The drawing view, on the engine's canvas. Its window's size told to the engine (the view's
     * own callback, added first, runs first), the canvas is fitted again into the free area when
     * that size changes (opened, the tablet turned).
     */
    fun canvasView(context: Context): View = CanvasSurfaceView(context, vm).also { view ->
        view.setOnTouchListener(coloring.snipTouch) // M14: while Snip is at work the pen snips instead of drawing
        view.holder.addCallback(object : SurfaceHolder.Callback {
            private var width = 0
            private var height = 0

            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width == this.width && height == this.height) {
                    keepClear()
                    return
                }
                this.width = width
                this.height = height
                refit(animated = false)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        })
    }

    // ---- where the canvas fits ----

    private var fitInsets: FitInsets? = null

    /**
     * Fitting the canvas keeps clear of [insets] (window pixels) from now on. The engine's own
     * setting (Fit Canvas Inside Interface) puts its values back as a drawing opens and as the
     * app comes back, so they are told again then (see [keepClear]).
     */
    fun fitInside(insets: FitInsets) {
        fitInsets = insets
        keepClear()
    }

    /** The engine told again what fitting keeps clear of (cheap: nothing moves). */
    fun keepClear() {
        val i = fitInsets ?: return
        runCatching { vm.session?.setFitInsets(i.left, i.top, i.right, i.bottom) }
    }

    /** P4 (B10): the drawing last fitted, and the display's way up then (`Surface.ROTATION_*`). */
    private var fittedTurn: Pair<CanvasSession, Int>? = null

    /**
     * The whole canvas fitted into the free area again: settling into place if [animated], else at once.
     * P4 (B10): with the display's way up now ([rotation]), a turn of the tablet since the last fit
     * of this drawing is undone first, so the picture turns with the screen and stays upright to
     * the child (a turn he made himself with two fingers is kept).
     */
    fun refit(animated: Boolean, rotation: Int? = null) {
        val s = vm.session ?: return
        keepClear()
        if (rotation != null) { // P4
            val was = fittedTurn?.takeIf { it.first === s }?.second
            if (was != null && was != rotation) runCatching { s.followScreenTurn(0f, 0f, KidFit.turnUndone(was, rotation)) }
            fittedTurn = s to rotation
        }
        if (animated) {
            vm.settleToFit()
        } else {
            runCatching { s.fitView() }
            vm.refreshView()
        }
    }

    // ---- the home screen ----

    /** The drawings, newest first (polish 2: one being dropped as untouched never shows). */
    val drawings: List<Artwork> get() = vm.artworks.filter { it.dir.name !in dropped }.sortedByDescending { it.modified }

    /** Changes as drawings are saved, so their pictures are read again. */
    val galleryVersion: Int get() = vm.galleryVersion

    fun refreshGallery() = vm.refreshGallery()

    /** The window's size in pixels, as the home screen sees it (the engine's opening view uses it). */
    fun windowSize(width: Int, height: Int) {
        if (width > 1 && height > 1) vm.windowPx = IntSize(width, height)
    }

    /** A new drawing [width] × [height] pixels, opened, with the default brush. */
    fun newDrawing(width: Int, height: Int) {
        if (vm.opening || vm.session != null) return
        wantDefaultBrush = true
        leavingAsked = false
        madeNew = true // polish 2 (B14)
        vm.newArtwork(width.coerceAtLeast(1), height.coerceAtLeast(1))
        // polish 2 (B14): one that didn't open leaves nothing waiting (a scan opened next is no new one)
        scope.launch {
            snapshotFlow { vm.opening }.first { !it }
            if (vm.session == null) madeNew = false
        }
    }

    fun open(a: Artwork) {
        leavingAsked = false
        madeNew = false // polish 2 (B14)
        vm.openArtwork(a)
    }

    /** A drawing whose opening closed the app last time, while asked about. */
    val crashedDrawing: Artwork? get() = vm.openingEndedApp?.artwork

    fun openCrashedAnyway() {
        val o = vm.openingEndedApp ?: return
        vm.openingEndedApp = null
        leavingAsked = false
        madeNew = false // polish 2 (B14)
        vm.openArtwork(o.artwork, anyway = true, then = o.then)
    }

    fun dontOpenCrashed() {
        vm.openingEndedApp = null
    }

    fun duplicate(a: Artwork) = vm.duplicateArtwork(a)

    /** [a] deleted (its copy in Photos stays there, for the family's backup). */
    fun delete(a: Artwork) {
        prefs.edit().remove(photoKey(a.dir.name)).apply()
        flip.forget(a.dir.name) // flip book: its gallery badge goes with it
        comic.forget(a.dir.name) // M11: and a comic's
        character.forget(a.dir.name) // M12: its badge and skeleton too
        puppets.forget(a.dir.name) // A2: and its puppet
        vm.deleteArtwork(a)
    }

    // ---- the drawing screen ----

    val canUndo: Boolean get() = vm.canUndo
    val canRedo: Boolean get() = vm.canRedo

    fun undo() {
        if (character.undo()) return history.poke() // M12: in a character a part switch goes back with its stroke
        if (!comic.undo()) coloring.undo() // M2: in a coloring picture a layer switch goes back with its stroke; M11: a comic's bubble in one tap
        history.poke() // M6: the strip follows at once
    }

    fun redo() {
        if (character.redo()) return history.poke() // M12
        if (!comic.redo()) coloring.redo() // M2; M11
        history.poke() // M6
    }

    val erasing: Boolean get() = vm.tool == ToolKind.ERASE

    fun erase() {
        coloring.leaveFill() // M2
        if (vm.tool != ToolKind.ERASE) vm.select(ToolKind.ERASE)
    }

    /**
     * The eraser made the kid one (see [KidBrushes.ERASER]): the Eraser button and the pen's side
     * button both erase with the engine's eraser brush. Chosen with its starting size (about a
     * fingertip) unless it is in use already, when the size the kid left it at stays. Then back
     * to the tool there was.
     */
    private fun setUpEraser() {
        val s = vm.session ?: return
        val info = eraserBrush ?: return
        val was = vm.tool
        if (was != ToolKind.ERASE) vm.select(ToolKind.ERASE)
        val now = vm.currentBrush
        if (now == null || now.set != info.set || now.index != info.index) {
            vm.chooseBrush(info)
            runCatching { sizeTo(s, KidBrushes.ERASER_SHARE) }
        }
        // full strength (the kid has no opacity slider)
        vm.changeOpacity(1f)
        if (was != ToolKind.ERASE) vm.select(was)
    }

    /**
     * The current tool's brush made [share] of the canvas's longer side wide (the width the
     * engine gives it at a full press), through its size slider (the nearest it can get).
     */
    private fun sizeTo(s: CanvasSession, share: Float) {
        val canvas = s.info()
        val target = maxOf(canvas.width, canvas.height).toFloat() * share
        val slider = KidBrushes.sliderFor(target) { v ->
            s.setBrushSize(v)
            s.info().brushDiameter
        }
        vm.changeSize(slider)
    }

    // polish: each brush starts at its own width once; his own size wins from then on (StartSizes.kt)
    private val startSizes = StartSizes(prefs.getStringSet(START_SIZES, null)?.toSet() ?: emptySet())

    private fun settleSize(id: String) {
        if (startSizes.settle(id)) prefs.edit().putStringSet(START_SIZES, startSizes.ids).apply()
    }

    /**
     * [brush], painting now, made its starting width if it never had it (and he never sized it).
     * ProCraft keeps each brush's size itself, for every drawing and between runs of the app.
     */
    private fun startWidth(brush: KidBrush) {
        if (!startSizes.wants(brush.id) || vm.tool != ToolKind.PAINT) return
        val share = KidBrushes.startShare(brush.id) ?: return
        val s = vm.session ?: return
        if (runCatching { sizeTo(s, share) }.isSuccess) settleSize(brush.id)
    }

    /** The brush size, 0..1 of the brush's own range. */
    val size: Float get() = vm.size.coerceIn(0f, 1f)

    fun changeSize(value: Float) {
        vm.changeSize(value.coerceIn(0f, 1f))
        currentBrushId?.let(::settleSize) // polish: his size for this brush wins from now on
    }

    /** How wide the brush paints on the screen now, in pixels (0 if not known). */
    fun brushWidthOnScreen(): Float = runCatching { vm.brushScreenDiameter() }.getOrDefault(0f)

    private var resolvedFrom: List<BrushSetInfo>? = null
    private var resolved: List<Pair<KidBrush, BrushInfo?>> = emptyList()
    private var resolvedEraser: BrushInfo? = null

    private fun resolveAll() {
        val sets = vm.brushSets
        if (sets === resolvedFrom) return
        val library = sets.map { set -> set.name to set.brushes.map { it.name } }
        fun find(kb: KidBrush) = KidBrushes.resolve(kb, library)?.let { (si, bi) -> sets.getOrNull(si)?.brushes?.getOrNull(bi) }
        resolved = KidBrushes.ALL.map { kb -> kb to find(kb) }
        resolvedEraser = find(KidBrushes.ERASER)
        resolvedFrom = sets
    }

    /** Every painting brush (the rail's, then the "More" tray's), each with the library's brush behind it (none if it can't be found). */
    val brushes: List<Pair<KidBrush, BrushInfo?>>
        get() {
            resolveAll()
            return resolved
        }

    /** The rail's brush buttons. */
    val railBrushes: List<Pair<KidBrush, BrushInfo?>> get() = brushes.filter { (kb, _) -> !KidBrushes.inTray(kb.id) }

    /** The "More" tray's brushes. */
    val trayBrushes: List<Pair<KidBrush, BrushInfo?>> get() = brushes.filter { (kb, _) -> KidBrushes.inTray(kb.id) }

    private val eraserBrush: BrushInfo?
        get() {
            resolveAll()
            return resolvedEraser
        }

    /** The brush button painting now: none while erasing, or with a brush of none of the buttons. */
    val currentBrushId: String?
        get() {
            if (vm.tool != ToolKind.PAINT) return null
            if (coloring.filling) return null // M2: Fill is the tool
            val now = vm.currentBrush ?: return null
            return brushes.firstOrNull { (_, b) -> b != null && b.set == now.set && b.index == now.index }?.first?.id
        }

    /** The brush last chosen to paint with (kept while erasing): the "More" button shows it if it is one of the tray's. */
    var paintBrushId by mutableStateOf<String?>(null)
        private set

    /** Paints with [brush]'s library brush. */
    fun chooseBrush(brush: KidBrush) {
        val info = brushes.firstOrNull { it.first.id == brush.id }?.second
        coloring.leaveFill() // M2
        if (vm.tool != ToolKind.PAINT) vm.select(ToolKind.PAINT)
        if (info != null) {
            vm.chooseBrush(info)
            paintBrushId = brush.id
            startWidth(brush) // polish
        }
    }

    // ---- colour ----

    private val recent = RecentColors(RecentColors.decode(prefs.getString(RECENT_COLORS, null)))

    /** The colours used last, newest first (0xRRGGBB, sRGB). */
    var recentColors by mutableStateOf(recent.colors)
        private set

    /** The paint colour, as sRGB 0xRRGGBB. */
    val color: Int get() = canvasToSrgb(vm.colorRgb())

    /** The colour the swatches show as chosen: none while erasing (see [chosenSwatch]). */
    val swatchColor: Int? get() = chosenSwatch(erasing, color)

    /** Paints in [srgb] (0xRRGGBB), the paint tool chosen if the eraser was; it goes first in the recent colours. */
    fun chooseColor(srgb: Int) {
        if (coloring.keepFixedColor(srgb)) return // M8: the Sketch layer keeps its light blue
        if (vm.tool != ToolKind.PAINT) vm.select(ToolKind.PAINT)
        vm.setRgb(srgbToCanvas(srgb and 0xFFFFFF))
        recentColors = recent.add(srgb)
        prefs.edit().putString(RECENT_COLORS, recent.encode()).apply()
    }

    /** M8: paints in [srgb] (0xRRGGBB), the paint tool chosen if the eraser was, without it going into the recent colours. */
    internal fun paintIn(srgb: Int) {
        if (vm.tool != ToolKind.PAINT) vm.select(ToolKind.PAINT)
        vm.setRgb(srgbToCanvas(srgb and 0xFFFFFF))
    }

    /** An sRGB colour as the open canvas's numbers (Display P3 for the engine's new drawings). */
    private fun srgbToCanvas(rgb: Int): Int {
        if (!CanvasSpace.p3) return rgb
        val c = Color(rgb or OPAQUE).convert(ColorSpaces.DisplayP3)
        return pack(c.red, c.green, c.blue)
    }

    /** The open canvas's colour numbers as sRGB. */
    private fun canvasToSrgb(rgb: Int): Int {
        if (!CanvasSpace.p3) return rgb and 0xFFFFFF
        val c = Color(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f, 1f, ColorSpaces.DisplayP3)
            .convert(ColorSpaces.Srgb)
        return pack(c.red, c.green, c.blue)
    }

    private fun pack(r: Float, g: Float, b: Float): Int {
        fun ch(v: Float) = (v * 255f).roundToInt().coerceIn(0, 255)
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    // ---- messages and questions ----

    private var notice by mutableStateOf<String?>(null)

    /** A short message to show: the kid screens' own, else the engine's. */
    val message: String? get() = notice ?: vm.message

    fun clearMessage() {
        if (notice != null) notice = null else vm.message = null
    }

    /** The drawing couldn't be saved as it was left (the storage full, say): asked to stay or leave. */
    val cantSaveToLeave: Boolean get() = vm.leaveUnsaved != null

    fun stayUnsaved() {
        leavingAsked = false
        vm.stayUnsaved()
    }

    fun leaveWithoutSaving() = vm.leaveWithoutSaving()

    // ---- saving to Photos, and leaving ----

    /** A picture is being written for Photos. */
    var savingPhoto by mutableStateOf(false)
        private set

    private var leavingAsked by mutableStateOf(false)

    /**
     * The drawing is being left: its copy for Photos written, then the drawing saved, until the
     * home screen shows (or the drawing can't be saved, and that is asked).
     */
    val leaving: Boolean get() = leavingAsked && vm.screen == Screen.CANVAS && vm.leaveUnsaved == null

    /** Save a copy to Photos as a drawing is left, if it changed. */
    var autoCopyOnLeave = true

    private var wantDefaultBrush = false
    private var drewSinceOpen = false
    private var copiedRevision: ULong? = null

    // (the engine's count of edits, which changes with every step; its info's "revision" stayed the
    // same through strokes on the tablet, so a drawing left soon after a stroke got no copy: B32)
    private fun revision(): ULong? = edits()

    // polish 2 (B14): a new drawing left untouched isn't kept (UntouchedNew.kt)
    private var madeNew = false
    private var openedNew = false
    private var editsAtOpen: ULong? = null
    private var dropped by mutableStateOf(emptySet<String>())

    private fun edits(): ULong? = runCatching { vm.session?.edits() }.getOrNull()

    /**
     * The drawing screen shows a drawing just opened: what it starts with. The kid eraser is set
     * up; a new drawing starts with the default brush (the marker) in black.
     */
    fun canvasOpened() {
        flip.opened() // flip book: a new one turns Animation Assist on first
        leavingAsked = false
        drewSinceOpen = false
        copiedRevision = revision()
        runCatching { setUpEraser() }
        if (scan.takeFreshDrawing()) wantDefaultBrush = true // M5: a scan kept in its colours starts as a new drawing does
        if (wantDefaultBrush) {
            wantDefaultBrush = false
            chooseBrush(KidBrushes.DEFAULT)
            vm.setRgb(srgbToCanvas(KidPalette.first().first))
        } else {
            paintBrushId = currentBrushId
            KidBrushes.byId(paintBrushId)?.let(::startWidth) // polish: a brush painting as it opens starts at its width too
        }
        // polish 2 (B14)
        openedNew = madeNew
        madeNew = false
        editsAtOpen = edits()
    }

    /** Something was drawn (undo became possible) since the drawing opened. */
    fun drew() {
        drewSinceOpen = true
    }

    /** The open drawing as a PNG file in the cache, or null. */
    private suspend fun exportPng(): File? {
        val s = vm.session ?: return null
        val noSketch = coloring.photoLeavesOutSketch // M8: the Sketch layer's guide lines left out
        return withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, "kid-photos").apply { mkdirs() }
            val file = File(dir, "drawing-${System.nanoTime()}.png")
            runCatching {
                if (!noSketch || !SketchPhoto.write(s, file)) s.exportPng(file.path) // M8
                file
            }.getOrNull()?.takeIf { it.isFile && it.length() > 0 }.also { if (it == null) file.delete() }
        }
    }

    /**
     * [png] put in Photos as the copy of the drawing in folder [key], the copy before it taken out
     * (one copy per drawing, the newest). The file goes either way. Off the main thread.
     */
    private fun putInPhotos(png: File, key: String): Boolean {
        try {
            if (!KidPhotos.supported) return false
            val now = System.currentTimeMillis()
            val uri = KidPhotos.insertPng(app, png, PhotoNames.fileName(now, TimeZone.getDefault()), PhotoNames.relativePath(appLabel), now) ?: return false
            val old = prefs.getString(photoKey(key), null)
            prefs.edit().putString(photoKey(key), uri.toString()).apply()
            if (old != null && old != uri.toString()) KidPhotos.delete(app, Uri.parse(old))
            return true
        } finally {
            png.delete()
        }
    }

    /** Save to Photos: the drawing as it is now, said when done. */
    fun saveToPhotos() {
        if (savingPhoto || leaving) return
        if (!KidPhotos.supported) {
            notice = "Saving to Photos doesn't work on this tablet."
            return
        }
        val key = vm.artworkFolder()?.name ?: return
        savingPhoto = true
        scope.launch {
            val rev = revision()
            val png = exportPng()
            val saved = png != null && withContext(Dispatchers.IO) { runCatching { putInPhotos(png, key) }.getOrDefault(false) }
            savingPhoto = false
            if (saved) copiedRevision = rev
            notice = if (saved) "Saved to Photos!" else "Oops, that didn't save. Try again."
        }
    }

    /** Home: the drawing saved and closed; a changed one copied to Photos first (in place of its last copy). */
    fun goHome() {
        if (!flip.readyToLeave()) return // flip book: playing stops; not while its movie is saved
        if (leaving || savingPhoto) return
        val key = vm.artworkFolder()?.name
        // (drawn on: also told by the engine's count of edits, as "undo became possible" isn't seen
        // when Undo was still lit from the drawing before; B32)
        val drewOnIt = drewSinceOpen || edits() != editsAtOpen
        val changed = drewOnIt && revision() != copiedRevision
        Log.i("kid-photos", "leaving a drawing: drawn on $drewOnIt (seen $drewSinceOpen), a copy for Photos ${if (changed && autoCopyOnLeave) "wanted" else "not wanted"}")
        // (strokes held off from here until the home screen shows)
        leavingAsked = true
        // polish 2 (B14): a new one with nothing drawn on it is closed, then taken away
        val folder = vm.artworkFolder()
        if (folder != null && UntouchedNew.dropOnLeave(openedNew, drewSinceOpen, vm.canUndo, vm.canRedo, editsAtOpen, edits())) {
            dropped = dropped + folder.name
            vm.closeArtwork { delete(Artwork(folder, "", 0, 0, 0L)) }
            return
        }
        if (!autoCopyOnLeave || !KidPhotos.supported || key == null || !changed) {
            vm.closeArtwork()
            return
        }
        scope.launch {
            val png = exportPng()
            vm.closeArtwork()
            val put = png != null && withContext(Dispatchers.IO) { runCatching { putInPhotos(png, key) }.getOrDefault(false) }
            Log.i("kid-photos", "the copy for Photos on leaving: ${if (put) "saved" else if (png == null) "the picture wasn't made" else "not saved"}")
        }
    }

    private fun photoKey(folder: String) = PHOTO_PREFIX + folder

    companion object {
        private const val PREFS = "kid"
        private const val RECENT_COLORS = "recent_colors"
        private const val PHOTO_PREFIX = "photo_"
        private const val START_SIZES = "start_sizes_v1" // polish: the brushes whose width is settled
        private const val OPAQUE = 0xFF000000.toInt()
    }
}
