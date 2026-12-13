package io.github.drtomasito.doodleden

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Polish round 1: the brush rail fits the height there is (a flip book's strip of frames leaves
// less of it, the tablet lying down). The buttons and gaps shrink first, never below a 56dp touch
// target; only past that do the brushes scroll, the Eraser kept in view at the bottom.

/** One button on the rail. */
internal data class RailButton(
    val label: String,
    val glyph: KidGlyph,
    val paint: Color = Kid.Ink,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** A rail's buttons' height and the gap between them. */
internal data class RailFit(val button: Dp, val gap: Dp, val scrolls: Boolean)

internal object RailLayout {
    val MOST: Dp = 66.dp
    val LEAST: Dp = 56.dp
    private val GAPS = listOf(6.dp, 4.dp, 2.dp)

    /** The line between the brushes and the Eraser. */
    val DIVIDER: Dp = 2.dp

    /** The panel's own padding, top and bottom together. */
    val PADDING: Dp = 16.dp

    /** How tall the rail's [count] buttons (the Eraser included) and their gaps fit [height] (the panel's padding included). */
    fun fit(height: Dp, count: Int): RailFit {
        val n = count.coerceAtLeast(1)
        val room = height - PADDING - DIVIDER
        for (gap in GAPS) {
            // (n buttons; n - 2 gaps among the brushes, and one each side of the line)
            val button = (room - gap * n) / n
            if (button >= LEAST) return RailFit(minOf(button, MOST), gap, scrolls = false)
        }
        return RailFit(LEAST, GAPS.last(), scrolls = true)
    }
}

/** The rail: [brushes] top to bottom (scrolling only if they can't fit), a line, and the [eraser], always in view. */
@Composable
internal fun KidRail(brushes: List<RailButton>, eraser: RailButton, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val fit = RailLayout.fit(maxHeight, brushes.size + 1)
        KidPanel {
            Column(verticalArrangement = Arrangement.spacedBy(fit.gap), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(fit.gap),
                ) {
                    for (b in brushes) RailToolButton(b, fit.button)
                }
                Box(Modifier.width(RAIL_WIDTH).height(RailLayout.DIVIDER).background(Kid.Line))
                RailToolButton(eraser, fit.button)
            }
        }
    }
}

@Composable
private fun RailToolButton(b: RailButton, height: Dp) {
    KidToolButton(b.label, b.glyph, paint = b.paint, selected = b.selected, enabled = b.enabled, width = RAIL_WIDTH, height = height, onClick = b.onClick)
}

private val RAIL_WIDTH = 88.dp
