package io.github.drtomasito.doodleden

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.AppLog

// Milestone 4, scan a drawing: what shows while scanning (waiting for the scanner, the question
// when it can't be had, the preview with its two sliders), and the gate that makes a scanned
// picture's layers before the drawing screen shows. The work itself is in KidScan.
// Milestone 5 adds the preview's choice: Just my lines, or Keep my colors.

/** The home screen's "Scan a drawing" button's colour. */
internal val ScanFill = Color(0xFFE8590C)

/**
 * Scanning, over the home screen: the scanner and the camera app opened when asked for, and
 * whatever shows meanwhile. Nothing while nothing is under way.
 */
@Composable
internal fun ScanFlow(scan: KidScan) {
    val context = LocalContext.current
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> scan.scanned(r.resultCode, r.data) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> scan.photographed(taken) }
    val stage = scan.stage
    LaunchedEffect(stage) {
        when (stage) {
            KidScan.Stage.STARTING -> {
                val activity = context.activity()
                if (activity == null) {
                    AppLog.e("kid-scan", "no activity to open the scanner from")
                    scan.cancel()
                } else {
                    scan.askScanner(activity) { sender -> scanner.launch(IntentSenderRequest.Builder(sender).build()) }
                }
            }
            KidScan.Stage.CAMERA_WANTED -> {
                scan.photographing()
                try {
                    camera.launch(scan.photoUri())
                } catch (e: Exception) {
                    AppLog.e("kid-scan", "no camera app", e)
                    scan.noCamera()
                }
            }
            else -> Unit
        }
    }
    val flip = scan.kind == ScanKind.FLIP_BOOK // M9
    when (stage) {
        // M9: one drawing or flip book pages, asked first (PaperFlipScreens.kt)
        KidScan.Stage.CHOOSING -> ScanKindQuestion(
            onOneDrawing = { scan.choose(ScanKind.ONE_DRAWING) },
            onFlipBook = { scan.choose(ScanKind.FLIP_BOOK) },
            onClose = scan::cancel,
        )
        KidScan.Stage.STARTING -> ScannerWaiting(onCancel = scan::cancel)
        KidScan.Stage.CANT_SCAN -> CantScanQuestion(onPhoto = scan::photoInstead, onClose = scan::cancel)
        KidScan.Stage.READING -> KidBusy(if (flip) scan.paper.cleaning ?: "Looking at your pages…" else "Looking at your drawing…") // M9
        KidScan.Stage.PREVIEW, KidScan.Stage.PAGES, KidScan.Stage.MAKING -> if (flip) {
            PaperPagesFor(scan) // M9: the flip book's pages (PaperFlipScreens.kt)
            if (stage == KidScan.Stage.MAKING) KidBusy("Making your flip book…")
        } else {
            ScanPreviewFor(scan)
            if (stage == KidScan.Stage.MAKING) KidBusy("Getting your picture ready…")
        }
        else -> Unit
    }
}

