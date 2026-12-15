package io.github.drtomasito.doodleden

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Milestone 6: the History button and the strip of the last steps' pictures it opens.

/** The History button, beside Undo and Redo: greyed with nowhere else to go, filled while its strip is open. */
@Composable
internal fun HistoryButton(enabled: Boolean, open: Boolean, width: Dp = 84.dp, onClick: () -> Unit) {
    KidToolButton("History", KidGlyph.HISTORY, selected = open, enabled = enabled || open, width = width, onClick = onClick)
}

/** The open drawing's history strip under the top bar, [topPx] window pixels from the screen's top. */
@Composable
internal fun KidHistoryStrip(history: KidHistory, topPx: Float, onClose: () -> Unit) {
    val top = with(LocalDensity.current) { topPx.coerceAtLeast(0f).toDp() }
    HistoryOverlay(
        cards = history.cards,
        top = top,
        onPick = { card ->
            if (!card.current) history.goTo(card.index)
            onClose()
        },
        onClose = onClose,
    )
}

/**
 * The strip of pictures over the canvas, [top] down from the screen's top (the top bar above it
 * stays in use: Undo and Redo move the mark), the rest of the screen dimmed a little. A touch on
 * the dimmed part closes it, and draws nothing (no stray dot); a picture tapped is [onPick]ed.
 */
@Composable
internal fun HistoryOverlay(cards: List<HistoryCard<ImageBitmap>>, top: Dp, onPick: (HistoryCard<ImageBitmap>) -> Unit, onClose: () -> Unit) {
    val close by rememberUpdatedState(onClose)
    Box(Modifier.fillMaxSize().padding(top = top)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f))
                .semantics { contentDescription = "Close history" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        close()
                    }
                },
        )
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.TopCenter) {
            KidPanel(Modifier.widthIn(max = maxWidth)) {
                HistoryRow(cards, onPick)
            }
        }
    }
}

/** The pictures in a row, oldest at the left, scrolled to show the one now. */
@Composable
internal fun HistoryRow(cards: List<HistoryCard<ImageBitmap>>, onPick: (HistoryCard<ImageBitmap>) -> Unit) {
    val now = cards.indexOfFirst { it.current }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (now - 1).coerceAtLeast(0))
    // (the one now in sight as the strip opens, with the one before it where there is room)
    LaunchedEffect(Unit) { list.scrollToItem((now - 1).coerceAtLeast(0)) }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(CARD_GAP), contentPadding = PaddingValues(horizontal = 4.dp)) {
        itemsIndexed(cards, key = { _, card -> card.key }) { i, card ->
            HistoryPicture(card, number = i + 1, onClick = { onPick(card) })
        }
    }
}

/** One picture: framed, the one now with a thick border, a dot and "Now" under it. */
@Composable
private fun HistoryPicture(card: HistoryCard<ImageBitmap>, number: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.width(CARD_WIDTH).clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = if (card.current) "Close" else "Go back to this", onClick = onClick)
            .semantics {
                contentDescription = if (card.current) "Picture now" else "Picture $number"
                selected = card.current
            }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.width(CARD_WIDTH - 8.dp).height(CARD_HEIGHT).clip(shape).background(Color.White)
                .border(if (card.current) 5.dp else 2.dp, if (card.current) Kid.Accent else Kid.Line, shape),
        ) {
            val picture = card.picture
            if (picture != null) {
                Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(7.dp))
            } else {
                // its picture still being taken
                Text("…", color = Kid.Ink.copy(alpha = 0.4f), fontSize = 28.sp, modifier = Modifier.align(Alignment.Center))
            }
            if (card.current) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp).clip(CircleShape).background(Kid.Accent)
                        .border(2.5.dp, Color.White, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (card.current) "Now" else "",
            color = Kid.Accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.height(20.dp),
        )
    }
}

/** A picture's width (a child's fingertip many times over), its height, and the room between. */
private val CARD_WIDTH = 128.dp
private val CARD_HEIGHT = 88.dp
private val CARD_GAP = 8.dp
