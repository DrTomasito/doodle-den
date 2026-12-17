package io.github.drtomasito.doodleden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Milestone 16, a coloring picture's layers: he drags a layer's button along the bar to put it
// over or under the others, adds an empty layer above the chosen one ("New layer"), and removes a
// layer he added. The rules are in ColoringRules (Coloring.kt), the engine calls in KidColoring,
// the buttons in ColoringLayersPanel (ColoringBar.kt). This file has the small menu a layer's
// button opens when it is held and let go, and the question before a layer goes.

/** The open coloring picture's layer menu, or the question before a layer goes, if either is asked for. */
@Composable
internal fun ColoringLayerSheets(coloring: KidColoring) {
    val picture = coloring.picture ?: return
    coloring.layerMenu?.let { id ->
        val slots = picture.slots
        val at = slots.indexOfFirst { it.id == id }
        if (at < 0) return@let // (its layer gone: nothing shown)
        LayerMenu(
            slot = slots[at],
            canUp = at > 0,
            canDown = at < slots.lastIndex,
            onUp = { coloring.moveFromMenu(id, -1) },
            onDown = { coloring.moveFromMenu(id, +1) },
            onRemove = { coloring.askRemove(id) },
            onClose = coloring::closeLayerMenu,
        )
    }
    coloring.removeAsked?.let { id ->
        val slot = picture.slots.firstOrNull { it.id == id }
        RemoveLayerQuestion(slot?.label.orEmpty(), onYes = { coloring.answerRemove(true) }, onNo = { coloring.answerRemove(false) })
    }
}

/**
 * A layer's small menu: its name, Move up and Move down (over or under the layer next to it, as
 * dragging does; the bar's first button is the top layer), Remove layer for a layer he added, and Close.
 */
@Composable
internal fun LayerMenu(
    slot: ColoringSlot,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    KidSheet(onDismiss = onClose) {
        Text(slot.label, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton(MOVE_UP, null, Kid.Button, Kid.Ink, Modifier.width(180.dp), enabled = canUp, height = 72.dp, onClick = onUp)
            KidWideButton(MOVE_DOWN, null, Kid.Button, Kid.Ink, Modifier.width(180.dp), enabled = canDown, height = 72.dp, onClick = onDown)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (slot.added) KidWideButton(REMOVE, null, Kid.Accent, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onRemove)
            KidWideButton(CLOSE, null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onClose)
        }
    }
}

/** "Remove this layer?" ([name]'s): Yes or No. */
@Composable
internal fun RemoveLayerQuestion(name: String, onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        Text(ColoringRules.REMOVE_ASKED, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (name.isNotBlank()) Text(name, color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Yes", null, Kid.Accent, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onYes)
            KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

internal const val MOVE_UP = "Move up"
internal const val MOVE_DOWN = "Move down"
internal const val REMOVE = "Remove layer"
private const val CLOSE = "Close"
