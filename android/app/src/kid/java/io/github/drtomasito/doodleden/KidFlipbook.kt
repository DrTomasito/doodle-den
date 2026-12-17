package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.core.AnimationPlayback

// The kid flip book's screens, over ProCraft's Animation Assist (through KidFlipEngine): the strip
// of frames above the colours, the settings, a frame's options, Save's choice of a picture or a
// movie, and the canvas held still while the flip book plays. The panels take plain values and
// callbacks, so they can be shown and tested without the engine.

/** The New flip book button's colour, and the badge's. */
internal val FlipFill = Color(0xFF7B4FD6)

private val HoldBadge = Color(0xFFFF8A1F)

// ---- on the drawing screen ----

/**
 * The flip book's strip, for the drawing screen's column above the colours: nothing on a drawing
 * that isn't a flip book. It also keeps a new flip book one if undo would take its frames away.
 */
@Composable
internal fun KidFlipStrip(flip: KidFlipEngine) {
    LaunchedEffect(flip) {
        snapshotFlow { flip.isFlipBook }.collect { if (it) flip.noticeFlipBook() else flip.keepFlipBook() }
    }
    // the drawing left: playing stops
    DisposableEffect(flip) { onDispose { flip.stopPlaying() } }
    if (!flip.isFlipBook || !flip.stripShown) return // M15: the Flip book button puts the strip away
    val count = flip.frameCount
    val state = FlipStripState(
        frames = count,
        current = flip.currentFrame,
        playing = flip.playingFrame,
        holds = flip.holds,
        aspect = flip.aspect,
        preparing = flip.smooth.preparing, // P4: Play looks pressed while "Getting ready…" shows
    )
    Column {
        FlipStrip(
            state,
            thumbnail = flip::thumbnail,
            onPlay = flip::togglePlaying,
            onFrame = flip::tapFrame,
            onAdd = flip::addFrame,
            onSettings = flip::openSettings,
        )
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * Polish: the drawing screen ([content]), once a new flip book's frames and settings are made
 * (nothing shows for that moment), so making them is no undo step.
 */
@Composable
internal fun FlipGate(flip: KidFlipEngine, content: @Composable () -> Unit) {
    if (flip.setupPending) {
        LaunchedEffect(Unit) { flip.finishSetup() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        return
    }
    content()
}

/** While the flip book plays, a touch on the canvas stops it (and paints nothing). */
@Composable
internal fun KidFlipCanvasGuard(flip: KidFlipEngine) {
    KidSmoothLayer(flip.smooth) // M10: Smooth's picture while playing, "Getting ready…" before
    if (!flip.playing) return
    val stop by rememberUpdatedState(flip::stopPlaying)
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                stop()
            }
        },
    )
}

/** The flip book's panels over the drawing screen, and "Saving…" while a movie is made. */
@Composable
internal fun KidFlipSheets(engine: KidEngine) {
    val flip = engine.flip
    when (flip.sheet) {
        FlipSheet.SETTINGS -> FlipSettingsPanel(
            pingPong = when (flip.playback) {
                AnimationPlayback.PING_PONG -> true
                AnimationPlayback.LOOP -> false
                else -> null
            },
            speed = flip.speed,
            onion = flip.onion,
            onPingPong = { flip.changePlayback(if (it) AnimationPlayback.PING_PONG else AnimationPlayback.LOOP) },
            onSpeed = flip::changeSpeed,
            onOnion = flip::changeOnion,
            smooth = flip.smooth.level, // M10
            onSmooth = flip.smooth::change, // M10
            onDone = flip::closeSettings, // polish: changed settings saved
        )
        FlipSheet.FRAME -> FrameOptionsPanel(
            number = (flip.currentFrame ?: 0) + 1,
            hold = flip.hold,
            canDelete = flip.canDelete,
            canInbetween = flip.canInbetween,
            onHold = flip::changeHold,
            onDuplicate = flip::duplicateFrame,
            onDelete = flip::askDelete,
            onInbetween = flip::inbetween,
            onDone = { flip.sheet = null },
        )
        FlipSheet.DELETE_FRAME -> DeleteFrameQuestion(onYes = flip::deleteFrame, onNo = { flip.sheet = null })
        FlipSheet.SAVE -> SaveChoice(
            onPicture = {
                flip.sheet = null
                engine.saveToPhotos()
            },
            onMovie = { flip.saveMovie(engine.appLabel) },
            onClose = { flip.sheet = null },
        )
        null -> {}
    }
    // M15: a flip book from a copy of this picture, asked first (the Flip book button, KidFlipFrom.kt)
    if (flip.from.asking) MakeFlipBookQuestion(onYes = { flip.from.fromOpen(engine::goHome) }, onNo = flip.from::notNow)
    if (flip.savingMovie) {
        // (nothing leaves the drawing while its movie is made)
        BackHandler {}
        KidBusy("Saving…")
    }
}

