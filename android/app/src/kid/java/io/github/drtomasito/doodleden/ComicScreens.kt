package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

// Milestone 11, comic pages: the layout chooser (over the home screen), the comic's bar on the
// drawing screen (Bubble and Fill), the bubble tray, putting a bubble down, and the gallery's badge.
// The composables take plain state and lambdas (KidComic's), so the tests can show them.

/** The home screen's colour for "New comic", and the gallery's Comic badge. */
internal val ComicFill = Color(0xFFD6336C)

// ---- making a comic page ----

/** The layout chooser while "New comic" is asked for, and a busy sign while its page is made (over the home screen). */
@Composable
internal fun ComicChooserFlow(comic: KidComic, opening: Boolean) {
    val root = LocalView.current.rootView
    if (comic.choosing) {
        ComicChooser(
            startWide = root.width >= root.height,
            onPick = { layout, wide -> comic.start(layout, wide, root.width, root.height) },
            onClose = comic::cancelChoosing,
        )
    }
    if (comic.making && !opening) KidBusy("Making your comic page…")
}

/**
 * Pick a comic page: wide (lying down) or tall (standing up), starting as the tablet is held, and
 * one of the layouts as a big picture tile; tapping a tile makes the page.
 */
@Composable
internal fun ComicChooser(startWide: Boolean, onPick: (ComicLayout, Boolean) -> Unit, onClose: () -> Unit) {
    var wide by remember { mutableStateOf(startWide) }
    KidSheet(onDismiss = onClose, maxWidth = 760.dp) {
        Text("Pick your comic page", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ColoringButton("Wide page", selected = wide, width = 150.dp, height = 72.dp, onClick = { wide = true }) { ink -> drawPageShape(ink, wide = true) }
            ColoringButton("Tall page", selected = !wide, width = 150.dp, height = 72.dp, onClick = { wide = false }) { ink -> drawPageShape(ink, wide = false) }
        }
        for (row in ComicLayout.entries.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (layout in row) LayoutTile(layout, wide) { onPick(layout, wide) }
            }
        }
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), height = 64.dp, onClick = onClose)
    }
}

