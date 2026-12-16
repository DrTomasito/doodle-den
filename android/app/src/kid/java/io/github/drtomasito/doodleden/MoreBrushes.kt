package io.github.drtomasito.doodleden

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How many of the special brushes go on a row of the "More" tray. */
internal const val MORE_BRUSHES_PER_ROW = 5

/**
 * The "More" tray: the special brushes as big buttons, a picture over a short name, in rows of
 * [MORE_BRUSHES_PER_ROW]; the one painting now ([current]) filled. Tapping one picks it.
 * [available] says which can be used (a brush the library doesn't have shows faded).
 * P3 (bug B11): each picture is a real stroke made by that brush ([preview], white on clear, as
 * ProCraft's brush library draws it), shown in the colour painting now ([paint]) on cream; its
 * icon shows until the stroke is ready ([loadPreviews] makes them, off the main thread, once).
 */
@Composable
internal fun MoreBrushes(
    brushes: List<KidBrush>,
    available: (KidBrush) -> Boolean,
    current: String?,
    paint: Color,
    onPick: (KidBrush) -> Unit,
    onClose: () -> Unit,
    preview: (KidBrush) -> ImageBitmap? = { null }, // P3
    loadPreviews: suspend () -> Unit = {}, // P3
) {
    LaunchedEffect(Unit) { loadPreviews() }
    KidSheet(onDismiss = onClose, maxWidth = 840.dp) {
        Text("More brushes", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        for (row in brushes.chunked(MORE_BRUSHES_PER_ROW)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (brush in row) {
                    BrushTile(brush, preview(brush), paint, selected = current == brush.id, enabled = available(brush)) { onPick(brush) }
                }
            }
        }
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), onClick = onClose)
    }
}

/** P3: the colour a brush's stroke is shown in on the tray's cream: [paint], or ink if it would hardly show there (white, pale yellow). */
internal fun strokeInk(paint: Color): Color = if (paint.luminance() > STROKE_PALEST) Kid.Ink.copy(alpha = 0.55f) else paint

/** P3: the palest colour (by luminance) a stroke is shown in on cream. */
private const val STROKE_PALEST = 0.8f

/** P3: one special brush: its stroke (or its icon until the stroke is ready) on cream, its name below. */
@Composable
private fun BrushTile(brush: KidBrush, picture: ImageBitmap?, paint: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        Modifier.width(128.dp).height(108.dp).clip(RoundedCornerShape(20.dp)).background(fill)
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = brush.label, onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(14.dp)).background(Kid.Paper), contentAlignment = Alignment.Center) {
            if (picture != null) {
                Image(
                    picture,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    // the stroke is white: multiplied by the colour, it is that colour
                    colorFilter = ColorFilter.tint(strokeInk(paint), BlendMode.Modulate),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
                )
            } else {
                KidIcon(brush.icon.glyph(), Kid.Ink, Modifier.size(44.dp), paint)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(brush.label, color = ink, fontSize = if (brush.label.length > 8) 13.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
    }
}