// ---- the strip ----

/**
 * What the strip shows: [frames] frames, the [current] one drawn on, the one [playing], each one's
 * hold, the canvas's shape, and whether playing is [preparing] (Smooth's pictures being read: Play
 * already looks pressed, and a tap stops it).
 */
internal data class FlipStripState(
    val frames: Int,
    val current: Int?,
    val playing: Int?,
    val holds: List<Int>,
    val aspect: Float,
    val preparing: Boolean = false,
)

/**
 * The strip: Play (Pause while playing), the frames (scrolling sideways, the current or playing
 * one kept in view and ringed), Add Frame and Settings.
 */
@Composable
internal fun FlipStrip(
    state: FlipStripState,
    thumbnail: (Int) -> ImageBitmap?,
    onPlay: () -> Unit,
    onFrame: (Int) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val focus = state.playing ?: state.current
    LaunchedEffect(focus, state.frames) {
        val f = focus ?: return@LaunchedEffect
        if (f !in 0 until state.frames) return@LaunchedEffect
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == f }
        val inView = item != null && item.offset >= info.viewportStartOffset && item.offset + item.size <= info.viewportEndOffset
        if (!inView) {
            val to = (f - 1).coerceAtLeast(0)
            if (state.playing != null) list.scrollToItem(to) else list.animateScrollToItem(to)
        }
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        KidPanel(Modifier.widthIn(max = 1400.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val playing = state.playing != null || state.preparing // P4
                FlipButton(if (playing) "Pause" else "Play", if (playing) PauseIcon else PlayIcon, selected = playing, onClick = onPlay)
                LazyRow(
                    Modifier.weight(1f, fill = false).height(CardHeight + 12.dp),
                    state = list,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    items(state.frames) { i ->
                        FrameCard(
                            number = i + 1,
                            picture = thumbnail(i),
                            ringed = i == focus,
                            current = state.playing == null && i == state.current,
                            hold = state.holds.getOrElse(i) { 0 },
                            aspect = state.aspect,
                            onTap = { onFrame(i) },
                        )
                    }
                }
                FlipButton("Add Frame", AddFrameIcon, width = 104.dp, onClick = onAdd)
                FlipButton("Settings", GearIcon, onClick = onSettings)
            }
        }
    }
}

private val CardHeight = 60.dp

/** A frame on the strip: its picture, its number, its hold if held; ringed when it is the one shown; ⋯ on the current one (tap it again for its options). */
@Composable
private fun FrameCard(number: Int, picture: ImageBitmap?, ringed: Boolean, current: Boolean, hold: Int, aspect: Float, onTap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    // polish: at least a 56dp touch target however tall the canvas is
    val width = (CardHeight * aspect).coerceAtLeast(48.dp)
    Box(
        Modifier.size(width + 8.dp, CardHeight + 8.dp).clip(shape)
            .background(if (ringed) Kid.Accent else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Frame $number", onClick = onTap)
            .semantics {
                contentDescription = "Frame $number"
                selected = ringed
            }
            .padding(4.dp),
    ) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)).background(Color.White)
                .border(1.5.dp, Kid.Line, RoundedCornerShape(9.dp)),
        ) {
            picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
        Text(
            "$number",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(3.dp).clip(RoundedCornerShape(8.dp))
                .background(Kid.Ink.copy(alpha = 0.7f)).padding(horizontal = 6.dp, vertical = 1.dp),
        )
        FlipBook.holdBadge(hold)?.let { badge ->
            Text(
                badge,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).clip(RoundedCornerShape(8.dp))
                    .background(HoldBadge).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        if (current) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(3.dp).size(22.dp).clip(CircleShape).background(Kid.Bar)
                    .border(1.dp, Kid.Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                KidIcon(KidGlyph.DOTS, Kid.Ink, Modifier.size(16.dp))
            }
        }
    }
}