/** The preview, for [scan]'s picture (KidScan's state). */
@Composable
private fun ScanPreviewFor(scan: KidScan) {
    LaunchedEffect(scan) { scan.followSliders() }
    val shown = scan.preview
    val lines = remember(shown) { shown?.let(::BitmapPainter) }
    ScanPreview(
        lines = lines,
        ratio = scan.ratio,
        darker = scan.darker,
        specks = scan.specks,
        onDarker = scan::changeDarker,
        onSpecks = scan::changeSpecks,
        onUse = scan::use,
        onTryAgain = scan::tryAgain,
        onBack = scan::cancel,
        mode = scan.mode, // M5
        shownMode = scan.shownMode,
        onMode = scan::changeMode,
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** A scanned picture's layers made before the drawing screen shows (so making them is no undo step); then [content]. */
@Composable
internal fun ScanGate(scan: KidScan, content: @Composable () -> Unit) {
    if (scan.setupPending) {
        LaunchedEffect(Unit) { scan.finishSetup() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        if (scan.makingFlipBook) KidBusy("Making your flip book…") // M9: its frames being made
        return
    }
    content()
}

/** Waiting for the scanner (Play services fetches it the first time), with a way out. */
@Composable
internal fun ScannerWaiting(onCancel: () -> Unit) {
    KidSheet(onDismiss = onCancel) {
        KidIcon(KidGlyph.PHOTO, Kid.Accent, Modifier.size(64.dp))
        Text("Getting the scanner ready…", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("The first time, this can take a minute.", color = Kid.Ink.copy(alpha = 0.75f), fontSize = 18.sp, textAlign = TextAlign.Center)
        KidWideButton("Not now", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(240.dp), height = 72.dp, onClick = onCancel)
    }
}

/** The scanner couldn't be had: a photo with the camera app offered instead. */
@Composable
internal fun CantScanQuestion(onPhoto: () -> Unit, onClose: () -> Unit) {
    KidSheet(onDismiss = onClose) {
        KidIcon(KidGlyph.PHOTO, Kid.Ink, Modifier.size(64.dp))
        Text("The scanner isn't working.", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("The scanner needs Wi-Fi the first time. Ask a grown-up.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        KidWideButton("Take a photo instead", KidGlyph.PHOTO, Kid.Accent, Color.White, Modifier.width(340.dp), height = 72.dp, onClick = onPhoto)
        KidWideButton("Not now", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(340.dp), height = 72.dp, onClick = onClose)
    }
}

/**
 * The preview: his [lines] (the scan's width over height [ratio]; null while worked out) over a
 * checkered background, so the see-through paper shows; the two sliders; "Use it" and "Try again".
 * Side by side when the screen is wider than tall, else one above the other.
 *
 * M5: above the sliders, the choice of [mode], "Just my lines" or "Keep my colors" ([onMode]). The
 * picture shows as [shownMode] made it (it catches up with a new choice once worked out): his
 * colours over white, as they will look on the canvas, or his lines over the checkered board.
 */
@Composable
internal fun ScanPreview(
    lines: Painter?,
    ratio: Float,
    darker: Float,
    specks: Float,
    onDarker: (Float) -> Unit,
    onSpecks: (Float) -> Unit,
    onUse: () -> Unit,
    onTryAgain: () -> Unit,
    onBack: () -> Unit,
    mode: ScanMode = ScanMode.LINES,
    shownMode: ScanMode = mode,
    onMode: (ScanMode) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    BoxWithConstraints(Modifier.fillMaxSize().background(Kid.Paper).takesTouches()) {
        val wide = maxWidth > maxHeight
        val inside = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp)
        val picture: @Composable (Modifier) -> Unit = { m -> ScanPicture(lines, ratio, shownMode, m) }
        val controls: @Composable (Modifier) -> Unit = { m -> ScanControls(mode, onMode, darker, specks, onDarker, onSpecks, onUse, onTryAgain, m) }
        if (wide) {
            Row(inside, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                picture(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.width(CONTROLS_WIDTH))
            }
        } else {
            Column(inside, verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                picture(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.width(CONTROLS_WIDTH))
            }
        }
    }
}

private val CONTROLS_WIDTH: Dp = 380.dp

/** The lines over a checkered board (or, M5, his colours over white), as large as fits in the space given. */
@Composable
private fun ScanPicture(lines: Painter?, ratio: Float, mode: ScanMode, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(ratio.coerceIn(0.2f, 5f)).clip(RoundedCornerShape(16.dp)).border(2.dp, Kid.Line, RoundedCornerShape(16.dp)),
        ) {
            if (mode == ScanMode.COLORS) Box(Modifier.fillMaxSize().background(Color.White)) else Checkers(Modifier.fillMaxSize())
            if (lines != null) {
                val described = if (mode == ScanMode.COLORS) "Your colors" else "Your lines"
                Image(lines, contentDescription = described, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text("…", color = Kid.Ink, fontSize = 40.sp, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

/** A soft checkered board: what shows through where the paper is now see-through. */
@Composable
private fun Checkers(modifier: Modifier) {
    val light = remember { Color(0xFFFFFFFF) }
    val dark = remember { Color(0xFFE3E7EE) }
    Canvas(modifier) {
        drawRect(light)
        val cell = 20.dp.toPx()
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(dark, Offset(x, y), Size(cell, cell))
                x += cell * 2
            }
            y += cell
            row++
        }
    }
}

/** The choice (M5), the two sliders, each with its name and its ends named, and the two big buttons. */
@Composable
private fun ScanControls(
    mode: ScanMode,
    onMode: (ScanMode) -> Unit,
    darker: Float,
    specks: Float,
    onDarker: (Float) -> Unit,
    onSpecks: (Float) -> Unit,
    onUse: () -> Unit,
    onTryAgain: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (mode == ScanMode.COLORS) "Your colors" else "Your lines", color = Kid.Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
        ScanChoice(mode, onMode, Modifier.fillMaxWidth()) // M5
        // P3: with Keep my colors it lightens or darkens the whole picture, not only the lines
        ScanSlider(if (mode == ScanMode.COLORS) "Lighter / darker" else "Lighter / darker lines", "Lighter", "Darker", darker, onDarker)
        ScanSlider("Clean up specks", "Fewer", "More", specks, onSpecks)
        KidWideButton("Use it", KidGlyph.CRAYON, Kid.Accent, Color.White, Modifier.fillMaxWidth(), height = 80.dp, paint = Color.White.copy(alpha = 0.25f), onClick = onUse)
        KidWideButton("Try again", KidGlyph.PHOTO, Kid.Button, Kid.Ink, Modifier.fillMaxWidth(), height = 72.dp, onClick = onTryAgain)
    }
}

@Composable
private fun ScanSlider(name: String, low: String, high: String, value: Float, onChange: (Float) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Kid.Button).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, color = Kid.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        KidSlider(value, onChange, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth()) {
            Text(low, color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(high, color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

/** M5: the scan's two ways, side by side: "Just my lines" (a coloring picture) or "Keep my colors"; the chosen one filled. */
@Composable
internal fun ScanChoice(mode: ScanMode, onMode: (ScanMode) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ScanChoiceTile("Just my lines", KidGlyph.PEN, null, mode == ScanMode.LINES, Modifier.weight(1f)) { onMode(ScanMode.LINES) }
        ScanChoiceTile("Keep my colors", KidGlyph.CRAYON, ChoiceCrayon, mode == ScanMode.COLORS, Modifier.weight(1f)) { onMode(ScanMode.COLORS) }
    }
}

/** A crayon's tip on the Keep my colors choice. */
private val ChoiceCrayon = Color(0xFFEF4444)

@Composable
private fun ScanChoiceTile(label: String, glyph: KidGlyph, tip: Color?, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = if (chosen) Color.White else Kid.Ink
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.height(CHOICE_HEIGHT).clip(shape).background(if (chosen) Kid.Accent else Kid.Button)
            .border(2.dp, if (chosen) Kid.Accent else Kid.Line, shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KidIcon(glyph, ink, Modifier.size(40.dp), tip ?: ink)
        Text(label, color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center)
    }
}

private val CHOICE_HEIGHT: Dp = 88.dp
