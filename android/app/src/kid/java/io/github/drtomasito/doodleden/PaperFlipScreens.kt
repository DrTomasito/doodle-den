package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Milestone 9, a flip book from paper: the question asked before the scanner opens (one drawing,
// or flip book pages), and the pages screen (the pages scanned so far, to make the flip book of or
// to add more to). The work is in KidScan and KidPaperFlip.kt.

/** M9: before the scanner opens, what the scan is for: one drawing, or the pages of a flip book. */
@Composable
internal fun ScanKindQuestion(onOneDrawing: () -> Unit, onFlipBook: () -> Unit, onClose: () -> Unit) {
    KidSheet(onDismiss = onClose, maxWidth = 640.dp) {
        Text("What are you scanning?", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            ScanKindTile("One drawing", "A picture", KidGlyph.DRAWING, ScanFill, Modifier.weight(1f), onOneDrawing)
            ScanKindTile("Flip book", "Up to ${PaperFlipBook.MOST_PAGES} pages", KidGlyph.FLIP_BOOK, FlipFill, Modifier.weight(1f), onFlipBook)
        }
        KidWideButton("Not now", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(260.dp), height = 72.dp, onClick = onClose)
    }
}

@Composable
private fun ScanKindTile(label: String, under: String, glyph: KidGlyph, fill: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(KIND_HEIGHT).clip(RoundedCornerShape(26.dp)).background(fill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KidIcon(glyph, Color.White, Modifier.size(72.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, textAlign = TextAlign.Center)
        Text(under, color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

private val KIND_HEIGHT: Dp = 190.dp

/** M9: the pages screen for [scan]'s flip book pages (KidScan's state). */
@Composable
internal fun PaperPagesFor(scan: KidScan) {
    val shown = scan.paper.pages
    val painters = remember(shown) { shown.map { BitmapPainter(it.thumbnail) } }
    PaperPagesScreen(
        pages = painters,
        ratio = scan.paper.ratio,
        note = scan.paper.note,
        canAdd = scan.paper.canAdd,
        byCamera = scan.byCamera,
        onMake = scan::makeFlipBook,
        onAdd = scan::addPages,
        onBack = scan::cancel,
        onRemove = scan::removePage, // P3
    )
}

/**
 * M9: a flip book's pages, scanned so far ([pages], each the canvas's width over height [ratio]),
 * numbered in the order they will play, with [note] (a page that didn't work, say); "Make my flip
 * book", "Add more pages" ("Add another page" [byCamera], while [canAdd]), and "Not now".
 * Side by side when the screen is wider than tall, else one above the other.
 * P3: each page's card has a × that takes that page out ([onRemove], asked first); "Not now" (and
 * Back) with pages scanned asks "Throw these pages away?" before it goes.
 */
@Composable
internal fun PaperPagesScreen(
    pages: List<Painter>,
    ratio: Float,
    note: String?,
    canAdd: Boolean,
    byCamera: Boolean,
    onMake: () -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    onRemove: (Int) -> Unit = {}, // P3
) {
    // P3: what is being asked: whether to throw the pages away, or to take out page (index)
    var askingThrow by remember { mutableStateOf(false) }
    var askingRemove by remember { mutableStateOf<Int?>(null) }
    val leave: () -> Unit = {
        if (pages.isEmpty()) {
            onBack()
        } else {
            askingThrow = true
        }
    }
    BackHandler(onBack = leave)
    BoxWithConstraints(Modifier.fillMaxSize().background(Kid.Paper).takesTouches()) {
        val wide = maxWidth > maxHeight
        val inside = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp)
        val grid: @Composable (Modifier) -> Unit = { m -> PageCards(pages, ratio, m) { askingRemove = it } }
        val controls: @Composable (Modifier) -> Unit = { m -> PageControls(pages.size, note, canAdd, byCamera, onMake, onAdd, leave, m) }
        if (wide) {
            Row(inside, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                grid(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.width(PAGE_CONTROLS_WIDTH))
            }
        } else {
            Column(inside, verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                grid(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.width(PAGE_CONTROLS_WIDTH))
            }
        }
    }
    if (askingThrow) {
        PagesQuestion("Throw these pages away?", null, onYes = { askingThrow = false; onBack() }, onNo = { askingThrow = false })
    }
    askingRemove?.let { i ->
        PagesQuestion("Take out page ${i + 1}?", pages.getOrNull(i), onYes = { askingRemove = null; onRemove(i) }, onNo = { askingRemove = null })
    }
}

/** P3: a yes-or-no question over the pages ([page]'s picture above it, if one). */
@Composable
private fun PagesQuestion(question: String, page: Painter?, onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        if (page != null) {
            Image(page, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(width = 240.dp, height = 160.dp).clip(RoundedCornerShape(12.dp)).background(Color.White))
        } else {
            KidIcon(KidGlyph.TRASH, Kid.Danger, Modifier.size(64.dp))
        }
        Text(question, color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Yes", null, Kid.Danger, Color.White, Modifier.width(160.dp), height = 72.dp, onClick = onYes)
            KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 72.dp, onClick = onNo)
        }
    }
}

private val PAGE_CONTROLS_WIDTH: Dp = 380.dp

/** The smallest a page's card is, across. */
private const val CARD_LEAST = 200f

/** The pages' cards, a few to a row, numbered; scrolled if there are more than fit. */
@Composable
private fun PageCards(pages: List<Painter>, ratio: Float, modifier: Modifier, onRemove: (Int) -> Unit) {
    BoxWithConstraints(modifier) {
        val columns = PaperFlipBook.columns(maxWidth.value, CARD_LEAST)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            pages.chunked(columns).forEachIndexed { row, inRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    inRow.forEachIndexed { i, page ->
                        val index = row * columns + i
                        PageCard(index + 1, page, ratio, Modifier.weight(1f)) { onRemove(index) }
                    }
                    // the last row's cards as wide as the others
                    repeat(columns - inRow.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Page [number]: its picture over white (the paper is see-through now), its number in the corner; P3: a × in the other ([onRemove]). */
@Composable
private fun PageCard(number: Int, page: Painter, ratio: Float, modifier: Modifier, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.aspectRatio(ratio.coerceIn(0.4f, 2.5f)).clip(shape).background(Color.White).border(2.dp, Kid.Line, shape)) {
        Image(page, contentDescription = "Page $number", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.align(Alignment.TopStart).padding(8.dp).size(40.dp).clip(CircleShape).background(FlipFill),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        // P3: the × (a 56dp touch, a 40dp circle drawn)
        Box(
            Modifier.align(Alignment.TopEnd).size(56.dp).clickable(role = Role.Button, onClickLabel = "Take out page $number", onClick = onRemove)
                .semantics { contentDescription = "Take out page $number" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Kid.Bar).border(1.5.dp, Kid.Line, CircleShape), contentAlignment = Alignment.Center) {
                KidIcon(KidGlyph.CLOSE, Kid.Ink, Modifier.size(22.dp))
            }
        }
    }
}

/** The title, how many pages, the note, and the big buttons. */
@Composable
private fun PageControls(
    count: Int,
    note: String?,
    canAdd: Boolean,
    byCamera: Boolean,
    onMake: () -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        KidIcon(KidGlyph.FLIP_BOOK, FlipFill, Modifier.size(64.dp))
        Text("Your flip book", color = Kid.Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Text(PaperFlipBook.pagesLabel(count), color = Kid.Ink, fontSize = 22.sp, textAlign = TextAlign.Center)
        if (note != null) Text(note, color = Kid.Danger, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        KidWideButton("Make my flip book", KidGlyph.FLIP_BOOK, Kid.Accent, Color.White, Modifier.fillMaxWidth(), height = 80.dp, onClick = onMake)
        if (canAdd) {
            if (byCamera) {
                KidWideButton("Add another page", KidGlyph.PHOTO, Kid.Button, Kid.Ink, Modifier.fillMaxWidth(), height = 72.dp, onClick = onAdd)
            } else {
                KidWideButton("Add more pages", KidGlyph.SCAN, Kid.Button, Kid.Ink, Modifier.fillMaxWidth(), height = 72.dp, onClick = onAdd)
            }
        } else {
            Text(PaperFlipBook.FULL_NOTE, color = Kid.Ink.copy(alpha = 0.75f), fontSize = 16.sp, textAlign = TextAlign.Center)
        }
        KidWideButton("Not now", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.fillMaxWidth(), height = 72.dp, onClick = onBack)
    }
}
