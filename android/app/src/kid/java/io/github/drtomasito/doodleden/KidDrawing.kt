package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

/**
 * The drawing screen: the canvas, with the brushes on the left, the colours below and Home, Undo,
 * Redo, the size, Save and Hide above. Hide puts away the brushes, the colours, the size and Save
 * (for this drawing, until shown again), and the canvas grows into the room. The canvas is fitted
 * into the room the bars leave free.
 */
@Composable
internal fun KidDrawing(engine: KidEngine) {
    var moreColors by remember { mutableStateOf(false) }
    var moreBrushes by remember { mutableStateOf(false) }
    // the trays shown (for this drawing: a drawing opens with them shown)
    var trays by remember { mutableStateOf(true) }
    var history by remember { mutableStateOf(false) } // M6: the history strip open
    BackHandler {
        when {
            history -> history = false // M6
            moreColors -> moreColors = false
            moreBrushes -> moreBrushes = false
            else -> engine.goHome()
        }
    }
    LaunchedEffect(Unit) {
        engine.canvasOpened()
        snapshotFlow { engine.canUndo }.collect { if (it) engine.drew() }
    }
    LaunchedEffect(engine.history) { engine.history.watch() } // M6: the history followed, its pictures taken
    LaunchedEffect(engine.lapse) { engine.lapse.watch() } // P3 (B38): KidLapse.kt
    // the app back in front: the engine's settings read again put its own fit back, so ours is told again
    LifecycleResumeEffect(engine) {
        engine.keepClear()
        onPauseOrDispose { }
    }

    // where the screen and the bars are in the window (pixels); and what that leaves the canvas
    var screen by remember { mutableStateOf<ScreenBox?>(null) }
    var topBar by remember { mutableStateOf<ScreenBox?>(null) }
    var rail by remember { mutableStateOf<ScreenBox?>(null) }
    var coloringBar by remember { mutableStateOf<ScreenBox?>(null) } // M2
    var comicBar by remember { mutableStateOf<ScreenBox?>(null) } // M11
    var bottom by remember { mutableStateOf<ScreenBox?>(null) }
    val margin = with(LocalDensity.current) { 8.dp.toPx() }
    val insets = screen?.let { s ->
        // (each bar as the canvas view has it: from the screen's corner)
        fun ScreenBox.onScreen() = ScreenBox(this.left - s.left, this.top - s.top, this.right - s.left, this.bottom - s.top)
        val bar = topBar ?: return@let null
        // polish: upright, the coloring strip is part of the bottom box, so no bar on the right
        val upright = s.bottom - s.top > s.right - s.left
        KidFit.insets(s.right - s.left, s.bottom - s.top, bar.onScreen(), rail?.takeIf { trays }?.onScreen(), bottom?.onScreen(), margin, right = (coloringBar?.takeIf { trays && !upright && (engine.coloring.picture != null || engine.character.picture != null) } ?: comicBar?.takeIf { trays && !upright && engine.comic.isComic })?.onScreen()) // M2: right; M11: a comic's bar; M12: a character's bar too
    }
    // fitted again as the room changes: the drawing opened, the trays hidden or shown, the tablet turned
    var fittedWithTrays by remember { mutableStateOf<Boolean?>(null) }
    val rotation = rememberDisplayRotation() // P4: the display's way up, for turning the tablet (B10)
    LaunchedEffect(insets, rotation) {
        val now = insets ?: return@LaunchedEffect
        // (the bars settle first: the room is read once they stay put)
        delay(FIT_SETTLE_MS)
        engine.fitInside(now)
        engine.refit(animated = fittedWithTrays != null && fittedWithTrays != trays, rotation = rotation) // P4: rotation
        fittedWithTrays = trays
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Kid.Surround).onGloballyPositioned { screen = windowBox(it) }) {
        // polish: the tablet held upright (taller than wide): the coloring bar becomes a strip along the bottom
        val upright = maxHeight > maxWidth
        AndroidView(factory = { engine.canvasView(it) }, modifier = Modifier.fillMaxSize())
        CharacterGuideLayer(engine.character) // M12: a character's guide, over the canvas (nothing on a drawing)
        KidFlipCanvasGuard(engine.flip) // flip book: a touch on the canvas while it plays stops it
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            TopBar(engine, trays, onTrays = { trays = !trays }, modifier = Modifier.onGloballyPositioned { topBar = windowBox(it) }, history = history, onHistory = { history = !history }) // M6: history
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (trays) BrushRail(engine, onMore = if (engine.settings.shows(DrawingControl.MORE_BRUSHES)) ({ moreBrushes = true }) else null, modifier = Modifier.align(Alignment.CenterStart).onGloballyPositioned { rail = windowBox(it) }) // P5: More as the settings say
                // M2: a coloring picture's layers (nothing on a drawing), kept clear of like the rail
                if (trays && !upright) ColoringBar(engine.coloring, Modifier.align(Alignment.CenterEnd).onGloballyPositioned { coloringBar = windowBox(it) })
                if (trays && !upright) ComicBar(engine.comic, Modifier.align(Alignment.CenterEnd).onGloballyPositioned { comicBar = windowBox(it) }) // M11
                if (trays && !upright) CharacterBar(engine.character, Modifier.align(Alignment.CenterEnd).onGloballyPositioned { coloringBar = windowBox(it) }, onMove = engine.puppets::makeItMove) // M12: a character's parts, kept clear of as the coloring bar; A2: Make it move!
            }
            Spacer(Modifier.height(10.dp))
            // what is along the bottom (kept clear of as one): a flip book's strip of frames (shown
            // with the trays hidden too), and the colours
            Column(Modifier.fillMaxWidth().onGloballyPositioned { bottom = windowBox(it) }) {
                KidFlipStrip(engine.flip) // flip book: its strip of frames (nothing on a drawing)
                if (trays && upright) ColoringStrip(engine.coloring) // polish: upright, the coloring bar as a strip above the colours
                if (trays && upright) ComicBar(engine.comic, Modifier.align(Alignment.CenterHorizontally), horizontal = true) // M11
                if (trays && upright) CharacterStrip(engine.character, onMove = engine.puppets::makeItMove) // M12; A2: Make it move!
                if (trays) BottomColors(engine, onMore = { moreColors = true })
            }
        }
        // M6: the history strip, under the top bar
        if (history && engine.history.offered) KidHistoryStrip(engine.history, topPx = (topBar?.bottom ?: 0f) - (screen?.top ?: 0f), onClose = { history = false })
    }
    if (moreColors) {
        MoreColors(
            onPick = {
                engine.chooseColor(it)
                moreColors = false
            },
            onClose = { moreColors = false },
        )
    }
    if (moreBrushes) {
        val specials = engine.trayBrushes
        MoreBrushes(
            brushes = specials.map { it.first },
            available = { kb -> specials.firstOrNull { it.first.id == kb.id }?.second != null },
            current = engine.currentBrushId,
            paint = rgbColor(engine.color),
            onPick = {
                engine.chooseBrush(it)
                moreBrushes = false
            },
            onClose = { moreBrushes = false },
            preview = engine.brushLooks::picture, // P3 (B11)
            loadPreviews = { engine.brushLooks.load(specials.map { it.first }) }, // P3
        )
    }
    KidFlipSheets(engine) // flip book: its panels, and Saving… while its movie is made
}