// ---- the panels ----

/** The flip book's settings: Loop or Ping-Pong, the speed, the onion skin. [pingPong] null: neither (One Shot, set elsewhere). */
@Composable
internal fun FlipSettingsPanel(
    pingPong: Boolean?,
    speed: FlipSpeed,
    onion: OnionSkin,
    onPingPong: (Boolean) -> Unit,
    onSpeed: (FlipSpeed) -> Unit,
    onOnion: (OnionSkin) -> Unit,
    onDone: () -> Unit,
    smooth: Smooth? = null, // M10: none, no Smooth row
    onSmooth: (Smooth) -> Unit = {},
) {
    KidSheet(onDismiss = onDone) {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Flip book settings", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            SheetHeading("When it ends")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceButton("Loop", LoopIcon, pingPong == false) { onPingPong(false) }
                ChoiceButton("Ping-Pong", PingPongIcon, pingPong == true) { onPingPong(true) }
            }
            SheetHeading("Speed")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((n, s) in FlipSpeed.entries.withIndex()) ChoiceButton(s.label, speedIcon(n + 1), speed == s) { onSpeed(s) }
            }
            SheetHeading("Onion skin")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((n, o) in OnionSkin.entries.withIndex()) ChoiceButton(o.label, onionIcon(n), onion == o) { onOnion(o) }
            }
            if (smooth != null) { // M10: in-betweens while playing
                SheetHeading("Smooth")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (sm in Smooth.entries) ChoiceButton(sm.label, smoothIcon(sm.inbetweens), smooth == sm) { onSmooth(sm) }
                }
            }
            Spacer(Modifier.height(4.dp))
            KidWideButton("Done", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), onClick = onDone)
        }
    }
}

/** The current frame's options: how many times it shows, Duplicate, Delete (not the last frame), In-between (when it can). */
@Composable
internal fun FrameOptionsPanel(
    number: Int,
    hold: Int,
    canDelete: Boolean,
    canInbetween: Boolean,
    onHold: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onInbetween: () -> Unit,
    onDone: () -> Unit,
) {
    KidSheet(onDismiss = onDone) {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Frame $number", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            SheetHeading("Hold")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (h in FlipBook.HOLDS) ChoiceButton(FlipBook.holdLabel(h), holdIcon(h + 1), hold == h) { onHold(h) }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceButton("Duplicate", { ink -> drawGlyph(KidGlyph.COPY, ink, ink) }, false, onClick = onDuplicate)
                if (canDelete) ChoiceButton("Delete", { ink -> drawGlyph(KidGlyph.TRASH, ink, ink) }, false, onClick = onDelete)
                if (canInbetween) ChoiceButton("In-between", InbetweenIcon, false, onClick = onInbetween)
            }
            Spacer(Modifier.height(4.dp))
            KidWideButton("Done", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), onClick = onDone)
        }
    }
}

/** "Delete this frame?" with a big Yes and No. */
@Composable
internal fun DeleteFrameQuestion(onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        KidIcon(KidGlyph.TRASH, Kid.Danger, Modifier.size(64.dp))
        Text("Delete this frame?", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Yes", null, Kid.Danger, Color.White, Modifier.width(160.dp), height = 72.dp, onClick = onYes)
            KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 72.dp, onClick = onNo)
        }
    }
}

