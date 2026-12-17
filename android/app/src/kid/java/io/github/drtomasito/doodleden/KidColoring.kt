package io.github.drtomasito.doodleden

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel.DropBand
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.LayerType
import io.github.artcraftandroid.procraft.core.PluginControl
import io.github.artcraftandroid.procraft.core.PluginInfo
import io.github.artcraftandroid.procraft.core.PluginSlider
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import io.github.artcraftandroid.procraft.core.ToolKind
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Milestone 2, smart coloring, on the engine: making a coloring picture, its three layer buttons,
 * Fill, Stay inside, and Undo that takes a layer switch back with the stroke before it. KidEngine
 * holds one ([KidEngine.coloring]); the rules themselves are in [ColoringRules].
 *
 * How a coloring picture starts with nothing to undo: its layers are made on the new drawing's
 * session before the drawing screen shows ([ColoringGate] waits for [finishSetup]). The engine
 * records undo steps on the drawing's canvas, which is only made once the canvas view is on the
 * screen, so changes made before then are part of the drawing as it starts. (Reopening wouldn't
 * do: the undo history is saved with the drawing.) Should steps of making it ever reach the
 * history all the same, Undo puts back any it takes ([ColoringRules.isSetup]).
 */
class KidColoring internal constructor(private val vm: CanvasViewModel, private val engine: KidEngine, context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The open drawing as a coloring picture, or null for an ordinary drawing (follows the layers as they change). */
    val picture: ColoringPicture? get() = ColoringRules.detect(vm.layers.map(::facts))

    private fun facts(l: LayerInfo) = LayerFacts(
        id = l.id,
        name = l.name,
        visible = l.visible,
        locked = l.locked,
        current = l.current,
        reference = l.reference,
        plain = l.kind == LayerType.PAINT && l.parent == null,
    )

    // ---- making one ----

    /** A new coloring picture asked for: its layers are made once its session is there, before it shows. */
    var setupPending by mutableStateOf(false)
        private set

    /** A new coloring picture [width] × [height] pixels: Background, Color and Outline, opened on Outline. */
    fun newColoringPicture(width: Int, height: Int) {
        if (vm.opening || vm.session != null) return
        engine.newDrawing(width, height)
        setupPending = vm.opening
        if (!setupPending) return
        // made, or not: a drawing that didn't open leaves nothing waiting (for the next one opened)
        vm.viewModelScope.launch {
            snapshotFlow { vm.opening }.first { !it }
            if (vm.session == null) setupPending = false
        }
    }

    /**
     * The new drawing's one layer becomes Background, with Color and Outline made above it;
     * Outline is the reference layer, and current. Called before the drawing screen shows (its
     * canvas not made yet), so none of it is an undo step.
     */
    fun finishSetup() {
        if (!setupPending) return
        setupPending = false
        val s = vm.session ?: return
        try {
            val start = s.layers()
            if (start.size != 1) {
                AppLog.i(TAG, "a new coloring picture had ${start.size} layers: left as it is")
                return
            }
            val ids = ArrayList<ULong>()
            ids += start.first().id
            s.selectLayer(ids[0])
            repeat(2) {
                val id = s.addLayer()
                if (id == 0uL) error("no room for another layer")
                ids += id
            }
            for ((i, which) in ColoringRules.MADE_BOTTOM_UP.withIndex()) s.renameLayer(ids[i], which.label)
            s.setLayerReference(ids[2], true)
            // (the last added, Outline, is current: it opens on it)
        } catch (e: Exception) {
            AppLog.e(TAG, "making a coloring picture failed", e)
            vm.message = "Oops, the coloring picture didn't work. Try again."
        } finally {
            vm.refresh()
        }
        if (vm.canUndo) AppLog.i(TAG, "making the coloring picture left undo steps (Undo puts them back)")
    }

    // ---- M8: the Sketch layer, made as a coloring picture opens ----

    /** The session the Sketch was last made in (or tried): each drawing opened gets one try. */
    private var sketchTriedIn by mutableStateOf<WeakReference<CanvasSession>?>(null)

    /**
     * The open coloring picture has no Sketch layer yet (a new one, a scan's, or one made before
     * M8), and it hasn't been tried in this opening: it is made before the drawing screen shows.
     */
    val sketchPending: Boolean
        get() {
            val s = vm.session ?: return false
            if (sketchTriedIn?.get() === s) return false
            return ColoringRules.needsSketch(picture)
        }

    /**
     * The Sketch layer made ([ColoringRules.addSketch]): called before the drawing screen shows (its
     * canvas not made yet), so none of it is an undo step. Tried once each opening (if an undo of
     * an older step takes it away again, it is made again the next time the picture opens).
     */
    fun addSketch() {
        val s = vm.session ?: return
        sketchTriedIn = WeakReference(s)
        val p = picture ?: return
        if (!ColoringRules.needsSketch(p)) return
        val undoBefore = vm.canUndo
        try {
            ColoringRules.addSketch(p, SessionSketchSteps(s))
        } catch (e: Exception) {
            AppLog.e(TAG, "the Sketch layer couldn't be made", e)
        } finally {
            vm.refresh()
        }
        if (vm.canUndo && !undoBefore) AppLog.i(TAG, "making the Sketch layer left undo steps (Undo puts them back)")
    }

    /** The engine's session's calls for [ColoringRules.addSketch]. */
    private class SessionSketchSteps(private val s: CanvasSession) : SketchSteps {
        override fun select(id: ULong) {
            s.selectLayer(id)
        }

        // a clear picture brought in on a private layer: the engine's only way to make one (the
        // gallery's picture and the time-lapse leave such a layer out, and so does Save to Photos here)
        override fun addPrivate(): ULong = s.insertFrame(ThumbnailImage(1u, 1u, ByteArray(4)), true) ?: 0uL

        override fun rename(id: ULong, name: String) {
            s.renameLayer(id, name)
        }
    }

    /** M8: whether Save to Photos leaves the Sketch out of its picture (it has one, showing). */
    val photoLeavesOutSketch: Boolean get() = ColoringRules.photoLeavesOutSketch(picture)

    /** M8: the colour the current layer always paints in (the Sketch's blue), or none. */
    val fixedColor: Int? get() = ColoringRules.fixedColor(picture?.current)

    /**
     * M8: a colour tapped ([srgb]) while on the Sketch: it keeps its blue (painting with the brush,
     * as a colour tapped while erasing does), and says so. Whether it was the Sketch's (else the
     * colour is chosen as ever).
     */
    fun keepFixedColor(srgb: Int): Boolean {
        val fixed = fixedColor ?: return false
        engine.paintIn(fixed)
        if (!ColoringRules.isSketchBlue(srgb)) vm.message = SKETCH_SAYS
        return true
    }

    // ---- the drawing screen ----

    /** A coloring picture just opened: gap closing for the fill, and the current layer's brush and colour. */
    fun opened() {
        val p = picture ?: return
        ensureGapClosing()
        p.currentId?.let { useTool(p, it) } // M16: by id (a layer he added too)
    }

    /** The drawing is being left: Stay inside off, and its switch on an ordinary drawing with it (the next one starts free). */
    fun closed() {
        runCatching { vm.session?.setStayInside(false) }
        drawingStayInside = false
    }

    /**
     * What each layer paints with, kept while the app runs (not saved): by kind for the picture's
     * own layers (so each coloring picture starts as the last one was left), M16: by id for one he added.
     */
    private val tools = HashMap<Any, LayerTool>()

    /** M16: the key [id]'s tool is kept under in [p]: its kind, or its id if he added it. */
    private fun toolKey(p: ColoringPicture, id: ULong): Any = p.kindOf(id) ?: id

    private fun toolOf(p: ColoringPicture, id: ULong): LayerTool =
        tools[toolKey(p, id)] ?: ColoringRules.defaultTool(p.roleOf(id) ?: ColoringLayer.COLOR)

    /** [id]'s brush and colour, as he left them, chosen. */
    private fun useTool(p: ColoringPicture, id: ULong) {
        val t = toolOf(p, id)
        KidBrushes.ALL.firstOrNull { it.id == t.brushId }?.let(engine::chooseBrush)
        // M8: the Sketch always in its blue (not one of the recent colours)
        val fixed = ColoringRules.fixedColor(p.roleOf(id))
        if (fixed != null) engine.paintIn(fixed) else engine.chooseColor(t.color)
    }

    /** The brush and colour in use kept as [id]'s (the brush only if a brush button is chosen). */
    private fun rememberTool(p: ColoringPicture, id: ULong) {
        tools[toolKey(p, id)] = LayerTool(engine.currentBrushId ?: toolOf(p, id).brushId, engine.color)
    }

    /** A layer button: that layer chosen, the Outline locked or unlocked, the layer's own brush and colour taken up. */
    fun pick(which: ColoringLayer) {
        val id = picture?.layer(which)?.id ?: return // M8: a Sketch not made yet
        pickLayer(id)
    }

    /** M16: [id]'s button (one of the picture's own layers, or one he added, a colour layer), as [pick]. */
    fun pickLayer(id: ULong) {
        val p = picture ?: return
        val role = p.roleOf(id) ?: return
        val from = p.currentId
        val plan = ColoringRules.plan(role)
        if (from != id) {
            from?.let { rememberTool(p, it) }
            leaveFill()
        }
        if (plan.lockOutline) setOutlineLocked(p, true)
        if (from != id) vm.selectLayer(id)
        if (!plan.lockOutline) setOutlineLocked(p, false)
        if (from != id) useTool(p, id)
    }

    // ---- M16: New layer, a layer moved, a layer he added removed ----

    /** New layer said how to move one already (once each run). */
    private var addTold = false

    /**
     * New layer: an empty layer directly above the chosen one, named "Layer 1" (or the next number
     * free), chosen, painting on with the brush and colour in use. A colour layer: Fill, Stay inside
     * and Magic! work on it, stopping at the Outline's lines. With [ColoringRules.MOST_LAYERS]
     * already, nothing is added and he is told why. One tap of Undo takes it away.
     */
    fun addLayer() {
        val p = picture ?: return
        if (!p.canAdd) {
            vm.message = ColoringRules.ADD_FULL
            return
        }
        val from = p.currentId
        from?.let { rememberTool(p, it) }
        val tool = from?.let { toolOf(p, it) }
        leaveFill()
        val before = vm.layers.map { it.id }.toSet()
        vm.addLayer()
        val made = vm.layers.firstOrNull { it.current && it.id !in before } ?: return // no room (the engine said so)
        vm.rename(made, ColoringRules.addedName(vm.layers.filter { it.id != made.id }.map { it.name }))
        val now = picture ?: return
        // as a Color button leaves it: the Outline locked, so his lines can't be changed by accident
        setOutlineLocked(now, true)
        if (tool != null && now.isAdded(made.id)) tools[made.id] = tool
        if (!addTold) {
            addTold = true
            vm.message = ColoringRules.ADD_SAID
        }
    }

    /** [id] moved to [index] of the bar (top first, as the layers lie), one undo step; the canvas follows at once. */
    fun moveLayer(id: ULong, index: Int) {
        val p = picture ?: return
        if (p.order.none { it.id == id }) return
        val l = vm.layers.firstOrNull { it.id == id } ?: return
        if (vm.layers.indexOf(l) == index) return
        vm.moveTo(l, index.coerceIn(0, vm.layers.lastIndex))
    }

    /** The small menu of a layer's button (held and let go), for its layer [layerMenu], or none. */
    var layerMenu by mutableStateOf<ULong?>(null)
        private set

    /** The layer asked about before it is removed, or none. */
    var removeAsked by mutableStateOf<ULong?>(null)
        private set

    fun openLayerMenu(id: ULong) {
        if (picture?.order?.any { it.id == id } == true) layerMenu = id
    }

    fun closeLayerMenu() {
        layerMenu = null
    }

    /** The menu's Move up (-1) or Move down (+1): the layer one place along. */
    fun moveFromMenu(id: ULong, by: Int) {
        val p = picture ?: return
        val i = p.order.indexOfFirst { it.id == id }
        if (i < 0) return
        val to = i + by
        if (to in p.order.indices) moveLayer(id, to)
    }

    /** The menu's Remove layer: asked first. */
    fun askRemove(id: ULong) {
        layerMenu = null
        if (ColoringRules.removable(picture, id)) removeAsked = id
    }

    /** "Remove this layer?" answered: [yes], it goes (one undo step; Undo brings it back). */
    fun answerRemove(yes: Boolean) {
        val id = removeAsked
        removeAsked = null
        if (yes && id != null) removeLayer(id)
    }

    private fun removeLayer(id: ULong) {
        val p = picture ?: return
        if (!ColoringRules.removable(p, id)) return
        // the chosen layer going: the one below it chosen first (as its button would)
        if (p.currentId == id) ColoringRules.afterRemoving(p, id)?.let(::pickLayer)
        val l = vm.layers.firstOrNull { it.id == id } ?: return
        if (l.locked) return
        vm.delete(l)
        tools.remove(id)
    }

    private fun setOutlineLocked(p: ColoringPicture, on: Boolean) {
        val l = vm.layers.firstOrNull { it.id == p.outline.id } ?: return
        if (l.locked != on) vm.toggleLocked(l)
    }

    /** A layer's eye: it hides, or shows again. */
    fun toggleEye(which: ColoringLayer) {
        val id = picture?.layer(which)?.id ?: return
        toggleEyeOf(id)
    }

    /** M16: [id]'s eye (a layer he added too). */
    fun toggleEyeOf(id: ULong) {
        if (picture?.order?.any { it.id == id } != true) return
        vm.layers.firstOrNull { it.id == id }?.let(vm::toggleVisible)
    }

    /** The Stay inside switch (on at first; kept while the app runs). */
    var stayInsideSwitch by mutableStateOf(true)
        private set

    /**
     * Stay inside on an ordinary drawing (not a coloring picture or a flip book): each stroke keeps
     * between the lines of what it starts in, reading the whole picture (off as each drawing
     * opens, so a pen that won't go past a line is never a surprise).
     */
    var drawingStayInside by mutableStateOf(false)
        private set

    /** Stay inside tapped on an ordinary drawing. */
    fun toggleDrawingStayInside() {
        drawingStayInside = !drawingStayInside
    }

    /** Stay inside tapped; while filling it leaves Fill and stays on (polish: see [ColoringRules.tapStayInside]). */
    fun toggleStayInside() {
        val wasFilling = filling
        val next = ColoringRules.tapStayInside(wasFilling, stayInsideSwitch)
        stayInsideSwitch = next.stayInside
        if (wasFilling && !next.filling) backToBrush()
    }

    /** Fill is the tool: each tap on the canvas fills. */
    val filling: Boolean get() = vm.dropBand == DropBand.FILLING

    /** The brush button in use as Fill was chosen: painting goes back to it as Fill is left (polish). */
    private var brushBeforeFill: String? = null

    /**
     * Fill chosen: each tap fills its area, up to the Outline's lines, in the current colour, until
     * a brush, the eraser, Stay inside or Fill again is tapped (polish: Fill again goes back to the brush).
     */
    fun fill() {
        if (!ColoringRules.fillOffered(picture?.current)) return
        if (!ColoringRules.tapFill(filling, stayInsideSwitch).filling) return backToBrush()
        brushBeforeFill = engine.currentBrushId
        if (vm.tool != ToolKind.PAINT) vm.select(ToolKind.PAINT)
        vm.continueFilling()
    }

    /** Fill left, painting with the brush in use before it (else the layer's own brush). */
    private fun backToBrush() {
        val id = brushBeforeFill ?: picture?.let { p -> p.currentId?.let { toolOf(p, it).brushId } } // M16: by id
        brushBeforeFill = null
        val brush = KidBrushes.byId(id)
        if (brush != null) engine.chooseBrush(brush) else leaveFill()
    }

    /** Fill left (a brush or the eraser chosen). */
    fun leaveFill() {
        snipChosen = false // M14: a brush, the eraser or another layer ends Snip too
        if (filling) vm.endFilling()
    }

    /** The paint colour, sRGB 0xRRGGBB. */
    val paintColor: Int get() = engine.color

    /**
     * What the engine should be doing now: Stay inside on or off, whether Fill is left on a layer it
     * isn't for, and whether Stay inside keeps to what shows (an ordinary drawing, with no Outline).
     */
    internal data class Wanted(val stayInside: Boolean, val endFill: Boolean, val onWhatShows: Boolean = false, val sketchBlue: Boolean = false)

    internal fun wanted(): Wanted {
        val p = picture ?: return Wanted(
            stayInside = ColoringRules.drawingStayInside(drawingStayInside, engine.flip.isFlipBook),
            endFill = false,
            onWhatShows = true,
        )
        val tool = when {
            filling -> ColoringTool.FILL
            vm.tool == ToolKind.ERASE -> ColoringTool.ERASER
            else -> ColoringTool.BRUSH
        }
        return Wanted(
            stayInside = ColoringRules.stayInside(p.current, stayInsideSwitch, tool),
            endFill = filling && !ColoringRules.fillOffered(p.current),
            // M8: on the Sketch (reached by Undo, say) with a brush not in its blue
            sketchBlue = tool == ColoringTool.BRUSH && p.current == ColoringLayer.SKETCH && !ColoringRules.isSketchBlue(engine.color),
        )
    }

    internal fun follow(w: Wanted) {
        if (w.endFill) vm.endFilling()
        if (w.sketchBlue) engine.paintIn(ColoringRules.SKETCH_BLUE) // M8
        runCatching { vm.session?.setStayInsideOnWhatShows(w.onWhatShows) }.onFailure { AppLog.e(TAG, "Stay inside on the picture couldn't be set", it) }
        runCatching { vm.session?.setStayInside(w.stayInside) }.onFailure { AppLog.e(TAG, "Stay inside couldn't be set", it) }
        // the fill keeps out of the same small gaps in the lines as the Stay inside brush, closed
        // by the engine (the plugin's closing let fills through on the tablet, B29)
        runCatching { vm.session?.setFillClosesGaps(true) }.onFailure { AppLog.e(TAG, "the fill's gap closing couldn't be set", it) }
    }

    // ---- M7: Magic scribble ----

    /** Magic! is at work: a second tap meanwhile does nothing. */
    private var magicAtWork = false

    /**
     * Magic! tapped (on the Color layer): every shape of the Outline holding a scribble fills with
     * the colour scribbled most in it, up to the lines, as one undo step. Worked out by the engine
     * off the main thread; if no shape held a scribble, he is told to scribble one first.
     */
    fun magic() {
        if (magicAtWork || !ColoringRules.magicOffered(picture?.current)) return
        val s = vm.session ?: return
        magicAtWork = true
        vm.viewModelScope.launch {
            val filled = try {
                withContext(Dispatchers.Default) { s.magicScribble().toInt() }
            } catch (e: Exception) {
                AppLog.e(TAG, "magic scribble failed", e)
                -1
            } finally {
                magicAtWork = false
            }
            AppLog.i(TAG, "magic scribble filled $filled shapes")
            if (vm.session === s) vm.refresh()
            ColoringRules.magicSaid(filled)?.let { vm.message = it }
        }
    }

    // ---- M14: Snip ----

    /** Snip chosen (it works on the Outline only: see [snipping]). */
    var snipChosen by mutableStateOf(false)
        private set

    /** Snip is at work: a pen swipe on the canvas snips the Outline's lines, and draws nothing. */
    val snipping: Boolean get() = ColoringRules.snipOn(snipChosen, picture?.current)

    /** The swipe going on, shown over the canvas (window pixels, x then y). */
    var snipTrail by mutableStateOf<List<Float>>(emptyList())
        private set

    /** Snip tapped (on the Outline): chosen, or left again (back to the brush). */
    fun toggleSnip() {
        if (!ColoringRules.snipOffered(picture?.current)) return
        snipChosen = !snipChosen
    }

    /** The canvas view's touches: the pen's swipe taken while Snip is at work (see [SnipTouch]). */
    internal val snipTouch: SnipTouch = SnipTouch(on = { snipping }, trail = { snipTrail = it }, done = ::snipAt)

    /** One snip at a time, in the order swiped. */
    private val snipTurns = Mutex()

    /** A swipe's [points] (the canvas view's pixels) snipped by the engine, off the main thread: one undo step. */
    private fun snipAt(points: List<Float>) {
        val s = vm.session ?: return
        vm.viewModelScope.launch {
            val pieces = try {
                snipTurns.withLock { withContext(Dispatchers.Default) { s.snip(points).toInt() } }
            } catch (e: Exception) {
                AppLog.e(TAG, "snip failed", e)
                -1
            }
            AppLog.i(TAG, "snip took $pieces pieces")
            if (vm.session === s) vm.refresh()
            ColoringRules.snipSaid(pieces)?.let { vm.message = it }
        }
    }

    // ---- a stroke stopped by a hidden or locked layer ----

    /** Why the current layer turned a stroke or a fill away, in a coloring picture (ProCraft's own dialog doesn't show here). */
    val blocked: CanvasViewModel.Blocked? get() = if (picture != null) vm.blocked?.first else null

    /** The name of the layer that turned it away. */
    val blockedLayer: String get() = vm.blocked?.second?.name.orEmpty()

    /** [fix]: the layer shown or unlocked; else left as it is. */
    fun answerBlocked(fix: Boolean) = vm.answerBlocked(fix, openLayers = false)

    // ---- undo and redo ----

    /**
     * Undo. In a coloring picture the layer buttons' own steps (a layer chosen, the Outline locked or
     * unlocked) go back with the stroke before them, so each tap takes back one thing he drew;
     * a step of making the picture is never taken back.
     */
    fun undo() {
        if (picture == null) return vm.undo()
        try {
            undoSteps(ColoringRules.MOST_STEPS_A_TAP)
        } finally {
            ownNotice = vm.notice?.id // polish
        }
    }

    /** Up to [most] steps undone, until one that isn't a layer button's (a stroke). */
    private fun undoSteps(most: Int) {
        repeat(most) {
            if (!vm.canUndo) return
            if (!undoGoesOn(stepOf { vm.undo() })) return
        }
    }

    /**
     * After [step] was undone: whether Undo goes on (a layer button's step, M16: or New layer's
     * name); a step of making the picture is put back at once (M16: told apart from New layer's as
     * the drawing stopped being a coloring picture).
     */
    private fun undoGoesOn(step: String?): Boolean = when (ColoringRules.afterUndo(step, stillColoring = picture != null)) {
        ColoringRules.AfterUndo.PUT_BACK -> {
            vm.redo()
            false
        }
        ColoringRules.AfterUndo.GO_ON -> true
        ColoringRules.AfterUndo.STOP -> false
    }

    /** Redo: the layer buttons' steps come back with the stroke after them. */
    fun redo() {
        if (picture == null) return vm.redo()
        try {
            redoSteps(ColoringRules.MOST_STEPS_A_TAP)
        } finally {
            ownNotice = vm.notice?.id // polish
        }
    }

    /** Up to [most] steps redone, until one that isn't a layer button's (a stroke). */
    private fun redoSteps(most: Int) {
        repeat(most) {
            if (!vm.canRedo) return
            val step = stepOf { vm.redo() }
            // M16: a layer he added comes back with its name
            if (ColoringRules.redoTakesNext(step, nextRedo()) && vm.canRedo) vm.redo()
            if (!ColoringRules.isLayerSwitch(step)) return
        }
    }

    /** M16: the name of the step Redo would bring back next, if the engine's history says. */
    private fun nextRedo(): String? = runCatching { vm.session?.undoTrail(1u)?.redo?.firstOrNull()?.name }.getOrNull()

    // polish: an undo or redo made by ProCraft's own gestures (two fingers tapped) grouped as the
    // Undo and Redo buttons group theirs

    /** The notice of the last undo or redo made here; a newer one came from elsewhere. */
    private var ownNotice: Long? = null

    /** The engine's newest notice (an undo or redo says its step there). */
    internal val noticeId: Long? get() = vm.notice?.id

    /**
     * A new notice seen: if it tells of an undo or redo made elsewhere (two fingers tapped) in a
     * coloring picture, that one is finished as the buttons would: a layer button's step undone
     * goes on to the stroke before it, one redone goes on to the stroke after it, and a step of
     * making the picture undone is put back.
     */
    internal fun noticeSeen() {
        val n = vm.notice ?: return
        if (picture == null || n.id == ownNotice) return
        ownNotice = n.id
        val step = ColoringRules.stepName(n.text) ?: return
        try {
            if (n.text.trim().startsWith("Undo")) {
                if (undoGoesOn(step)) undoSteps(ColoringRules.MOST_STEPS_A_TAP - 1)
            } else if (ColoringRules.redoTakesNext(step, nextRedo())) {
                vm.redo() // M16: a layer he added comes back with its name
            } else if (ColoringRules.isLayerSwitch(step)) {
                redoSteps(ColoringRules.MOST_STEPS_A_TAP - 1)
            }
        } finally {
            ownNotice = vm.notice?.id
        }
    }

    /** The name of the step [act] undid or redid, as its notice says; null if it said none (nothing done, or done later). */
    private inline fun stepOf(act: () -> Unit): String? {
        val before = vm.notice?.id
        act()
        val n = vm.notice ?: return null
        return if (n.id != before) ColoringRules.stepName(n.text) else null
    }

    // ---- gap closing ----

    /**
     * The fill keeps out of small gaps in the lines: the bundled Colour tools plugin's ColorDrop
     * gap closing, on at [GAP_PX], set once (as its card in ProCraft's settings would set it; no
     * question is asked). Kept by the app from then on.
     */
    private fun ensureGapClosing() {
        if (prefs.getBoolean(GAP_SET, false)) return
        try {
            val plugin = colourTools()
            if (plugin == null) {
                AppLog.i(TAG, "gap closing: the Colour tools plugin isn't here")
                return
            }
            if (!plugin.on) vm.setPluginOn(plugin, true)
            vm.setPluginSwitch("$COLOUR_TOOLS.colordrop", true)
            vm.setPluginSwitch("$COLOUR_TOOLS.gap_closing", true)
            val slider = colourTools()?.let(::gapSlider)
            if (slider != null) vm.setPluginSlider(slider, GAP_PX) else vm.plugins.setSlider(GAP_KEY, GAP_PX)
            val after = colourTools()
            AppLog.i(TAG, "gap closing: plugin on ${after?.on}, problem ${after?.problem}, slider found ${slider != null}")
            prefs.edit().putBoolean(GAP_SET, true).apply()
        } catch (e: Exception) {
            AppLog.e(TAG, "gap closing couldn't be switched on", e)
        }
    }

    private fun colourTools(): PluginInfo? = vm.pluginList.firstOrNull { it.id == COLOUR_TOOLS }

    private fun gapSlider(p: PluginInfo): PluginSlider? {
        val controls = p.controls + p.top + p.features.flatMap { it.controls }
        return controls.firstNotNullOfOrNull { (it as? PluginControl.Slider)?.control?.takeIf { s -> s.key == GAP_KEY } }
    }

    companion object {
        private const val TAG = "kid-coloring"
        private const val PREFS = "kid"
        private const val GAP_SET = "coloring_gap_v3"
        private const val COLOUR_TOOLS = "io.github.artcraftandroid.colour-tools"
        private const val GAP_KEY = "fill_gap"
        private const val GAP_PX = 20f
        private const val SKETCH_SAYS = "The Sketch is always light blue." // M8
    }
}