/** Where [it] is in the window, in pixels. */
private fun windowBox(it: LayoutCoordinates): ScreenBox = it.boundsInWindow().let { r -> ScreenBox(r.left, r.top, r.right, r.bottom) }

/** The size panel's widest (polish: narrower where the top bar has less room). */
private val SLIDER_MOST = 420.dp

/** M6: the top bar's least width with the size slider on its row (else the slider goes on a row below). */
internal val TOP_BAR_ONE_ROW = 1180.dp

/** How long the bars stay put before the canvas is fitted to the room they leave. */
private const val FIT_SETTLE_MS = 60L

/**
 * Home, Undo, Redo and History on the left; the brush size in the middle; Save to Photos and
 * Hide/Show on the right. With the trays hidden, only Home, Undo, Redo, History and Show. M6:
 * narrower than [TOP_BAR_ONE_ROW] (a tablet held upright), the size goes on a row below.
 */
@Composable
private fun TopBar(engine: KidEngine, trays: Boolean, onTrays: () -> Unit, modifier: Modifier, history: Boolean = false, onHistory: () -> Unit = {}) = BoxWithConstraints(modifier.fillMaxWidth()) {
    // narrow (a tablet held upright): a shorter Save
    val wide = maxWidth >= 1000.dp
    // M6: narrower than the buttons and a usable slider together, the size goes on a row of its own below
    val sizeBelow = maxWidth < TOP_BAR_ONE_ROW
    // M6: narrow, Undo, Redo and History a little narrower, so the row fits 800dp with Stay inside
    val stepWidth = if (wide) 84.dp else 72.dp
    val sizePanel: @Composable (Modifier) -> Unit = { panelModifier ->
        KidPanel(panelModifier) {
            val density = LocalDensity.current
            val brushWidth = remember(engine.size, engine.currentBrushId, engine.erasing) { engine.brushWidthOnScreen() }
            val dot = with(density) { brushWidth.toDp() }
            val fallback = (4f + engine.size * 44f).dp
            SizeControl(
                value = engine.size,
                dotWidth = if (brushWidth > 0f) dot else fallback,
                color = if (engine.erasing) Kid.Ink.copy(alpha = 0.25f) else rgbColor(engine.color),
                onChange = engine::changeSize,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { // M6
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // polish: Home, Undo, Redo and the size share what Save and Hide leave; the slider takes the
        // room there is (up to 420dp), never pushing Hide off the screen
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KidPanel {
                KidToolButton("Home", KidGlyph.HOME, onClick = engine::goHome)
            }
            KidPanel {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KidToolButton("Undo", KidGlyph.UNDO, enabled = engine.canUndo, width = stepWidth, onClick = engine::undo) // M6: width
                    KidToolButton("Redo", KidGlyph.REDO, enabled = engine.canRedo, width = stepWidth, onClick = engine::redo) // M6: width
                    if (engine.history.offered && engine.settings.shows(DrawingControl.HISTORY)) HistoryButton(engine.history.canOpen, open = history, width = stepWidth, onClick = onHistory) // M6; P5: as the settings say
                }
            }
            if (trays && !sizeBelow && engine.settings.shows(DrawingControl.SIZE)) sizePanel(Modifier.weight(1f, fill = false).width(SLIDER_MOST)) // M6: else below; P5: as the settings say
        }
        if (trays && !sizeBelow && engine.settings.shows(DrawingControl.FLIP_BOOK)) KidFlipBookButton(engine) // M15: the flip book's strip, opened and closed (KidFlipFrom.kt); P5: as the settings say
        // stay inside on an ordinary drawing: strokes keep between the lines of the whole picture
        if (trays && ColoringRules.drawingStayInsideOffered(engine.coloring.picture != null, engine.flip.isFlipBook) && engine.settings.shows(DrawingControl.STAY_INSIDE)) { // P5
            KidPanel {
                ColoringButton("Stay inside", selected = engine.coloring.drawingStayInside, width = 112.dp, height = 76.dp, onClick = engine.coloring::toggleDrawingStayInside) { ink ->
                    drawStayInside(ink, rgbColor(engine.color))
                }
            }
        }
        if (trays && engine.settings.shows(DrawingControl.SAVE_PHOTOS)) { // P5
            KidPanel {
                KidWideButton(
                    when {
                        engine.savingPhoto -> "Saving…"
                        wide -> "Save to Photos"
                        else -> "Save"
                    },
                    KidGlyph.PHOTO,
                    Kid.Accent,
                    androidx.compose.ui.graphics.Color.White,
                    enabled = !engine.savingPhoto,
                    height = 76.dp,
                    paint = rgbColor(engine.color),
                    onClick = { if (engine.flip.isFlipBook) engine.flip.askSave() else engine.saveToPhotos() }, // flip book: a picture or a movie
                )
            }
        }
        if (engine.settings.shows(DrawingControl.HIDE) || !trays) KidPanel { // P5: Show always shows while hidden
            TraysButton(trays, onTrays)
        }
    }
    // M15: the Flip book button beside the size on its own row; P5: each as the settings say
    val flipBelow = engine.settings.shows(DrawingControl.FLIP_BOOK) // P5
    if (trays && sizeBelow && (engine.settings.shows(DrawingControl.SIZE) || flipBelow)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (engine.settings.shows(DrawingControl.SIZE)) sizePanel(Modifier.width(SLIDER_MOST)) // M6: the size on its own row; P5
            if (flipBelow) KidFlipBookButton(engine) // M15; P5
        }
    }
    } // M6
}

