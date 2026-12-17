package io.github.drtomasito.doodleden

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Milestone 12, Character mode: the bar of part buttons, as the coloring bar has its layers (a
// column beside the canvas with the tablet lying down, a strip along the bottom held upright).
// Each part's button has its mannequin with the part filled in, and an eye; then Faces (opening
// Happy, Sad and Surprised) and the guide's eye.

/** A character's bar (nothing for any other drawing): a column, or a strip if [horizontal]. */
@Composable
internal fun CharacterBar(character: KidCharacter, modifier: Modifier = Modifier, horizontal: Boolean = false, onMove: (() -> Unit)? = null) { // A2: onMove
    val p = character.picture ?: return
    CharacterPanel(
        skeleton = p.skeleton,
        current = p.current,
        hidden = p.hidden,
        facesOpen = character.facesOpen,
        shownFace = p.shownFace,
        guideShown = character.guideShown,
        onPick = character::pick,
        onEye = character::toggleEye,
        onFaces = character::toggleFaces,
        onGuide = character::toggleGuide,
        modifier = modifier,
        horizontal = horizontal,
        onMove = onMove, // A2
    )
}

/** A character's bar as a strip, centred, for the drawing screen's bottom column while the tablet is upright. */
@Composable
internal fun CharacterStrip(character: KidCharacter, onMove: (() -> Unit)? = null) { // A2: onMove
    if (character.picture == null) return
    Column {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CharacterBar(character, horizontal = true, onMove = onMove) // A2
        }
        Spacer(Modifier.height(10.dp))
    }
}

/** The bar's sizes, dp. */
internal object CharacterBarSizes {
    /** A part's button and its eye, side by side, in the column (as wide as the coloring bar's). */
    const val PART = 132f
    const val EYE = 56f
    const val COLUMN = PART + ColoringBarSizes.GAP + EYE

    /** On the strip. */
    const val STRIP_PART = 104f
    const val STRIP_INNER_GAP = 4f
    const val STRIP_TOOL = 96f

    /** The column's rows: the parts, Faces, the guide, and the faces while open. */
    fun columnRows(parts: Int, facesOpen: Boolean): Int = parts + 2 + (if (facesOpen) CharacterRules.FACES.size else 0)

    /** How many parts (button and eye) go on each of the strip's rows in [width] dp: at least one. */
    fun stripPerRow(width: Float): Int {
        val item = STRIP_PART + STRIP_INNER_GAP + EYE + ColoringBarSizes.GAP
        return ((width - ColoringBarSizes.PANEL + ColoringBarSizes.GAP) / item).toInt().coerceAtLeast(1)
    }
}

/**
 * The part buttons of [skeleton] (head to tail), each with its eye; then Faces and, while open,
 * the three faces (the one showing in full, the others faded); then the guide and its eye. A
 * column whose buttons are as tall as fit (56dp to 72dp, then it scrolls), or if [horizontal] a
 * strip: the parts in as many rows as the width needs, the faces and the guide on a row under them.
 */
