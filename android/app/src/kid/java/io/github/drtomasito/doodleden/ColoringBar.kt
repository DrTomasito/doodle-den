package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Milestone 2, smart coloring, on the screen: the gate that makes a new coloring picture's layers
// before the drawing shows, and the bar of the three layer buttons with Fill and Stay inside.

/** The home screen's button colour for a new coloring picture. */
internal val ColoringGreen = Color(0xFF2E9E5B)

/**
 * The drawing screen ([content]), once a new coloring picture's layers are made (nothing shows
 * for that moment). While it shows: a coloring picture's brush, colour and Stay inside follow its
 * layers, and a stroke stopped by a hidden or locked layer asks what to do.
 */
@Composable
internal fun ColoringGate(coloring: KidColoring, content: @Composable () -> Unit) {
    if (coloring.setupPending) {
        // (before the canvas view is made: so making the layers is no undo step)
        LaunchedEffect(Unit) { coloring.finishSetup() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        return
    }
    if (coloring.sketchPending) {
        // M8: a coloring picture without its Sketch layer (new, scanned, or made before it) gets
        // one, before the canvas view is made: so making it is no undo step
        LaunchedEffect(Unit) { coloring.addSketch() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        return
    }
    Box(Modifier.fillMaxSize()) {
        content()
        SnipTrail { coloring.snipTrail } // M14: the Snip swipe going on
        coloring.blocked?.let { why ->
            BlockedQuestion(why, coloring.blockedLayer, onFix = { coloring.answerBlocked(true) }, onNo = { coloring.answerBlocked(false) })
        }
        ColoringLayerSheets(coloring) // M16: a layer's small menu, and "Remove this layer?"
    }
    LaunchedEffect(coloring) {
        // after the drawing screen's own start (its default brush), a frame on
        withFrameNanos { }
        coloring.opened()
        snapshotFlow { coloring.wanted() }.collect { coloring.follow(it) }
    }
    // polish: two fingers tapped undo (or redo) as the Undo and Redo buttons do
    LaunchedEffect(coloring) {
        val before = coloring.noticeId
        snapshotFlow { coloring.noticeId }.collect { if (it != null && it != before) coloring.noticeSeen() }
    }
    DisposableEffect(coloring) { onDispose { coloring.closed() } }
}

/** A coloring picture's bar (nothing for an ordinary drawing): a column, or a strip if [horizontal]. */
@Composable
internal fun ColoringBar(coloring: KidColoring, modifier: Modifier = Modifier, horizontal: Boolean = false) {
    val picture = coloring.picture ?: return
    // M16: a button for each layer as they lie now (his added ones too), dragged to move, and New layer
    ColoringLayersPanel(
        slots = picture.slots,
        currentId = picture.currentId,
        role = picture.current,
        filling = coloring.filling,
        stayInside = coloring.stayInsideSwitch,
        paint = rgbColor(coloring.paintColor),
        onPick = coloring::pickLayer,
        onEye = coloring::toggleEyeOf,
        onFill = coloring::fill,
        onStayInside = coloring::toggleStayInside,
        onMagic = coloring::magic, // M7
        snipping = coloring.snipping, // M14
        onSnip = coloring::toggleSnip, // M14
        modifier = modifier,
        horizontal = horizontal,
        onMove = coloring::moveLayer,
        onMenu = coloring::openLayerMenu,
        onAdd = coloring::addLayer,
        canAdd = picture.canAdd,
    )
}

/**
 * Polish: a coloring picture's bar as one strip, centred, for the drawing screen's bottom column
 * while the tablet is upright (nothing for an ordinary drawing).
 */
@Composable
internal fun ColoringStrip(coloring: KidColoring) {
    if (coloring.picture == null) return
    Column {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ColoringBar(coloring, horizontal = true)
        }
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * The layer buttons (M8: four, with the Sketch), top to bottom as the layers lie, each with its
 * eye; then Fill (on Color and Background) and the Stay inside switch (on Color). [layers]: the
 * buttons there are (a picture without its Sketch yet has three). M16: the picture's own layers
 * only, in their first order, as [ColoringLayersPanel] shows them (no New layer, no dragging).
 */
@Composable
internal fun ColoringPanel(
    current: ColoringLayer?,
    hidden: Set<ColoringLayer>,
    filling: Boolean,
    stayInside: Boolean,
    paint: Color,
    onPick: (ColoringLayer) -> Unit,
    onEye: (ColoringLayer) -> Unit,
    onFill: () -> Unit,
    onStayInside: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    layers: List<ColoringLayer> = ColoringLayer.entries, // M8
    onMagic: (() -> Unit)? = null, // M7: Magic!, on the Color layer (none: not shown)
    snipping: Boolean = false, // M14: Snip chosen
    onSnip: (() -> Unit)? = null, // M14: Snip, on the Outline (none: not shown)
) {
    // (each layer known by a made-up id: its place in the enum, from 1)
    val slots = layers.map { ColoringSlot(it.ordinal.toULong() + 1uL, it, it.label, shown = it !in hidden) }
    fun kind(id: ULong) = slots.firstOrNull { it.id == id }?.kind
    ColoringLayersPanel(
        slots = slots,
        currentId = slots.firstOrNull { it.kind == current }?.id,
        role = current,
        filling = filling,
        stayInside = stayInside,
        paint = paint,
        onPick = { id -> kind(id)?.let(onPick) },
        onEye = { id -> kind(id)?.let(onEye) },
        onFill = onFill,
        onStayInside = onStayInside,
        modifier = modifier,
        horizontal = horizontal,
        onMagic = onMagic,
        snipping = snipping,
        onSnip = onSnip,
    )
}

/** M16: a layer button being dragged: its layer, where it started in the bar, and how far it has gone. */
private class LayerDrag(val id: ULong, val from: Int) {
    /** Pixels along the bar (down the column, along the strip). */
    var moved by mutableFloatStateOf(0f)

    /** Pixels gone in all (back and forth): held still, it is the small menu instead. */
    var travel = 0f
}

/**
 * The layer buttons ([slots], top to bottom as the layers lie; [currentId] chosen), each with its
 * eye; M16: then New layer ([onAdd]; greyed unless [canAdd]); then Fill (on Color and Background,
 * and a layer he added) and the Stay inside switch, as [role] (what the chosen layer is) has them.
 * A column (beside the canvas, the tablet lying down), its buttons shorter where the height is
 * short (down to 56dp, then it scrolls); or if [horizontal] a strip left to right (along the
 * bottom, the tablet upright), with the tools on a second row where the width is short.
 *
 * M16: a layer's button held a moment and dragged along the bar moves its layer ([onMove], to its
 * new place, top first), the others standing aside as it goes; held and let go without moving, it
 * opens its small menu ([onMenu]). A tap (one that drifts a little too) only chooses it.
 */
@Composable
internal fun ColoringLayersPanel(
    slots: List<ColoringSlot>,
    currentId: ULong?,
    role: ColoringLayer?,
    filling: Boolean,
    stayInside: Boolean,
    paint: Color,
    onPick: (ULong) -> Unit,
    onEye: (ULong) -> Unit,
    onFill: () -> Unit,
    onStayInside: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    onMagic: (() -> Unit)? = null, // M7: Magic!, on a colour layer (none: not shown)
    snipping: Boolean = false, // M14: Snip chosen
    onSnip: (() -> Unit)? = null, // M14: Snip, on the Outline (none: not shown)
    onMove: ((ULong, Int) -> Unit)? = null, // M16: none: the buttons don't move
    onMenu: ((ULong) -> Unit)? = null, // M16: none: no menu
    onAdd: (() -> Unit)? = null, // M16: New layer (none: not shown)
    canAdd: Boolean = true, // M16
) {
    val fill = ColoringRules.fillOffered(role)
    val stay = ColoringRules.stayInsideOffered(role)
    val magic = onMagic != null && ColoringRules.magicOffered(role) // M7
    val snip = onSnip != null && ColoringRules.snipOffered(role) // M14
    // M16: the drag going on, and where its button would land now
    var drag by remember { mutableStateOf<LayerDrag?>(null) }
    val density = LocalDensity.current
    val pitchDp = if (horizontal) ColoringBarSizes.STRIP_LAYER + ColoringBarSizes.STRIP_INNER_GAP + ColoringBarSizes.STRIP_EYE + ColoringBarSizes.GAP else 0f
    val draggable = onMove != null || onMenu != null
    // a layer's button and its eye, side by side ([pitch]: the bar's step from one to the next, in pixels)
    val layerRows: @Composable (Dp, Dp, Float) -> Unit = { width, height, pitch ->
        val now = drag?.takeIf { it.from in slots.indices && slots[it.from].id == it.id }
        val target = now?.let { ColoringRules.dropIndex(it.from, it.moved, pitch, slots.size) }
        val shown = if (now != null && target != null) ColoringRules.moved(slots, now.from, target) else slots
        for (slot in shown) {
            key(slot.id) {
                val dragging = now?.id == slot.id
                val shift = if (dragging && now != null && target != null) now.moved - (target - now.from) * pitch else 0f
                val gestures = if (!draggable) Modifier else Modifier.layerDrag(
                    slot = slot,
                    horizontal = horizontal,
                    slots = slots,
                    start = { drag = it },
                    end = { d ->
                        drag = null
                        if (d != null) {
                            val to = ColoringRules.dropIndex(d.from, d.moved, pitch, slots.size)
                            if (d.travel < with(density) { MENU_STILL.toPx() }) onMenu?.invoke(d.id)
                            else if (to != d.from) onMove?.invoke(d.id, to)
                        }
                    },
                    current = { drag },
                )
                Row(
                    Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                        if (horizontal) translationX = shift else translationY = shift
                        // (not scaled: the drag's own moves are read through this layer)
                        if (dragging) alpha = 0.85f
                    },
                    horizontalArrangement = Arrangement.spacedBy(if (horizontal) STRIP_INNER_GAP else ColoringBarSizes.GAP.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val chosen = currentId == slot.id
                    ColoringButton(slot.label, selected = chosen, faded = !slot.shown, width = width, height = height, onClick = { onPick(slot.id) }, gestures = gestures) { ink ->
                        if (slot.kind != null) drawLayerIcon(slot.kind, ink, paint, chosen = chosen) else drawAddedLayer(ink, paint) // M16
                    }
                    EyeButton(slot.label, shown = slot.shown, height = height) { onEye(slot.id) }
                }
            }
        }
    }
    if (horizontal) {
        // polish: the strip, for a tablet held upright
        BoxWithConstraints(modifier) {
            val toolWidths = listOfNotNull(STRIP_FILL.value.takeIf { fill }, STRIP_STAY_INSIDE.value.takeIf { stay }, STRIP_MAGIC.value.takeIf { magic }, STRIP_SNIP.value.takeIf { snip }) // M14: snip
            // M16: New layer, beside the layers, counted with them
            val oneRow = ColoringBarSizes.stripOneRow(maxWidth.value - (if (onAdd != null) STRIP_ADD.value + ColoringBarSizes.GAP else 0f), slots.size, toolWidths) // M8
            val tools: @Composable (Boolean) -> Unit = { divider ->
                if (divider && (fill || stay || magic || snip)) Box(Modifier.width(2.dp).height(56.dp).background(Kid.Line))
                if (fill) ColoringButton("Fill", selected = filling, width = STRIP_FILL, onClick = onFill) { ink -> drawBucket(ink, paint) }
                if (stay) {
                    ColoringButton("Stay inside", selected = ColoringRules.stayInsideShownOn(filling, stayInside), width = STRIP_STAY_INSIDE, onClick = onStayInside) { ink -> drawStayInside(ink, paint) }
                }
                if (magic && onMagic != null) { // M7
                    ColoringButton("Magic!", selected = false, width = STRIP_MAGIC, onClick = onMagic) { ink -> drawMagicWand(ink, paint) }
                }
                if (snip && onSnip != null) { // M14
                    ColoringButton("Snip", selected = snipping, width = STRIP_SNIP, onClick = onSnip) { ink -> drawScissors(ink, paint) }
                }
            }
            KidPanel {
                Column(verticalArrangement = Arrangement.spacedBy(ColoringBarSizes.GAP.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(ColoringBarSizes.GAP.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        layerRows(STRIP_LAYER_WIDTH, 72.dp, with(density) { pitchDp.dp.toPx() })
                        if (onAdd != null) AddLayerButton(canAdd, STRIP_ADD, 72.dp, onAdd) // M16
                        if (oneRow) tools(true)
                    }
                    // M8: four layers leave the tools too little room on a narrow screen: a row of their own
                    if (!oneRow && (fill || stay || magic || snip)) { // M14: snip
                        Row(horizontalArrangement = Arrangement.spacedBy(ColoringBarSizes.GAP.dp), verticalAlignment = Alignment.CenterVertically) { tools(false) }
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(modifier) {
        // M8: the buttons as tall as fit the height (the layers', and room for the tools'); M16: and New layer's
        val rows = slots.size + (if (onAdd != null) 1 else 0) + COLUMN_TOOL_ROWS + (if (magic) 1 else 0)
        val rowHeight = ColoringBarSizes.buttonHeight(maxHeight.value, rows).dp
        KidPanel {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ColoringBarSizes.GAP.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                layerRows(132.dp, rowHeight, with(density) { (rowHeight + ColoringBarSizes.GAP.dp).toPx() })
                if (onAdd != null) AddLayerButton(canAdd, 194.dp, rowHeight, onAdd) // M16
                if (fill || stay || magic || snip) { // M14: snip
                    Box(Modifier.width(194.dp).height(2.dp).background(Kid.Line))
                }
                if (fill) {
                    ColoringButton("Fill", selected = filling, width = 194.dp, height = rowHeight, onClick = onFill) { ink -> drawBucket(ink, paint) }
                }
                if (stay) {
                    // on: filled with the accent, as a chosen tool is
                    ColoringButton("Stay inside", selected = ColoringRules.stayInsideShownOn(filling, stayInside), width = 194.dp, height = rowHeight, onClick = onStayInside) { ink -> drawStayInside(ink, paint) }
                }
                if (magic && onMagic != null) { // M7
                    ColoringButton("Magic!", selected = false, width = 194.dp, height = rowHeight, onClick = onMagic) { ink -> drawMagicWand(ink, paint) }
                }
                if (snip && onSnip != null) { // M14
                    ColoringButton("Snip", selected = snipping, width = 194.dp, height = rowHeight, onClick = onSnip) { ink -> drawScissors(ink, paint) }
                }
            }
        }
    }
}

/**
 * M16: a layer's button held a moment, then dragged along the bar ([horizontal] or down it):
 * [start] as it is picked up, [end] as it is let go (null:
 * the drag was called off). A tap, or a short press that drifts, is left to the button's click.
 */
private fun Modifier.layerDrag(
    slot: ColoringSlot,
    horizontal: Boolean,
    slots: List<ColoringSlot>,
    start: (LayerDrag) -> Unit,
    end: (LayerDrag?) -> Unit,
    current: () -> LayerDrag?,
): Modifier = composed {
    val list by rememberUpdatedState(slots)
    val onStart by rememberUpdatedState(start)
    val onEnd by rememberUpdatedState(end)
    val now by rememberUpdatedState(current)
    pointerInput(slot.id, horizontal) {
        detectDragGesturesAfterLongPress(
            onDragStart = { onStart(LayerDrag(slot.id, list.indexOfFirst { it.id == slot.id })) },
            onDragEnd = { onEnd(now()?.takeIf { it.id == slot.id }) },
            onDragCancel = { onEnd(null) },
            onDrag = { change, amount ->
                change.consume()
                now()?.takeIf { it.id == slot.id }?.let {
                    it.moved += if (horizontal) amount.x else amount.y
                    it.travel += amount.getDistance()
                }
            },
        )
    }
}

/** M16: New layer: a "+" (greyed, saying the bar is full, once there are [ColoringRules.MOST_LAYERS]). */
@Composable
private fun AddLayerButton(canAdd: Boolean, width: Dp, height: Dp, onClick: () -> Unit) {
    ColoringButton(if (canAdd) ADD_LABEL else ADD_FULL_LABEL, selected = false, width = width, height = height, faded = !canAdd, greyed = !canAdd, onClick = onClick) { ink ->
        drawPlus(ink)
    }
}

/** M16: the New layer button's words, and while the bar is full. */
internal const val ADD_LABEL = "New layer"
internal const val ADD_FULL_LABEL = "Full (8)"

/** M16: how little a held button may move and still open its menu when let go. */
private val MENU_STILL = 16.dp

/** M16: New layer's width on the strip. */
private val STRIP_ADD = 104.dp

/** A layer button's width on the strip (with its eye beside it). */
private val STRIP_LAYER_WIDTH = ColoringBarSizes.STRIP_LAYER.dp

/** The gap between a layer button and its eye on the strip. */
private val STRIP_INNER_GAP = ColoringBarSizes.STRIP_INNER_GAP.dp

/** Fill's and Stay inside's widths on the strip. */
private val STRIP_FILL = 96.dp
private val STRIP_STAY_INSIDE = 112.dp
private val STRIP_MAGIC = 88.dp // M7
private val STRIP_SNIP = 88.dp // M14

/** The tool buttons the column keeps room for under the layers (Fill and Stay inside; one more as buttons are added). */
private const val COLUMN_TOOL_ROWS = 2

/** A big button as the kid screens have them (see KidToolButton), its picture drawn by [icon] in the ink given. */
@Composable
internal fun ColoringButton(
    label: String,
    selected: Boolean,
    width: Dp,
    height: Dp = 72.dp,
    faded: Boolean = false,
    greyed: Boolean = false, // M16: shown as not usable now (still tapped, to say why)
    gestures: Modifier = Modifier, // M16: a layer's button held and dragged (after its click, so a hold isn't a tap too)
    onClick: () -> Unit,
    icon: DrawScope.(Color) -> Unit,
) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else if (greyed) Kid.Ink.copy(alpha = 0.45f) else Kid.Ink
    val isOn = selected
    Column(
        Modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(fill)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .then(gestures)
            .semantics { this.selected = isOn }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // (M8: a smaller picture on a shorter button, so its label still fits)
        Canvas(Modifier.size(min(height * 0.5f, height - 36.dp)).alpha(if (faded) 0.35f else 1f)) { icon(ink) }
        Spacer(Modifier.height(2.dp))
        Text(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A layer's eye ([label]: its layer's name): open while it shows, shut while it is hidden. */
@Composable
private fun EyeButton(label: String, shown: Boolean, height: Dp = 72.dp, onClick: () -> Unit) {
    val words = if (shown) "Hide $label" else "Show $label"
    Box(
        Modifier.size(width = 56.dp, height = height).clip(RoundedCornerShape(18.dp)).background(Kid.Button)
            .clickable(role = Role.Button, onClickLabel = words, onClick = onClick)
            .semantics { contentDescription = words },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp).alpha(if (shown) 1f else 0.6f)) { drawEye(Kid.Ink, shown) }
    }
}

/** "This layer is hidden" (or locked): show (unlock) it, or not now. */
@Composable
private fun BlockedQuestion(why: CanvasViewModel.Blocked, layer: String, onFix: () -> Unit, onNo: () -> Unit) {
    val name = layer.ifBlank { "This" }
    val (said, fix) = when (why) {
        CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> "The $name layer is hidden." to "Show it"
        CanvasViewModel.Blocked.LOCKED -> "The $name layer is locked." to "Unlock it"
        else -> "This layer can't be painted on." to null
    }
    KidSheet(onDismiss = onNo) {
        Text(said, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (fix != null) KidWideButton(fix, null, Kid.Accent, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onFix)
            KidWideButton(if (fix != null) "Not now" else "OK", null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

// ---- the pictures on the buttons ----

private fun DrawScope.line(width: Float = size.width * 0.075f) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** A five-pointed star filling the middle of the space. */
private fun DrawScope.star(): Path {
    val c = Offset(size.width / 2f, size.height * 0.54f)
    val outer = size.minDimension * 0.46f
    val inner = outer * 0.45f
    return Path().apply {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val a = -PI / 2 + i * PI / 5
            val p = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        close()
    }
}

/** Outline: a star's lines; Sketch: a star roughed out in blue; Color: the star coloured in; Background: a sky, a sun and a hill. */
private fun DrawScope.drawLayerIcon(which: ColoringLayer, ink: Color, paint: Color, chosen: Boolean = false) {
    when (which) {
        ColoringLayer.OUTLINE -> drawPath(star(), ink, style = line())
        ColoringLayer.SKETCH -> drawSketchIcon(ink, chosen) // M8
        ColoringLayer.COLOR -> {
            val s = star()
            drawPath(s, paint)
            drawPath(s, ink, style = line())
        }
        ColoringLayer.BACKGROUND -> {
            val w = size.width
            val h = size.height
            val box = Size(w * 0.9f, h * 0.8f)
            val at = Offset(w * 0.05f, h * 0.1f)
            drawRect(Color(0xFF9FD3FA), at, box)
            drawCircle(Color(0xFFFFD43B), w * 0.13f, Offset(w * 0.72f, h * 0.32f))
            val hill = Path().apply {
                moveTo(at.x, h * 0.9f)
                quadraticTo(w * 0.35f, h * 0.35f, at.x + box.width, h * 0.75f)
                lineTo(at.x + box.width, h * 0.9f)
                close()
            }
            drawPath(hill, Color(0xFF37B24D))
            drawRect(ink, at, box, style = line(w * 0.06f))
        }
    }
}

/** M16: a layer he added: a sheet of paper with a splash of the paint on it. */
private fun DrawScope.drawAddedLayer(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val at = Offset(w * 0.16f, h * 0.10f)
    val box = Size(w * 0.68f, h * 0.80f)
    drawRect(Color.White, at, box)
    drawCircle(paint, w * 0.20f, Offset(w * 0.50f, h * 0.52f))
    drawRect(ink, at, box, style = line(w * 0.07f))
}

/** M16: New layer's "+". */
private fun DrawScope.drawPlus(ink: Color) {
    val w = size.width
    val h = size.height
    val thick = w * 0.13f
    drawLine(ink, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.86f), strokeWidth = thick, cap = StrokeCap.Round)
    drawLine(ink, Offset(w * 0.14f, h * 0.5f), Offset(w * 0.86f, h * 0.5f), strokeWidth = thick, cap = StrokeCap.Round)
}

/** Fill: a tipped bucket with paint pouring from it. */
private fun DrawScope.drawBucket(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val bucket = Path().apply {
        moveTo(w * 0.18f, h * 0.30f)
        lineTo(w * 0.62f, h * 0.30f)
        lineTo(w * 0.56f, h * 0.82f)
        lineTo(w * 0.24f, h * 0.82f)
        close()
    }
    drawPath(bucket, ink, style = line())
    // the paint, over the brim and down in a drop
    drawLine(paint, Offset(w * 0.62f, h * 0.30f), Offset(w * 0.80f, h * 0.48f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
    drawCircle(paint, w * 0.11f, Offset(w * 0.82f, h * 0.74f))
}

/** Stay inside: a ring of lines with the paint kept inside it. */
internal fun DrawScope.drawStayInside(ink: Color, paint: Color) {
    val c = Offset(size.width / 2f, size.height / 2f)
    drawCircle(paint, size.minDimension * 0.30f, c)
    drawCircle(ink, size.minDimension * 0.42f, c, style = line())
}

/** An eye, open or shut (a line across). */
private fun DrawScope.drawEye(ink: Color, open: Boolean) {
    val w = size.width
    val h = size.height
    val eye = Path().apply {
        moveTo(w * 0.06f, h * 0.5f)
        quadraticTo(w * 0.5f, h * 0.05f, w * 0.94f, h * 0.5f)
        quadraticTo(w * 0.5f, h * 0.95f, w * 0.06f, h * 0.5f)
        close()
    }
    drawPath(eye, ink, style = line())
    drawCircle(ink, w * 0.13f, Offset(w * 0.5f, h * 0.5f))
    if (!open) drawLine(ink, Offset(w * 0.12f, h * 0.12f), Offset(w * 0.88f, h * 0.88f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
}
