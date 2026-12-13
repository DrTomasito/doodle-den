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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** The drawing screen: the canvas, with the brushes on the left, the colours below and Home, Undo, Redo and Save above. */
@Composable
internal fun KidDrawing(engine: KidEngine) {
    var moreColors by remember { mutableStateOf(false) }
    BackHandler { if (moreColors) moreColors = false else engine.goHome() }
    LaunchedEffect(Unit) {
        engine.canvasOpened()
        snapshotFlow { engine.canUndo }.collect { if (it) engine.drew() }
    }
    Box(Modifier.fillMaxSize().background(Kid.Surround)) {
        AndroidView(factory = { engine.canvasView(it) }, modifier = Modifier.fillMaxSize())
        KidFlipCanvasGuard(engine.flip) // flip book: a touch on the canvas while it plays stops it
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            TopBar(engine)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BrushRail(engine, Modifier.align(Alignment.CenterStart))
            }
            Spacer(Modifier.height(10.dp))
            KidFlipStrip(engine.flip) // flip book: its strip of frames (nothing on a drawing)
            BottomColors(engine) { moreColors = true }
        }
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
    KidFlipSheets(engine) // flip book: its panels, and Saving… while its movie is made
}

/** Home, Undo and Redo on the left; the brush size in the middle; Save to Photos on the right. */
@Composable
private fun TopBar(engine: KidEngine) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    // narrow (a tablet held upright): a shorter Save, a shorter slider
    val wide = maxWidth >= 1000.dp
    val sliderWidth = (maxWidth - 620.dp).coerceIn(180.dp, 420.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KidPanel {
            KidToolButton("Home", KidGlyph.HOME, onClick = engine::goHome)
        }
        KidPanel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KidToolButton("Undo", KidGlyph.UNDO, enabled = engine.canUndo, onClick = engine::undo)
                KidToolButton("Redo", KidGlyph.REDO, enabled = engine.canRedo, onClick = engine::redo)
            }
        }
        KidPanel(Modifier.width(sliderWidth)) {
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
        Spacer(Modifier.weight(1f))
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
}

/** The brushes, then the eraser, top to bottom. */
@Composable
private fun BrushRail(engine: KidEngine, modifier: Modifier) {
    val paint = rgbColor(engine.color)
    val current = engine.currentBrushId
    KidPanel(modifier) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((brush, info) in engine.brushes) {
                KidToolButton(
                    brush.label,
                    brush.icon.glyph(),
                    paint = paint,
                    selected = current == brush.id,
                    enabled = info != null,
                    width = 88.dp,
                    height = 72.dp,
                ) { engine.chooseBrush(brush) }
            }
            Box(Modifier.width(88.dp).height(2.dp).background(Kid.Line))
            KidToolButton("Eraser", KidGlyph.ERASER, selected = engine.erasing, width = 88.dp, height = 72.dp, onClick = engine::erase)
        }
    }
}

/** The colours along the bottom: one row on a wide screen, two on a narrow one. */
@Composable
private fun BottomColors(engine: KidEngine, onMore: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val oneRow = colorsOnOneRow(maxWidth)
        // one row: the swatches share what the recent colours and More leave; two: the whole width
        val forSwatches = if (oneRow) maxWidth - 520.dp else maxWidth - 40.dp
        val swatch = swatchSize(forSwatches, KidPalette.size)
        KidPanel {
            ColorBar(
                palette = KidPalette,
                recent = engine.recentColors,
                current = if (engine.erasing) -1 else engine.color,
                onPick = engine::chooseColor,
                onMore = onMore,
                swatch = swatch,
                oneRow = oneRow,
            )
        }
    }
}
