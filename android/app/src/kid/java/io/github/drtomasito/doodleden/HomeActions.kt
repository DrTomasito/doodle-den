package io.github.drtomasito.doodleden

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Polish round 1: the home screen's big buttons, laid out to fit any width. One row of equal
// buttons when each can be at least HomeLayout.LEAST_WIDTH wide, else two rows (2 + 2 for four,
// 2 + 1 for three), the last row centred. Chosen by the width measured, not by how the tablet is held.
// P3: more than four ways to start (comic, character, draw together, movie...) turn the buttons
// into smaller tiles, a picture above a short label, in at most two rows from 800dp wide up, so the
// gallery below keeps most of the screen.

internal object HomeLayout {
    /** Between the buttons, across and down. */
    val GAP: Dp = 16.dp

    /** The narrowest a button may be: room for its picture and a two-line label at 20sp. */
    val LEAST_WIDTH: Dp = 260.dp

    /** How tall each button is (two lines of label fit). */
    val HEIGHT: Dp = 96.dp

    /** P3: up to this many ways to start show as wide buttons; more show as [TILE_LEAST_WIDTH] tiles. */
    const val MOST_WIDE = 4

    /** P3: between the tiles, across and down. */
    val TILE_GAP: Dp = 12.dp

    /** P3: the narrowest a tile may be: room for a two-line label of about twelve letters at 16sp. */
    val TILE_LEAST_WIDTH: Dp = 140.dp

    /** P3: how tall each tile is (its picture above two lines of label). */
    val TILE_HEIGHT: Dp = 112.dp

    /** P3: whether [count] ways to start show as tiles rather than wide buttons. */
    fun tiles(count: Int): Boolean = count > MOST_WIDE

    /** How wide each button is with [perRow] of them across [width]. */
    fun buttonWidth(width: Dp, perRow: Int): Dp = itemWidth(width, perRow, GAP)

    /** P3: how wide each tile is with [perRow] of them across [width]. */
    fun tileWidth(width: Dp, perRow: Int): Dp = itemWidth(width, perRow, TILE_GAP)

    private fun itemWidth(width: Dp, perRow: Int, gap: Dp): Dp = (width - gap * (perRow - 1).coerceAtLeast(0)) / perRow.coerceAtLeast(1)

    /**
     * How many buttons go on each row, top to bottom, for [count] buttons across [width]: as few
     * rows as let each button be at least [LEAST_WIDTH] wide (each tile [TILE_LEAST_WIDTH], when
     * there are more than [MOST_WIDE]), the rows as even as can be (the first ones fuller). One
     * per row if even that is too narrow.
     */
    fun rows(width: Dp, count: Int): List<Int> {
        if (count <= 0) return emptyList()
        val tiles = tiles(count)
        val least = if (tiles) TILE_LEAST_WIDTH else LEAST_WIDTH
        fun wide(perRow: Int) = if (tiles) tileWidth(width, perRow) else buttonWidth(width, perRow)
        var rowCount = 1
        while (rowCount < count && wide(perRow(count, rowCount)) < least) rowCount++
        val per = perRow(count, rowCount)
        return List((count + per - 1) / per) { i -> minOf(per, count - i * per) }
    }

    /** P3: how tall the buttons or tiles are, all rows and the gaps between them, for [count] across [width]. */
    fun height(width: Dp, count: Int): Dp {
        val rows = rows(width, count).size
        if (rows == 0) return 0.dp
        return if (tiles(count)) TILE_HEIGHT * rows + TILE_GAP * (rows - 1) else HEIGHT * rows + GAP * (rows - 1)
    }

    private fun perRow(count: Int, rowCount: Int): Int = (count + rowCount - 1) / rowCount
}

/** The home screen's big buttons ([actions]), across the width there is (see [HomeLayout]). */
@Composable
internal fun HomeActions(actions: List<HomeAction>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val rows = HomeLayout.rows(maxWidth, actions.size)
        val perRow = rows.firstOrNull() ?: return@BoxWithConstraints
        val tiles = HomeLayout.tiles(actions.size) // P3
        val gap = if (tiles) HomeLayout.TILE_GAP else HomeLayout.GAP
        val width = if (tiles) HomeLayout.tileWidth(maxWidth, perRow) else HomeLayout.buttonWidth(maxWidth, perRow)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            var first = 0
            for (n in rows) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
                    for (a in actions.subList(first, first + n)) {
                        if (tiles) HomeActionTile(a, Modifier.width(width)) else HomeActionButton(a, Modifier.width(width))
                    }
                }
                first += n
            }
        }
    }
}

/** P3: one smaller tile: its own picture above its label (on two lines if it must), white on its colour. */
@Composable
private fun HomeActionTile(a: HomeAction, modifier: Modifier) {
    Column(
        modifier.height(HomeLayout.TILE_HEIGHT).clip(RoundedCornerShape(22.dp)).background(a.fill)
            .clickable(role = Role.Button, onClickLabel = a.label, onClick = a.onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KidIcon(a.glyph, Color.White, Modifier.size(46.dp), paint = Color.White.copy(alpha = 0.25f))
        Spacer(Modifier.height(4.dp))
        Text(
            a.label,
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One big button: its own picture and its label (on two lines if it must), white on its colour. */
@Composable
private fun HomeActionButton(a: HomeAction, modifier: Modifier) {
    Row(
        modifier.height(HomeLayout.HEIGHT).clip(RoundedCornerShape(24.dp)).background(a.fill)
            .clickable(role = Role.Button, onClickLabel = a.label, onClick = a.onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        KidIcon(a.glyph, Color.White, Modifier.size(52.dp), paint = Color.White.copy(alpha = 0.25f))
        Spacer(Modifier.width(12.dp))
        Text(
            a.label,
            color = Color.White,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
