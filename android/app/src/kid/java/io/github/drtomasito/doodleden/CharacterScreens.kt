package io.github.drtomasito.doodleden

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import kotlin.math.atan2
import kotlin.math.hypot

// Milestone 12, Character mode, on the screen: the skeleton tiles, the gate that makes a new
// character's layers before the drawing shows, the guide drawn over the canvas, the gallery's
// badge, and the pictures of a character (the home button's, the part buttons').

/** The home screen's button colour for a new character. */
internal val CharacterFill = Color(0xFFD6336C)

/** The guide's lines, and the part chosen. */
private val GuideLine = Color(0xFF4A86E8)
private val GuideChosen = Kid.Accent

// ---- picking a skeleton ----

/** New character tapped: the skeleton tiles, over the home screen (nothing otherwise). */
@Composable
internal fun CharacterPicker(
    character: KidCharacter,
    canvasSize: (Int, Int) -> Pair<Int, Int> = { w, h -> SettingsRules.canvasSize(w, h, landscapeOnly = false) }, // P5
) {
    if (!character.picking) return
    val root = LocalView.current.rootView
    SkeletonTiles(
        onPick = { skeleton ->
            // a canvas the size of the screen, as a new drawing has (P5: lying down or standing up as
            // the tablet is held; the guide's square fits either way)
            val (w, h) = canvasSize(root.width, root.height)
            character.start(skeleton, w, h)
        },
        onClose = character::cancelPick,
    )
}

/** Three big tiles, Two legs, Four legs and Wings, each with its mannequin; and Not now. */
@Composable
internal fun SkeletonTiles(onPick: (Skeleton) -> Unit, onClose: () -> Unit) {
    KidSheet(onDismiss = onClose, maxWidth = 860.dp) {
        Text("Pick a body", color = Kid.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val gap = 16.dp
            val tile = min(230.dp, (maxWidth - gap * 2) / 3)
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (s in Skeleton.entries) SkeletonTile(s, tile) { onPick(s) }
            }
        }
        KidWideButton("Not now", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(220.dp), height = 72.dp, onClick = onClose)
    }
}

