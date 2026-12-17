package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    ColoringPanel(
        current = picture.current,
        hidden = ColoringLayer.entries.filter { picture.layer(it)?.visible == false }.toSet(), // M8: ?. (no Sketch yet)
        filling = coloring.filling,
        stayInside = coloring.stayInsideSwitch,
        paint = rgbColor(coloring.paintColor),
        onPick = coloring::pick,
        onEye = coloring::toggleEye,
        onFill = coloring::fill,
        onStayInside = coloring::toggleStayInside,
        onMagic = coloring::magic, // M7
        snipping = coloring.snipping, // M14
        onSnip = coloring::toggleSnip, // M14
        modifier = modifier,
        horizontal = horizontal,
        layers = picture.layers, // M8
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
 * eye; then Fill (on Color and Background) and the Stay inside switch (on Color). A column (beside
 * the canvas, the tablet lying down), its buttons shorter where the height is short (down to 56dp,
 * then it scrolls); or if [horizontal] a strip left to right (along the bottom, the tablet
 * upright), with the tools on a second row where the width is short (scrolling only if a screen
 * is narrower still). [layers]: the buttons there are (a picture without its Sketch yet has three).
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
    val fill = ColoringRules.fillOffered(current)
    val stay = ColoringRules.stayInsideOffered(current)
    val magic = onMagic != null && ColoringRules.magicOffered(current) // M7
    val snip = onSnip != null && ColoringRules.snipOffered(current) // M14
    // a layer's button and its eye, side by side
    val layerButtons: @Composable (ColoringLayer, Dp, Dp) -> Unit = { which, width, height ->
        Row(horizontalArrangement = Arrangement.spacedBy(if (horizontal) STRIP_INNER_GAP else ColoringBarSizes.GAP.dp), verticalAlignment = Alignment.CenterVertically) {
            ColoringButton(which.label, selected = current == which, faded = which in hidden, width = width, height = height, onClick = { onPick(which) }) { ink ->
                drawLayerIcon(which, ink, paint, chosen = current == which)
            }
            EyeButton(which, shown = which !in hidden, height = height) { onEye(which) }
        }
    }
    if (horizontal) {
        // polish: the strip, for a tablet held upright
        BoxWithConstraints(modifier) {
            val toolWidths = listOfNotNull(STRIP_FILL.value.takeIf { fill }, STRIP_STAY_INSIDE.value.takeIf { stay }, STRIP_MAGIC.value.takeIf { magic }, STRIP_SNIP.value.takeIf { snip }) // M14: snip
            val oneRow = ColoringBarSizes.stripOneRow(maxWidth.value, layers.size, toolWidths) // M8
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
                        for (which in layers) layerButtons(which, STRIP_LAYER_WIDTH, 72.dp)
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
        // M8: the buttons as tall as fit the height (the layers', and room for the tools')
        val rowHeight = ColoringBarSizes.buttonHeight(maxHeight.value, layers.size + COLUMN_TOOL_ROWS + (if (magic) 1 else 0)).dp
        KidPanel {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ColoringBarSizes.GAP.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (which in layers) layerButtons(which, 132.dp, rowHeight)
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
    onClick: () -> Unit,
    icon: DrawScope.(Color) -> Unit,
) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        Modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(fill)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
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

/** A layer's eye: open while it shows, shut while it is hidden. */
@Composable
private fun EyeButton(which: ColoringLayer, shown: Boolean, height: Dp = 72.dp, onClick: () -> Unit) {
    val words = if (shown) "Hide ${which.label}" else "Show ${which.label}"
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