@Composable
internal fun CharacterPanel(
    skeleton: Skeleton,
    current: CharacterPart?,
    hidden: Set<CharacterPart>,
    facesOpen: Boolean,
    shownFace: CharacterPart?,
    guideShown: Boolean,
    onPick: (CharacterPart) -> Unit,
    onEye: (CharacterPart) -> Unit,
    onFaces: () -> Unit,
    onGuide: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    onMove: (() -> Unit)? = null, // A2: Make it move! (PuppetStage.kt), first in the bar
) {
    val parts = CharacterRules.parts(skeleton)
    val gap = ColoringBarSizes.GAP.dp
    val partRow: @Composable (CharacterPart, Dp, Dp, Dp) -> Unit = { part, width, height, inner ->
        Row(horizontalArrangement = Arrangement.spacedBy(inner), verticalAlignment = Alignment.CenterVertically) {
            ColoringButton(part.label, selected = current == part, faded = part in hidden, width = width, height = height, onClick = { onPick(part) }) { ink ->
                drawMannequin(skeleton, part, ink, ink.copy(alpha = 0.18f))
            }
            PartEye(part.label, shown = part !in hidden, height = height) { onEye(part) }
        }
    }
    val faces: @Composable (Dp, Dp) -> Unit = { width, height ->
        ColoringButton("Faces", selected = facesOpen, width = width, height = height, onClick = onFaces) { ink -> drawFace(CharacterPart.FACE_HAPPY, ink, Color.Transparent) }
        if (facesOpen) {
            for (face in CharacterRules.FACES) {
                ColoringButton(face.label, selected = current == face, faded = face != shownFace, width = width, height = height, onClick = { onPick(face) }) { ink ->
                    drawFace(face, ink, Color(0xFFFFE3B3))
                }
            }
        }
    }
    val guide: @Composable (Dp, Dp, Dp) -> Unit = { width, height, inner ->
        Row(horizontalArrangement = Arrangement.spacedBy(inner), verticalAlignment = Alignment.CenterVertically) {
            ColoringButton("Guide", selected = false, faded = !guideShown, width = width, height = height, onClick = onGuide) { ink -> drawGuideIcon(ink) }
            PartEye("Guide", shown = guideShown, height = height, onClick = onGuide)
        }
    }
    if (horizontal) {
        BoxWithConstraints(modifier) {
            val per = CharacterBarSizes.stripPerRow(maxWidth.value)
            KidPanel {
                Column(verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
                    for (row in parts.chunked(per)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                            for (part in row) partRow(part, CharacterBarSizes.STRIP_PART.dp, 72.dp, CharacterBarSizes.STRIP_INNER_GAP.dp)
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        if (onMove != null) MakeItMoveButton(CharacterBarSizes.STRIP_PART.dp + CharacterBarSizes.EYE.dp, 72.dp, onMove) // A2
                        faces(CharacterBarSizes.STRIP_TOOL.dp, 72.dp)
                        Box(Modifier.width(2.dp).height(56.dp).background(Kid.Line))
                        guide(CharacterBarSizes.STRIP_PART.dp, 72.dp, CharacterBarSizes.STRIP_INNER_GAP.dp)
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(modifier) {
        val rowHeight = ColoringBarSizes.buttonHeight(maxHeight.value, CharacterBarSizes.columnRows(parts.size, facesOpen) + (if (onMove != null) 1 else 0)).dp // A2: a row for Make it move!
        KidPanel {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (onMove != null) MakeItMoveButton(CharacterBarSizes.COLUMN.dp, rowHeight, onMove) // A2
                for (part in parts) partRow(part, CharacterBarSizes.PART.dp, rowHeight, gap)
                Box(Modifier.width(CharacterBarSizes.COLUMN.dp).height(2.dp).background(Kid.Line))
                faces(CharacterBarSizes.COLUMN.dp, rowHeight)
                guide(CharacterBarSizes.PART.dp, rowHeight, gap)
            }
        }
    }
}

/** A part's eye (the guide's too): open while it shows, shut while it is hidden. */
@Composable
private fun PartEye(label: String, shown: Boolean, height: Dp, onClick: () -> Unit) {
    val words = if (shown) "Hide $label" else "Show $label"
    Box(
        Modifier.size(width = CharacterBarSizes.EYE.dp, height = height).clip(RoundedCornerShape(18.dp)).background(Kid.Button)
            .clickable(role = Role.Button, onClickLabel = words, onClick = onClick)
            .semantics { contentDescription = words },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp).alpha(if (shown) 1f else 0.6f)) { drawPartEye(Kid.Ink, shown) }
    }
}

/** An eye, open or shut (a line across). */
private fun DrawScope.drawPartEye(ink: Color, open: Boolean) {
    val w = size.width
    val h = size.height
    val line = Stroke(width = w * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val eye = Path().apply {
        moveTo(w * 0.06f, h * 0.5f)
        quadraticTo(w * 0.5f, h * 0.05f, w * 0.94f, h * 0.5f)
        quadraticTo(w * 0.5f, h * 0.95f, w * 0.06f, h * 0.5f)
        close()
    }
    drawPath(eye, ink, style = line)
    drawCircle(ink, w * 0.13f, Offset(w * 0.5f, h * 0.5f))
    if (!open) drawLine(ink, Offset(w * 0.12f, h * 0.12f), Offset(w * 0.88f, h * 0.88f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
}
