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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Polish round 1: the home screen's big buttons, laid out to fit any width. One row of equal
// buttons when each can be at least HomeLayout.LEAST_WIDTH wide, else two rows (2 + 2 for four,
// 2 + 1 for three), the last row centred. Chosen by the width measured, not by how the tablet is held.

internal object HomeLayout {
    /** Between the buttons, across and down. */
    val GAP: Dp = 16.dp

    /** The narrowest a button may be: room for its picture and a two-line label at 20sp. */
    val LEAST_WIDTH: Dp = 260.dp

    /** How tall each button is (two lines of label fit). */
    val HEIGHT: Dp = 96.dp

    /** How wide each button is with [perRow] of them across [width]. */
    fun buttonWidth(width: Dp, perRow: Int): Dp = (width - GAP * (perRow - 1).coerceAtLeast(0)) / perRow.coerceAtLeast(1)

    /**
     * How many buttons go on each row, top to bottom, for [count] buttons across [width]: as few
     * rows as let each button be at least [LEAST_WIDTH] wide, the rows as even as can be (the
     * first ones fuller). One per row if even that is too narrow.
     */
    fun rows(width: Dp, count: Int): List<Int> {
        if (count <= 0) return emptyList()
        var rowCount = 1
        while (rowCount < count && buttonWidth(width, perRow(count, rowCount)) < LEAST_WIDTH) rowCount++
        val per = perRow(count, rowCount)
        return List((count + per - 1) / per) { i -> minOf(per, count - i * per) }
    }

    private fun perRow(count: Int, rowCount: Int): Int = (count + rowCount - 1) / rowCount
}

/** The home screen's big buttons ([actions]), across the width there is (see [HomeLayout]). */
@Composable
internal fun HomeActions(actions: List<HomeAction>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val rows = HomeLayout.rows(maxWidth, actions.size)
        val perRow = rows.firstOrNull() ?: return@BoxWithConstraints
        val width = HomeLayout.buttonWidth(maxWidth, perRow)
        Column(verticalArrangement = Arrangement.spacedBy(HomeLayout.GAP)) {
            var first = 0
            for (n in rows) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HomeLayout.GAP, Alignment.CenterHorizontally)) {
                    for (a in actions.subList(first, first + n)) HomeActionButton(a, Modifier.width(width))
                }
                first += n
            }
        }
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
