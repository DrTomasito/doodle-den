package io.github.drtomasito.doodleden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.LayerType
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import io.github.artcraftandroid.procraft.core.ToolKind
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Milestone 11, comic pages, on the engine: making a comic page (its panels' picture opened as a
 * new drawing, its layers made before it shows), its Fill and Stay inside, speech bubbles put
 * down as one undo step, and the gallery's "Comic" badge. KidEngine holds one ([KidEngine.comic]);
 * the rules themselves are in [ComicRules], [ComicPages] and [Bubbles].
 *
 * The fill: on a comic page it is measured on everything that shows (the bundled Colour tools
 * plugin's "ColorDrop fills by all layers", on while a comic page is open and off again after),
 * so a tap fills round what he drew in a panel, up to its border, rather than over it. Stay
 * inside reads the Panels layer (the reference layer), so each stroke keeps to its panel.
 *
 * A bubble is a picture the canvas's size put in above the Drawing layer and merged down into it
 * (two engine steps); Undo and Redo take the two together ([undo], [redo], [noticeSeen]).
 */
class KidComic internal constructor(private val vm: CanvasViewModel, private val engine: KidEngine, context: Context) {
    private val app: Context = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope get() = vm.viewModelScope

    /** The open drawing is a comic page (follows the layers as they change). */
    val isComic: Boolean get() = ComicRules.isComic(vm.layers.map(::facts))

    private fun facts(l: LayerInfo) = LayerFacts(
        id = l.id,
        name = l.name,
        visible = l.visible,
        locked = l.locked,
        current = l.current,
        reference = l.reference,
        plain = l.kind == LayerType.PAINT && l.parent == null,
    )

    // ---- which drawings are comic pages (for the gallery's badge) ----

    private var comicFolders by mutableStateOf(prefs.getStringSet(COMIC_FOLDERS, null)?.toSet() ?: emptySet())

    /** Whether the drawing in [folder] was a comic page when last open. */
    fun isComicFolder(folder: String): Boolean = folder in comicFolders

    private fun keepFolder(folder: String, comic: Boolean) {
        if ((folder in comicFolders) == comic) return
        comicFolders = if (comic) comicFolders + folder else comicFolders - folder
        prefs.edit().putStringSet(COMIC_FOLDERS, comicFolders).apply()
    }

    /** The drawing in [folder] is gone: its badge and its layout go with it. */
    fun forget(folder: String) {
        keepFolder(folder, false)
        prefs.edit().remove(LAYOUT_PREFIX + folder).apply()
    }

    // ---- making one ----

    /** The layout chooser shows (over the home screen). */
    var choosing by mutableStateOf(false)
        private set

    /** The page's picture is being made, until the drawing opens. */
    var making by mutableStateOf(false)
        private set

    /** A new comic page asked for: its layers are made once its session is there, before it shows. */
    var setupPending by mutableStateOf(false)
        private set

    /** The layout of the comic page being made, kept for its folder as it opens. */
    private var madeLayout: ComicLayout? = null

    /** A comic page just made: it starts with the default brush in black. */
    private var fresh = false

    /** "New comic" tapped: the layout chooser. */
    fun choose() {
        if (vm.opening || vm.session != null || making) return
        choosing = true
    }

    fun cancelChoosing() {
        choosing = false
    }

    /**
     * A layout chosen: a page the screen's size ([screenWidth] × [screenHeight] pixels, lying down
     * if [wide], else standing up) with [layout]'s panels, opened as a new drawing; its layers are
     * made before it shows ([finishSetup]).
     */
    fun start(layout: ComicLayout, wide: Boolean, screenWidth: Int, screenHeight: Int) {
        if (making || vm.opening || vm.session != null) return
        choosing = false
        making = true
        val long = max(screenWidth, screenHeight).coerceAtLeast(16)
        val short = min(screenWidth, screenHeight).coerceAtLeast(16)
        val w = if (wide) long else short
        val h = if (wide) short else long
        scope.launch {
            val file = withContext(Dispatchers.Default) {
                try {
                    pagePicture(layout, w, h)
                } catch (e: Throwable) {
                    AppLog.e(TAG, "the comic page's picture couldn't be made", e)
                    null
                }
            }
            if (file == null) {
                making = false
                vm.message = ComicRules.PAGE_FAILED
                return@launch
            }
            madeLayout = layout
            setupPending = true
            vm.newFromPicture(Uri.fromFile(file))
            val opened = withTimeoutOrNull(OPEN_WAIT_MS) { snapshotFlow { vm.screen }.first { it == Screen.CANVAS } }
            making = false
            withContext(Dispatchers.IO) { file.delete() }
            if (opened == null) {
                // (ProCraft said why, if it could)
                AppLog.i(TAG, "the comic page didn't open")
                setupPending = false
                madeLayout = null
            }
        }
    }

    /** [layout]'s panels on a page [width] × [height] as a PNG file in the cache. */
    private fun pagePicture(layout: ComicLayout, width: Int, height: Int): File {
        val argb = ComicPages.picture(layout, width, height)
        val bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
        val dir = File(app.cacheDir, "kid-comic").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "page-${System.nanoTime()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    /**
     * The new drawing's one layer (the panels) made into a comic page ([ComicSetup.run]): Panels on
     * top, the reference layer, locked; Drawing under it, current. Called before the drawing screen
     * shows (its canvas not made yet), so none of it is an undo step.
     */
    fun finishSetup() {
        if (!setupPending) return
        setupPending = false
        val s = vm.session ?: return
        try {
            val made = ComicSetup.run(SessionSteps(s))
            if (made) fresh = true else AppLog.i(TAG, "a new comic page had ${s.layers().size} layers: left as it is")
        } catch (e: Exception) {
            AppLog.e(TAG, "making the comic page failed", e)
            vm.message = ComicRules.PAGE_FAILED
        } finally {
            vm.refresh()
        }
        if (vm.canUndo) AppLog.i(TAG, "making the comic page left undo steps")
    }

    /** The engine's session's layer calls, for [ComicSetup]. */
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

    // ---- the drawing screen ----

    /**
     * A drawing opened (after the drawing screen's own start): the fill measured on everything that
     * shows on a comic page only; a comic page's folder gets its badge, Stay inside comes on, and a
     * new one starts with the default brush in black.
     */
    fun opened() {
        val comic = isComic
        fillByAll(comic)
        if (!comic) {
            fresh = false
            madeLayout = null
            return
        }
        val folder = vm.artworkFolder()?.name
        if (folder != null) {
            keepFolder(folder, true)
            madeLayout?.let { prefs.edit().putString(LAYOUT_PREFIX + folder, it.name).apply() }
        }
        madeLayout = null
        if (!engine.coloring.drawingStayInside) engine.coloring.toggleDrawingStayInside()
        if (fresh) {
            fresh = false
            engine.chooseBrush(KidBrushes.DEFAULT)
            engine.paintIn(KidPalette.first().first)
        }
    }

    /** The drawing is being left: the bubble tray and placing put away, the fill back to how it was. */
    fun closed() {
        bubbleTray = false
        placing = null
        fillByAll(false)
    }

    /**
     * The Colour tools plugin's "ColorDrop fills by all layers" switched [on] (kept as set, so
     * only changed when it must be; a comic page left with the app closed is put right as the
     * next drawing opens).
     */
    private fun fillByAll(on: Boolean) {
        if (prefs.getBoolean(FILL_BY_ALL, false) == on) return
        try {
            val plugin = vm.pluginList.firstOrNull { it.id == COLOUR_TOOLS }
            if (plugin == null) {
                AppLog.i(TAG, "fill by all layers: the Colour tools plugin isn't here")
                if (!on) prefs.edit().putBoolean(FILL_BY_ALL, false).apply()
                return
            }
            if (on) {
                if (!plugin.on) vm.setPluginOn(plugin, true)
                vm.setPluginSwitch("$COLOUR_TOOLS.colordrop", true)
            }
            vm.setPluginSwitch("$COLOUR_TOOLS.all_layers", on)
            prefs.edit().putBoolean(FILL_BY_ALL, on).apply()
            AppLog.i(TAG, "fill by all layers ${if (on) "on" else "off"}")
        } catch (e: Exception) {
            AppLog.e(TAG, "fill by all layers couldn't be switched", e)
        }
    }

    // ---- Fill ----

    /** Fill is the tool: each tap on the canvas fills. */
    val filling: Boolean get() = engine.coloring.filling

    /** The brush button in use as Fill was chosen: painting goes back to it as Fill is tapped again. */
    private var brushBeforeFill: String? = null

    /**
     * Fill tapped: each tap on the page fills the area there (round what he drew, up to the
     * panel's border) in the current colour, until a brush, the eraser or Fill again is tapped
     * (Fill again goes back to the brush in use before it).
     */
    fun fill() {
        if (!isComic) return
        if (filling) {
            val brush = KidBrushes.byId(brushBeforeFill)
            brushBeforeFill = null
            if (brush != null) engine.chooseBrush(brush) else engine.coloring.leaveFill()
            return
        }
        brushBeforeFill = engine.currentBrushId
        if (vm.tool != ToolKind.PAINT) vm.select(ToolKind.PAINT)
        vm.continueFilling()
    }

    /** The paint colour, sRGB 0xRRGGBB. */
    val paintColor: Int get() = engine.color

    // ---- speech bubbles ----

    /** The bubble tray shows (which bubble, and how big). */
    var bubbleTray by mutableStateOf(false)
        private set

    /** How big the next bubble is (kept while the app runs). */
    var bubbleSize by mutableStateOf(BubbleSize.MEDIUM)
        private set

    /** The bubble waiting to be put down (a tap or a drag on the page), or none. */
    var placing by mutableStateOf<BubbleKind?>(null)
        private set

    /** The page's size and panels while a bubble is put down. */
    private var placingPage: Pair<Int, Int>? = null
    private var placingPanels: List<ComicRect> = emptyList()

    /** A bubble is being put in: another waits. */
    private var adding = false

    fun openBubbles() {
        if (isComic) bubbleTray = true
    }

    fun closeBubbles() {
        bubbleTray = false
    }

    fun chooseSize(size: BubbleSize) {
        bubbleSize = size
    }

    /** A bubble picked from the tray: it waits to be put down. */
    fun pickBubble(kind: BubbleKind) {
        bubbleTray = false
        val page = pageSize() ?: return
        placingPage = page
        placingPanels = panelsNow(page.first, page.second)
        placing = kind
    }

    fun cancelPlacing() {
        placing = null
    }

    private fun pageSize(): Pair<Int, Int>? = runCatching { vm.session?.info() }.getOrNull()?.let { it.width.toInt() to it.height.toInt() }

    /** The open page's panels: its layout's, kept for its folder; else (a copy, say) the page inside its margin. */
    private fun panelsNow(width: Int, height: Int): List<ComicRect> {
        val name = vm.artworkFolder()?.name?.let { prefs.getString(LAYOUT_PREFIX + it, null) }
        val layout = ComicLayout.entries.firstOrNull { it.name == name }
        if (layout != null) return ComicPages.panels(layout, width, height)
        return listOf(ComicRect(0f, 0f, width.toFloat(), height.toFloat()).inset(min(width, height) * ComicPages.MARGIN))
    }

    /** Where the waiting bubble would go if put down at window point [window]; none off the page. */
    fun placeFor(window: Offset): BubblePlace? {
        val kind = placing ?: return null
        val (w, h) = placingPage ?: return null
        val c = vm.windowToCanvas(window) ?: return null
        if (c.x < 0f || c.y < 0f || c.x > w || c.y > h) return null
        return Bubbles.place(kind, bubbleSize, ComicPoint(c.x, c.y), placingPanels, w, h)
    }

    /** A canvas point as a window point (to show the bubble where it would go). */
    fun toWindow(p: ComicPoint): Offset = vm.canvasToWindow(Offset(p.x, p.y))

    /** The waiting bubble put down at window point [window]: one undo step (said if it is off the page). */
    fun put(window: Offset) {
        val place = placeFor(window)
        if (place == null) {
            vm.message = ComicRules.TAP_ON_PAGE
            return
        }
        placing = null
        val s = vm.session ?: return
        val (w, h) = placingPage ?: return
        if (adding) return
        adding = true
        scope.launch {
            val ok = try {
                withContext(Dispatchers.Default) { addBubble(s, place, w, h) }
            } catch (e: Throwable) {
                AppLog.e(TAG, "the bubble couldn't be put in", e)
                false
            } finally {
                adding = false
            }
            if (vm.session === s) vm.refresh()
            if (!ok) vm.message = ComicRules.BUBBLE_FAILED
        }
    }

    /**
     * [place]'s bubble put in on a page [width] × [height]: its picture on a new layer above the
     * current one (Drawing), merged down into it. An empty Drawing layer takes the picture itself
     * (one step, nothing to merge). Off the main thread.
     */
    private fun addBubble(s: CanvasSession, place: BubblePlace, width: Int, height: Int): Boolean {
        val image = bubbleImage(place, width, height)
        val current = s.layers().firstOrNull { it.current }?.id
        val id = s.insertImage(image, false) ?: return false
        if (id == current) return true
        repeat(MERGE_TRIES) { i ->
            if (s.mergeDown(id)) return true
            // (the engine may still be taking the picture in)
            Thread.sleep(MERGE_WAIT_MS * (i + 1))
        }
        AppLog.i(TAG, "the bubble couldn't be merged down: left on its own layer")
        return true
    }

    // ---- Undo and Redo: a bubble's two steps together ----

    /**
     * Undo on a comic page (false if it isn't one, for the caller to undo as it does): a bubble's
     * merge undone takes its picture away with it.
     */
    fun undo(): Boolean {
        if (!isComic) return false
        try {
            val step = stepOf { vm.undo() }
            if (ComicRules.undoGoesOn(step) && vm.canUndo) vm.undo()
        } finally {
            ownNotice = vm.notice?.id
        }
        return true
    }

    /** Redo on a comic page (false if it isn't one): a bubble's picture redone brings its merge back too. */
    fun redo(): Boolean {
        if (!isComic) return false
        try {
            redoRest(stepOf { vm.redo() })
        } finally {
            ownNotice = vm.notice?.id
        }
        return true
    }

    /** After [step] was redone: a bubble's picture is followed by its merge (anything else redone is taken back). */
    private fun redoRest(step: String?) {
        if (!ComicRules.redoGoesOn(step) || !vm.canRedo) return
        val next = stepOf { vm.redo() }
        if (next != null && !ComicRules.isBubbleMerge(next)) vm.undo()
    }

    /** The notice of the last undo or redo made here; a newer one came from elsewhere (two fingers tapped). */
    private var ownNotice: Long? = null

    /** The engine's newest notice (an undo or redo says its step there). */
    internal val noticeId: Long? get() = vm.notice?.id

    /** A new notice seen: an undo or redo made by two fingers on a comic page finished as the buttons would. */
    internal fun noticeSeen() {
        val n = vm.notice ?: return
        if (n.id == ownNotice || !isComic) return
        ownNotice = n.id
        val step = ColoringRules.stepName(n.text) ?: return
        try {
            if (n.text.trim().startsWith("Undo")) {
                if (ComicRules.undoGoesOn(step) && vm.canUndo) vm.undo()
            } else {
                redoRest(step)
            }
        } finally {
            ownNotice = vm.notice?.id
        }
    }

    /** The name of the step [act] undid or redid, as its notice says; null if it said none. */
    private inline fun stepOf(act: () -> Unit): String? {
        val before = vm.notice?.id
        act()
        val n = vm.notice ?: return null
        return if (n.id != before) ColoringRules.stepName(n.text) else null
    }

    companion object {
        private const val TAG = "kid-comic"
        private const val PREFS = "kid"
        private const val COMIC_FOLDERS = "comic_folders"
        private const val LAYOUT_PREFIX = "comic_layout_"
        private const val FILL_BY_ALL = "comic_fill_by_all"
        private const val COLOUR_TOOLS = "io.github.artcraftandroid.colour-tools"
        private const val OPEN_WAIT_MS = 20_000L
        private const val MERGE_TRIES = 4
        private const val MERGE_WAIT_MS = 30L
    }
}

/** [shape]'s outline as Android paths (its joined shapes as one, and each shape apart), each point through [at]. */
internal fun bubblePaths(shape: BubbleShape, at: (ComicPoint) -> Offset): Pair<Path, List<Path>> {
    fun path(points: List<ComicPoint>) = Path().apply {
        points.forEachIndexed { i, p ->
            val o = at(p)
            if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
        }
        close()
    }
    val joined = Path()
    for (part in shape.joined) joined.op(path(part), Path.Op.UNION)
    return joined to shape.apart.map(::path)
}

/** [shape] drawn on [canvas]: filled with [fill], its edge [edge] wide in [line] (each point through [at]). */
internal fun drawBubble(canvas: Canvas, shape: BubbleShape, edge: Float, fill: Int, line: Int, at: (ComicPoint) -> Offset) {
    val inside = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fill
        style = Paint.Style.FILL
    }
    val outside = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = line
        style = Paint.Style.STROKE
        strokeWidth = edge
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val (joined, apart) = bubblePaths(shape, at)
    for (p in listOf(joined) + apart) {
        canvas.drawPath(p, inside)
        canvas.drawPath(p, outside)
    }
}

/**
 * [place]'s bubble as a picture the size of the page ([width] × [height]), clear but for the
 * bubble: white inside, a black edge. Straight RGBA, as the engine takes a picture.
 */
internal fun bubbleImage(place: BubblePlace, width: Int, height: Int): ThumbnailImage {
    val shape = Bubbles.shape(place)
    val box = Bubbles.bounds(shape, place.edge * 2f)
    val l = floor(box.left).toInt().coerceIn(0, width - 1)
    val t = floor(box.top).toInt().coerceIn(0, height - 1)
    val r = ceil(box.right).toInt().coerceIn(l + 1, width)
    val b = ceil(box.bottom).toInt().coerceIn(t + 1, height)
    val bw = r - l
    val bh = b - t
    val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    drawBubble(Canvas(bitmap), shape, place.edge, ComicPages.WHITE, ComicPages.BLACK) { Offset(it.x - l, it.y - t) }
    val px = IntArray(bw * bh)
    // (straight colours: getPixels takes the premultiplying back off)
    bitmap.getPixels(px, 0, bw, 0, 0, bw, bh)
    bitmap.recycle()
    val rgba = ByteArray(width * height * 4)
    for (y in 0 until bh) {
        for (x in 0 until bw) {
            val c = px[y * bw + x]
            val a = c ushr 24
            if (a == 0) continue
            val o = ((t + y) * width + (l + x)) * 4
            rgba[o] = ((c shr 16) and 0xFF).toByte()
            rgba[o + 1] = ((c shr 8) and 0xFF).toByte()
            rgba[o + 2] = (c and 0xFF).toByte()
            rgba[o + 3] = a.toByte()
        }
    }
    return ThumbnailImage(width.toUInt(), height.toUInt(), rgba)
}