/** Save on a flip book: the frame drawn on now as a picture, or the whole flip book as a movie. */
@Composable
internal fun SaveChoice(onPicture: () -> Unit, onMovie: () -> Unit, onClose: () -> Unit) {
    KidSheet(onDismiss = onClose) {
        Text("Save to Photos", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        KidWideButton("Save picture", KidGlyph.PHOTO, Kid.Accent, Color.White, Modifier.width(320.dp), height = 80.dp, paint = Kid.Accent, onClick = onPicture)
        Row(
            Modifier.width(320.dp).height(80.dp).clip(RoundedCornerShape(22.dp)).background(FlipFill)
                .clickable(role = Role.Button, onClick = onMovie).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Canvas(Modifier.size(44.dp)) { FilmIcon(Color.White) }
            Spacer(Modifier.width(10.dp))
            Text("Save movie", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(320.dp), height = 72.dp, onClick = onClose)
    }
}

/** A small "Flip book" tag on a flip book's picture in the gallery. */
@Composable
internal fun FlipBookBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.padding(10.dp).clip(RoundedCornerShape(14.dp)).background(FlipFill).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(22.dp)) { FilmIcon(Color.White) }
        Spacer(Modifier.width(6.dp))
        Text("Flip book", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SheetHeading(text: String) {
    Text(text, color = Kid.Ink.copy(alpha = 0.75f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
}

// ---- buttons ----

/** A strip button: a picture over a short label, as the drawing screen's (its picture drawn by [icon] in the ink it is given). */
@Composable
internal fun FlipButton(
    label: String,
    icon: DrawScope.(Color) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    width: Dp = 84.dp,
    height: Dp = 72.dp,
    onClick: () -> Unit,
) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(fill)
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(height * 0.5f)) { icon(ink) }
        Spacer(Modifier.height(2.dp))
        Text(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A big choice in a panel: a picture over its label, filled with the accent when chosen. */
@Composable
private fun ChoiceButton(label: String, icon: DrawScope.(Color) -> Unit, chosen: Boolean, onClick: () -> Unit) {
    FlipButton(label, icon, selected = chosen, width = 148.dp, height = 88.dp, onClick = onClick)
}

// ---- the pictures, drawn in code as the kid icons are ----

private fun DrawScope.line(): Float = size.width * 0.075f

private fun DrawScope.at(x: Float, y: Float) = Offset(x * size.width, y * size.height)

private val PlayIcon: DrawScope.(Color) -> Unit = { ink ->
    val p = Path().apply {
        moveTo(0.28f * size.width, 0.16f * size.height)
        lineTo(0.84f * size.width, 0.50f * size.height)
        lineTo(0.28f * size.width, 0.84f * size.height)
        close()
    }
    drawPath(p, ink)
    drawPath(p, ink, style = Stroke(line(), join = StrokeJoin.Round))
}

private val PauseIcon: DrawScope.(Color) -> Unit = { ink ->
    for (x in listOf(0.22f, 0.58f)) drawRoundRect(ink, at(x, 0.16f), Size(0.20f * size.width, 0.68f * size.height), CornerRadius(0.05f * size.width))
}

private val AddFrameIcon: DrawScope.(Color) -> Unit = { ink ->
    drawRoundRect(Color.White, at(0.14f, 0.18f), Size(0.72f * size.width, 0.64f * size.height), CornerRadius(0.08f * size.width))
    drawRoundRect(ink, at(0.14f, 0.18f), Size(0.72f * size.width, 0.64f * size.height), CornerRadius(0.08f * size.width), style = Stroke(line()))
    drawLine(ink, at(0.5f, 0.34f), at(0.5f, 0.66f), line() * 1.3f, StrokeCap.Round)
    drawLine(ink, at(0.34f, 0.5f), at(0.66f, 0.5f), line() * 1.3f, StrokeCap.Round)
}

private val GearIcon: DrawScope.(Color) -> Unit = { ink ->
    val c = at(0.5f, 0.5f)
    for (k in 0 until 8) {
        rotate(k * 45f, c) {
            drawRoundRect(ink, at(0.42f, 0.06f), Size(0.16f * size.width, 0.22f * size.height), CornerRadius(0.03f * size.width))
        }
    }
    drawCircle(ink, 0.30f * size.width, c)
    drawCircle(Kid.Button, 0.12f * size.width, c)
}

private val LoopIcon: DrawScope.(Color) -> Unit = { ink ->
    val l = line() * 1.2f
    drawArc(ink, 20f, 290f, false, at(0.16f, 0.16f), Size(0.68f * size.width, 0.68f * size.height), style = Stroke(l, cap = StrokeCap.Round))
    // the arrow's head at the arc's end (20° below the right side)
    val head = Path().apply {
        moveTo(0.96f * size.width, 0.40f * size.height)
        lineTo(0.70f * size.width, 0.40f * size.height)
        lineTo(0.84f * size.width, 0.62f * size.height)
        close()
    }
    drawPath(head, ink)
}

private val PingPongIcon: DrawScope.(Color) -> Unit = { ink ->
    val l = line() * 1.2f
    drawLine(ink, at(0.12f, 0.32f), at(0.70f, 0.32f), l, StrokeCap.Round)
    drawPath(Path().apply { moveTo(0.92f * size.width, 0.32f * size.height); lineTo(0.68f * size.width, 0.16f * size.height); lineTo(0.68f * size.width, 0.48f * size.height); close() }, ink)
    drawLine(ink, at(0.30f, 0.70f), at(0.88f, 0.70f), l, StrokeCap.Round)
    drawPath(Path().apply { moveTo(0.08f * size.width, 0.70f * size.height); lineTo(0.32f * size.width, 0.54f * size.height); lineTo(0.32f * size.width, 0.86f * size.height); close() }, ink)
}

/** [n] arrowheads in a row: one slow, three fast. */
private fun speedIcon(n: Int): DrawScope.(Color) -> Unit = { ink ->
    val step = 0.22f
    val start = 0.5f - step * (n - 1) / 2f
    for (k in 0 until n) {
        val x = start + k * step
        val p = Path().apply {
            moveTo((x - 0.12f) * size.width, 0.24f * size.height)
            lineTo((x + 0.10f) * size.width, 0.50f * size.height)
            lineTo((x - 0.12f) * size.width, 0.76f * size.height)
        }
        drawPath(p, ink, style = Stroke(line() * 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A page, with [n] faint pages behind it. */
private fun onionIcon(n: Int): DrawScope.(Color) -> Unit = { ink ->
    for (k in n downTo 0) {
        val off = k * 0.12f
        val alpha = if (k == 0) 1f else 0.45f / k
        val left = 0.30f - off + n * 0.06f
        drawRoundRect(Color.White.copy(alpha = alpha), at(left, 0.20f), Size(0.46f * size.width, 0.60f * size.height), CornerRadius(0.06f * size.width))
        drawRoundRect(ink.copy(alpha = alpha), at(left, 0.20f), Size(0.46f * size.width, 0.60f * size.height), CornerRadius(0.06f * size.width), style = Stroke(line()))
    }
}

/** [n] squares in a row: a frame shown [n] times. */
private fun holdIcon(n: Int): DrawScope.(Color) -> Unit = { ink ->
    val side = 0.24f
    val gap = 0.06f
    val total = n * side + (n - 1) * gap
    val start = 0.5f - total / 2f
    for (k in 0 until n) {
        val x = start + k * (side + gap)
        drawRoundRect(ink, at(x, 0.5f - side / 2f), Size(side * size.width, side * size.height), CornerRadius(0.04f * size.width))
    }
}

private val InbetweenIcon: DrawScope.(Color) -> Unit = { ink ->
    val s = Size(0.30f * size.width, 0.48f * size.height)
    drawRoundRect(ink, at(0.04f, 0.26f), s, CornerRadius(0.05f * size.width), style = Stroke(line()))
    drawRoundRect(ink.copy(alpha = 0.4f), at(0.35f, 0.26f), s, CornerRadius(0.05f * size.width), style = Stroke(line()))
    drawRoundRect(ink, at(0.66f, 0.26f), s, CornerRadius(0.05f * size.width), style = Stroke(line()))
}

/** A strip of film: a frame between two rows of holes. */
internal fun DrawScope.FilmIcon(ink: Color) {
    drawRoundRect(ink, at(0.06f, 0.18f), Size(0.88f * size.width, 0.64f * size.height), CornerRadius(0.08f * size.width), style = Stroke(line()))
    for (k in 0 until 4) {
        val x = 0.17f + k * 0.2f
        drawRect(ink, at(x, 0.24f), Size(0.07f * size.width, 0.08f * size.height))
        drawRect(ink, at(x, 0.68f), Size(0.07f * size.width, 0.08f * size.height))
    }
    drawRect(ink, at(0.28f, 0.38f), Size(0.44f * size.width, 0.24f * size.height))
}