/** The eye: hides the trays (and shows the whole canvas), or shows them again. */
@Composable
internal fun TraysButton(trays: Boolean, onClick: () -> Unit) {
    KidToolButton(if (trays) "Hide" else "Show", if (trays) KidGlyph.EYE_HIDDEN else KidGlyph.EYE, onClick = onClick)
}

/** The brushes, then More (the special brushes), then the eraser, top to bottom (polish: fitted to the height, KidRail.kt). */
@Composable
private fun BrushRail(engine: KidEngine, onMore: (() -> Unit)?, modifier: Modifier) { // P5: no More when [onMore] is null
    val paint = rgbColor(engine.color)
    val current = engine.currentBrushId
    val brushes = engine.railBrushes.map { (brush, info) ->
        RailButton(brush.label, brush.icon.glyph(), paint, selected = current == brush.id, enabled = info != null) { engine.chooseBrush(brush) }
    }
    // More keeps its own name and picture (polish), filled while one of the tray's brushes paints
    val trayPainting = current != null && KidBrushes.inTray(current)
    val more = onMore?.let { RailButton("More", KidGlyph.MORE_BRUSHES, paint, selected = trayPainting, onClick = it) } // P5
    KidRail(brushes + listOfNotNull(more), RailButton("Eraser", KidGlyph.ERASER, selected = engine.erasing, onClick = engine::erase), modifier)
}

/** The colours along the bottom: one row on a wide screen, two on a narrow one. */
@Composable
private fun BottomColors(engine: KidEngine, onMore: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val oneRow = colorsOnOneRow(maxWidth)
        // one row: the swatches share what the recent colours and More leave; two: the whole width
        val forSwatches = if (oneRow) maxWidth - 520.dp else maxWidth - 40.dp
        val swatch = swatchSize(forSwatches, KidPalette.size)
        // M8: on the Sketch layer the colours dim, its light blue shown over them (SketchLayer.kt)
        SketchColors(sketching = engine.coloring.fixedColor != null, onNote = { engine.chooseColor(ColoringRules.SKETCH_BLUE) }) {
        KidPanel {
            ColorBar(
                palette = KidPalette,
                recent = engine.recentColors,
                current = engine.swatchColor,
                onPick = engine::chooseColor,
                onMore = onMore,
                swatch = swatch,
                oneRow = oneRow,
                showRecent = engine.settings.shows(DrawingControl.RECENT_COLORS), // P5
                showMore = engine.settings.shows(DrawingControl.MORE_COLORS), // P5
            )
        }
        } // M8
    }
}