/** One layout: a white page with its panels, and its name under it. */
@Composable
private fun LayoutTile(layout: ComicLayout, wide: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(TILE_WIDTH).clip(RoundedCornerShape(20.dp)).background(Kid.Button)
            .clickable(role = Role.Button, onClickLabel = layout.label, onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(TILE_WIDTH - 20.dp, 96.dp)) { drawLayout(layout, wide, Kid.Ink) }
        Text(layout.label, color = Kid.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private val TILE_WIDTH: Dp = 180.dp

/** [layout] as a little page (wide or tall), fitted in the middle: white, its panels' borders in [ink]. */
private fun DrawScope.drawLayout(layout: ComicLayout, wide: Boolean, ink: Color) {
    val ratio = if (wide) 1.5f else 1f / 1.5f
    val pw = min(size.width, size.height * ratio)
    val ph = pw / ratio
    val left = (size.width - pw) / 2f
    val top = (size.height - ph) / 2f
    drawRect(Color.White, Offset(left, top), Size(pw, ph))
    drawRect(ink.copy(alpha = 0.35f), Offset(left, top), Size(pw, ph), style = Stroke(1.dp.toPx()))
    val m = min(pw, ph) * 0.06f
    val g = min(pw, ph) * 0.05f
    for (u in ComicPages.unitPanels(layout, wide)) {
        val l = left + m + u.left * (pw - 2 * m) + if (u.left > 0f) g / 2 else 0f
        val t = top + m + u.top * (ph - 2 * m) + if (u.top > 0f) g / 2 else 0f
        val r = left + m + u.right * (pw - 2 * m) - if (u.right < 1f) g / 2 else 0f
        val b = top + m + u.bottom * (ph - 2 * m) - if (u.bottom < 1f) g / 2 else 0f
        drawRect(ink, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
    }
}

/** A page lying down or standing up, for the Wide page and Tall page buttons. */
private fun DrawScope.drawPageShape(ink: Color, wide: Boolean) {
    val w = size.width
    val h = size.height
    val (pw, ph) = if (wide) w * 0.9f to h * 0.6f else w * 0.6f to h * 0.9f
    drawRoundRect(Color.White, Offset((w - pw) / 2, (h - ph) / 2), Size(pw, ph), CornerRadius(w * 0.05f))
    drawRoundRect(ink, Offset((w - pw) / 2, (h - ph) / 2), Size(pw, ph), CornerRadius(w * 0.05f), style = Stroke(w * 0.07f))
}

/** A new comic page's layers made before the drawing screen shows (so making them is no undo step); then [content], with the bubble tray and the bubble being put down over it. */
@Composable
internal fun ComicGate(comic: KidComic, content: @Composable () -> Unit) {
    if (comic.setupPending) {
        LaunchedEffect(Unit) { comic.finishSetup() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        return
    }
    Box(Modifier.fillMaxSize()) {
        content()
        if (comic.placing != null) BubblePlacer(comic)
        if (comic.bubbleTray) {
            BubbleTray(comic.bubbleSize, onSize = comic::chooseSize, onPick = comic::pickBubble, onClose = comic::closeBubbles)
        }
    }
    LaunchedEffect(comic) {
        // after the drawing screen's own start (its brush), and the coloring's
        withFrameNanos { }
        withFrameNanos { }
        comic.opened()
    }
    // two fingers tapped undo (or redo) as the Undo and Redo buttons do
    LaunchedEffect(comic) {
        val before = comic.noticeId
        snapshotFlow { comic.noticeId }.collect { if (it != null && it != before) comic.noticeSeen() }
    }
    DisposableEffect(comic) { onDispose { comic.closed() } }
}

// ---- the comic's bar ----

/** A comic page's bar (nothing on any other drawing): Bubble and Fill, a column, or a row if [horizontal]. */
@Composable
internal fun ComicBar(comic: KidComic, modifier: Modifier = Modifier, horizontal: Boolean = false) {
    if (!comic.isComic) return
    ComicPanel(
        bubbling = comic.bubbleTray || comic.placing != null,
        filling = comic.filling,
        paint = rgbColor(comic.paintColor),
        horizontal = horizontal,
        onBubble = comic::openBubbles,
        onFill = comic::fill,
        modifier = modifier,
    )
}

/** Bubble and Fill, in a panel. */
@Composable
internal fun ComicPanel(
    bubbling: Boolean,
    filling: Boolean,
    paint: Color,
    horizontal: Boolean,
    onBubble: () -> Unit,
    onFill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons: @Composable () -> Unit = {
        ColoringButton("Bubble", selected = bubbling, width = 112.dp, height = 80.dp, onClick = onBubble) { ink -> drawBubbleIcon(ink) }
        ColoringButton("Fill", selected = filling, width = 112.dp, height = 80.dp, onClick = onFill) { ink -> drawBucketIcon(ink, paint) }
    }
    KidPanel(modifier) {
        if (horizontal) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
        }
    }
}

// ---- bubbles ----

/** Pick a bubble (Talk, Think, Shout, each shown as it looks) and how big it is. */
@Composable
internal fun BubbleTray(size: BubbleSize, onSize: (BubbleSize) -> Unit, onPick: (BubbleKind) -> Unit, onClose: () -> Unit) {
    KidSheet(onDismiss = onClose, maxWidth = 720.dp) {
        Text("Pick a bubble", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (kind in BubbleKind.entries) BubbleTile(kind) { onPick(kind) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (s in BubbleSize.entries) {
                ColoringButton(s.label, selected = s == size, width = 120.dp, height = 72.dp, onClick = { onSize(s) }) { ink ->
                    val r = this.size.minDimension * (0.18f + 0.30f * (s.ordinal / 2f))
                    drawCircle(Color.White, r)
                    drawCircle(ink, r, style = Stroke(this.size.minDimension * 0.07f))
                }
            }
        }
        Text("Then tap your page where it goes. Write in it with your pen!", color = Kid.Ink.copy(alpha = 0.75f), fontSize = 18.sp, textAlign = TextAlign.Center)
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), height = 64.dp, onClick = onClose)
    }
}

/** One bubble to pick: as it looks, its name under it. */
@Composable
private fun BubbleTile(kind: BubbleKind, onClick: () -> Unit) {
    Column(
        Modifier.width(180.dp).clip(RoundedCornerShape(20.dp)).background(Kid.Button)
            .clickable(role = Role.Button, onClickLabel = kind.label, onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(160.dp, 110.dp)) { drawBubbleSample(kind) }
        Text(kind.label, color = Kid.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/** [kind]'s bubble filling this space, as it is put on the page. */
private fun DrawScope.drawBubbleSample(kind: BubbleKind) {
    val w = size.width.toInt().coerceAtLeast(8)
    val h = size.height.toInt().coerceAtLeast(8)
    val place = Bubbles.place(kind, BubbleSize.BIG, ComicPoint(w / 2f, h * 0.35f), listOf(ComicRect(0f, 0f, w.toFloat(), h.toFloat())), w, h) ?: return
    drawIntoCanvas { c ->
        drawBubble(c.nativeCanvas, Bubbles.shape(place), 2.5.dp.toPx(), ComicPages.WHITE, ComicPages.BLACK) { Offset(it.x, it.y) }
    }
}

/**
 * The bubble waiting to be put down: a tap on the page puts it there; held and dragged, it
 * follows the pen (shown where it would go) and is put down where the pen lifts. A note on top
 * says so, with Cancel.
 */
@Composable
private fun BubblePlacer(comic: KidComic) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var at by remember { mutableStateOf<Offset?>(null) }
    BackHandler(onBack = comic::cancelPlacing)
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        // (the touches: a box of its own, beside the note, so the note's Cancel is tapped as any button)
        Box(
            Modifier.fillMaxSize().pointerInput(comic) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    at = down.position
                    while (true) {
                        val event = awaitPointerEvent()
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        at = c.position
                    }
                    val last = at
                    at = null
                    if (last != null) comic.put(last + origin)
                }
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val p = at ?: return@Canvas
                val place = comic.placeFor(p + origin) ?: return@Canvas
                drawIntoCanvas { c ->
                    drawBubble(c.nativeCanvas, Bubbles.shape(place), 3.dp.toPx(), GHOST_WHITE, ComicPages.BLACK) { comic.toWindow(it) - origin }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
                .clip(RoundedCornerShape(24.dp)).background(Kid.Bar).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(Modifier.size(48.dp)) { Canvas(Modifier.fillMaxSize()) { drawBubbleIcon(Kid.Ink) } }
            Text("Tap your page where the bubble goes", color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            KidWideButton("Cancel", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(170.dp), height = 64.dp, onClick = comic::cancelPlacing)
        }
    }
}

/** The bubble shown where it would go, a little see-through. */
private const val GHOST_WHITE = 0xE6FFFFFF.toInt()

// ---- the gallery's badge ----

/** "Comic", on a comic page's card. */
@Composable
internal fun ComicBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.padding(10.dp).clip(RoundedCornerShape(14.dp)).background(ComicFill).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(22.dp)) { drawBubbleIcon(Color.White, fill = ComicFill) }
        Spacer(Modifier.width(6.dp))
        Text("Comic", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

// ---- pictures ----

/** A speech bubble: an oval with a tail, its edge in [ink]. */
internal fun DrawScope.drawBubbleIcon(ink: Color, fill: Color = Color.White) {
    val w = size.width
    val h = size.height
    val line = w * 0.08f
    val bubble = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(w * 0.08f, h * 0.14f, w * 0.92f, h * 0.70f))
    }
    val tail = Path().apply {
        moveTo(w * 0.34f, h * 0.60f)
        lineTo(w * 0.24f, h * 0.90f)
        lineTo(w * 0.52f, h * 0.66f)
        close()
    }
    val both = Path().apply { op(bubble, tail, androidx.compose.ui.graphics.PathOperation.Union) }
    drawPath(both, fill)
    drawPath(both, ink, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A paint bucket pouring [paint]. */
private fun DrawScope.drawBucketIcon(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val line = w * 0.075f
    val bucket = Path().apply {
        moveTo(w * 0.16f, h * 0.30f)
        lineTo(w * 0.66f, h * 0.30f)
        lineTo(w * 0.58f, h * 0.86f)
        lineTo(w * 0.24f, h * 0.86f)
        close()
    }
    drawPath(bucket, Color.White)
    drawPath(bucket, ink, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawOval(paint, Offset(w * 0.16f, h * 0.22f), Size(w * 0.50f, h * 0.16f))
    val drop = Path().apply {
        moveTo(w * 0.80f, h * 0.36f)
        quadraticTo(w * 0.94f, h * 0.62f, w * 0.80f, h * 0.68f)
        quadraticTo(w * 0.66f, h * 0.62f, w * 0.80f, h * 0.36f)
        close()
    }
    drawPath(drop, paint)
    drawPath(drop, ink, style = Stroke(line * 0.6f))
}

/** The home screen's "New comic": a page of panels with a speech bubble. */
internal fun DrawScope.drawComicGlyph(ink: Color, paint: Color) {
    val w = size.width
    val h = size.height
    val line = w * 0.075f
    val thin = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(paint, Offset(w * 0.14f, h * 0.08f), Size(w * 0.72f, h * 0.84f), CornerRadius(w * 0.05f))
    drawRoundRect(ink, Offset(w * 0.14f, h * 0.08f), Size(w * 0.72f, h * 0.84f), CornerRadius(w * 0.05f), style = thin)
    drawLine(ink, Offset(w * 0.14f, h * 0.46f), Offset(w * 0.86f, h * 0.46f), line, StrokeCap.Round)
    drawLine(ink, Offset(w * 0.50f, h * 0.08f), Offset(w * 0.50f, h * 0.46f), line, StrokeCap.Round)
    // a little speech bubble in the bottom panel
    val bubble = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(w * 0.26f, h * 0.54f, w * 0.74f, h * 0.76f))
    }
    val tail = Path().apply {
        moveTo(w * 0.40f, h * 0.72f)
        lineTo(w * 0.34f, h * 0.86f)
        lineTo(w * 0.52f, h * 0.75f)
        close()
    }
    val both = Path().apply { op(bubble, tail, androidx.compose.ui.graphics.PathOperation.Union) }
    drawPath(both, ink, style = Stroke(line * 0.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