@Composable
private fun SkeletonTile(skeleton: Skeleton, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(
        Modifier.width(width).clip(RoundedCornerShape(26.dp)).background(Color.White)
            .border(2.dp, Kid.Line, RoundedCornerShape(26.dp))
            .clickable(role = Role.Button, onClickLabel = skeleton.label, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(width * 0.78f)) { drawMannequin(skeleton, null, Kid.Ink, CharacterFill.copy(alpha = 0.25f), withTail = true) }
        Spacer(Modifier.height(8.dp))
        Text(skeleton.label, color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// ---- the gate ----

/**
 * The drawing screen ([content]), once a new character's layers are made (nothing shows for that
 * moment). While a character shows: its surround light, two fingers' undo grouped as the Undo
 * button's, and a stroke stopped by a hidden part asks what to do. Any other drawing passes through.
 */
@Composable
internal fun CharacterGate(character: KidCharacter, content: @Composable () -> Unit) {
    if (character.setupPending != null) {
        // (before the canvas view is made: so making the layers is no undo step)
        LaunchedEffect(Unit) { character.finishSetup() }
        Box(Modifier.fillMaxSize().background(Kid.Surround))
        return
    }
    Box(Modifier.fillMaxSize()) {
        content()
        character.blocked?.let { why ->
            PartBlockedQuestion(why, character.blockedLayer, onFix = { character.answerBlocked(true) }, onNo = { character.answerBlocked(false) })
        }
    }
    LaunchedEffect(character) {
        // after the drawing screen's own start, a frame on
        withFrameNanos { }
        character.opened()
    }
    LaunchedEffect(character) {
        val before = character.noticeId
        snapshotFlow { character.noticeId }.collect { if (it != null && it != before) character.noticeSeen() }
    }
    // the app back in front: the engine's settings read again may put the dark surround back
    LifecycleResumeEffect(character) {
        character.keepSurround()
        onPauseOrDispose { }
    }
    DisposableEffect(character) { onDispose { character.closed() } }
}

/** "The Head layer is hidden" (or locked): show (unlock) it, or not now. */
@Composable
private fun PartBlockedQuestion(why: CanvasViewModel.Blocked, layer: String, onFix: () -> Unit, onNo: () -> Unit) {
    val name = layer.ifBlank { "This" }
    val (said, fix) = when (why) {
        CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> "The $name is hidden." to "Show it"
        CanvasViewModel.Blocked.LOCKED -> "The $name is locked." to "Unlock it"
        else -> "This part can't be painted on." to null
    }
    KidSheet(onDismiss = onNo) {
        Text(said, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (fix != null) KidWideButton(fix, null, Kid.Accent, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onFix)
            KidWideButton(if (fix != null) "Not now" else "OK", null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

// ---- the guide over the canvas ----

/**
 * A character's guide: the mannequin, faint, where each part goes on the canvas, the part chosen
 * filled in. Drawn over the canvas view by the screen (never in the drawing, so never in its
 * picture, its saved file or Photos), following the canvas as it is pinched and moved. It takes
 * no touches. Nothing for any other drawing, or with the guide's eye shut.
 */
@Composable
internal fun CharacterGuideLayer(character: KidCharacter) {
    val p = character.picture ?: return
    if (!character.guideShown) return
    val canvasPx = remember(p.skeleton) { character.canvasSize() }
    if (canvasPx.first <= 0 || canvasPx.second <= 0) return
    val density = LocalDensity.current
    val lineDp = with(density) { 3.dp.toPx() }
    val matrix = remember { android.graphics.Matrix() }
    val values = remember { FloatArray(9) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val place = remember(canvasPx) { CharacterGuide.place(canvasPx.first, canvasPx.second) }
    val chosen = p.current
    val parts = remember(p.skeleton, chosen) { CharacterGuide.drawn(p.skeleton, chosen) }
    // (made once, not on every frame of a pinch)
    val paths = remember(p.skeleton, place) {
        CharacterGuide.shapes(p.skeleton).mapValues { (_, list) -> guidePath(list, place.left, place.top, place.side) }
    }
    // (the view's matrix is the canvas view's own, and this lies right over it, as Smooth's picture does)
    Canvas(Modifier.fillMaxSize()) {
        val m = character.view
        if (m.size < 6) return@Canvas
        values[0] = m[0]; values[1] = m[2]; values[2] = m[4]
        values[3] = m[1]; values[4] = m[3]; values[5] = m[5]
        values[6] = 0f; values[7] = 0f; values[8] = 1f
        matrix.setValues(values)
        val scale = hypot(m[2], m[3]).takeIf { it > 1e-4f } ?: return@Canvas
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.concat(matrix)
            for (part in parts) {
                val path = paths[part] ?: continue
                if (part == chosen) {
                    paint.style = Paint.Style.FILL
                    paint.color = GuideChosen.copy(alpha = 0.22f).toArgb()
                    nc.drawPath(path, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = lineDp * 1.4f / scale
                    paint.color = GuideChosen.copy(alpha = 0.75f).toArgb()
                } else {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = lineDp / scale
                    paint.color = GuideLine.copy(alpha = 0.45f).toArgb()
                }
                nc.drawPath(path, paint)
            }
            nc.restore()
        }
    }
}

/**
 * [shapes] (in the guide's square) as one outline, the square put at ([left], [top]) [side] wide:
 * overlapping shapes joined, so a part's outline is its own and its fill even.
 */
internal fun guidePath(shapes: List<GuideShape>, left: Float, top: Float, side: Float): android.graphics.Path {
    val out = android.graphics.Path()
    out.fillType = android.graphics.Path.FillType.WINDING
    // (a shape the platform can't make is left out, rather than the screen stopping)
    for (s in shapes) runCatching {
        val one = android.graphics.Path()
        when (s) {
            is GuideShape.Circle -> one.addCircle(left + s.x * side, top + s.y * side, s.r * side, android.graphics.Path.Direction.CW)
            is GuideShape.Oval -> one.addOval(
                RectF(left + (s.x - s.rx) * side, top + (s.y - s.ry) * side, left + (s.x + s.rx) * side, top + (s.y + s.ry) * side),
                android.graphics.Path.Direction.CW,
            )
            is GuideShape.Bar -> {
                val x1 = left + s.x1 * side
                val y1 = top + s.y1 * side
                val x2 = left + s.x2 * side
                val y2 = top + s.y2 * side
                val r = s.r * side
                val length = hypot(x2 - x1, y2 - y1)
                // a rounded bar lying along x from the origin, turned and moved onto its ends
                one.addRoundRect(RectF(-r, -r, length + r, r), r, r, android.graphics.Path.Direction.CW)
                val turn = android.graphics.Matrix()
                turn.setRotate(Math.toDegrees(atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())).toFloat())
                turn.postTranslate(x1, y1)
                one.transform(turn)
            }
        }
        // (joined where the platform can; else laid side by side, which fills the same)
        if (out.isEmpty) {
            out.set(one)
        } else if (!runCatching { out.op(one, android.graphics.Path.Op.UNION) }.getOrDefault(false)) {
            out.addPath(one)
        }
        Unit
    }
    return out
}

// ---- pictures ----

/**
 * The [skeleton]'s mannequin filling the space: every part in [fill] with [ink] lines, and
 * [highlight] (if any) filled with [ink]. [withTail]: the tail drawn on two legs and wings too.
 */
internal fun DrawScope.drawMannequin(skeleton: Skeleton, highlight: CharacterPart?, ink: Color, fill: Color, withTail: Boolean = false) {
    val side = size.minDimension
    val left = (size.width - side) / 2f
    val top = (size.height - side) / 2f
    val shapes = CharacterGuide.shapes(skeleton)
    val line = Stroke(width = side * 0.045f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val parts = CharacterGuide.drawn(skeleton, highlight).let { drawn ->
        if (withTail && CharacterPart.TAIL !in drawn) listOf(CharacterPart.TAIL) + drawn else drawn
    }
    for (part in parts) {
        val path = guidePath(shapes[part].orEmpty(), left, top, side).asComposePath()
        drawPath(path, if (part == highlight) ink else fill)
        drawPath(path, ink, style = line)
    }
}

/** A face, [part] the mood: a circle with eyes and a smile, a frown, or an O. */
internal fun DrawScope.drawFace(part: CharacterPart?, ink: Color, fill: Color) {
    val w = size.width
    val h = size.height
    val c = Offset(w / 2f, h / 2f)
    val r = size.minDimension * 0.44f
    val line = Stroke(width = size.minDimension * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawCircle(fill, r, c)
    drawCircle(ink, r, c, style = line)
    val eyeY = c.y - r * 0.25f
    drawCircle(ink, r * 0.11f, Offset(c.x - r * 0.38f, eyeY))
    drawCircle(ink, r * 0.11f, Offset(c.x + r * 0.38f, eyeY))
    when (part) {
        CharacterPart.FACE_SAD -> {
            val mouth = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - r * 0.42f, c.y + r * 0.52f)
                quadraticTo(c.x, c.y + r * 0.12f, c.x + r * 0.42f, c.y + r * 0.52f)
            }
            drawPath(mouth, ink, style = line)
        }
        CharacterPart.FACE_SURPRISED -> drawCircle(ink, r * 0.2f, Offset(c.x, c.y + r * 0.38f), style = line)
        else -> {
            val mouth = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - r * 0.45f, c.y + r * 0.2f)
                quadraticTo(c.x, c.y + r * 0.68f, c.x + r * 0.45f, c.y + r * 0.2f)
            }
            drawPath(mouth, ink, style = line)
        }
    }
}

/** The guide's button picture: the mannequin's lines, dashed and faint. */
internal fun DrawScope.drawGuideIcon(ink: Color) {
    val side = size.minDimension
    val left = (size.width - side) / 2f
    val top = (size.height - side) / 2f
    val shapes = CharacterGuide.shapes(Skeleton.TWO_LEGS)
    val dashed = Stroke(
        width = side * 0.045f,
        cap = StrokeCap.Round,
        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(side * 0.08f, side * 0.07f)),
    )
    for (part in CharacterGuide.drawn(Skeleton.TWO_LEGS, null)) {
        drawPath(guidePath(shapes[part].orEmpty(), left, top, side).asComposePath(), ink, style = dashed)
    }
}

/** The home screen's New character picture (KidIcons' CHARACTER): the two-legged mannequin, in [paint] with [ink] lines. */
internal fun DrawScope.drawCharacterGlyph(ink: Color, paint: Color) = drawMannequin(Skeleton.TWO_LEGS, null, ink, paint)

/** The badge on a character's card in the gallery. */
@Composable
internal fun CharacterBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.padding(10.dp).clip(RoundedCornerShape(14.dp)).background(CharacterFill).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(22.dp)) { drawMannequin(Skeleton.TWO_LEGS, null, Color.White, Color.White.copy(alpha = 0.3f)) }
        Spacer(Modifier.width(6.dp))
        Text("Character", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
