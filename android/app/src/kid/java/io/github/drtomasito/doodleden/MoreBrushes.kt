package io.github.drtomasito.doodleden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How many of the special brushes go on a row of the "More" tray. */
internal const val MORE_BRUSHES_PER_ROW = 5

/**
 * The "More" tray: the special brushes as big buttons, a picture over a short name, in rows of
 * [MORE_BRUSHES_PER_ROW]; the one painting now ([current]) filled. Tapping one picks it.
 * [available] says which can be used (a brush the library doesn't have shows faded).
 */
@Composable
internal fun MoreBrushes(
    brushes: List<KidBrush>,
    available: (KidBrush) -> Boolean,
    current: String?,
    paint: Color,
    onPick: (KidBrush) -> Unit,
    onClose: () -> Unit,
) {
    KidSheet(onDismiss = onClose, maxWidth = 760.dp) {
        Text("More brushes", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        for (row in brushes.chunked(MORE_BRUSHES_PER_ROW)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (brush in row) {
                    KidToolButton(
                        brush.label,
                        brush.icon.glyph(),
                        paint = paint,
                        selected = current == brush.id,
                        enabled = available(brush),
                        width = 112.dp,
                        height = 100.dp,
                    ) { onPick(brush) }
                }
            }
        }
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), onClick = onClose)
    }
}
