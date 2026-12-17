package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Animation A2: the Stage. His character in the middle on the kid paper colour, as large as fits,
// a soft shadow under it; it breathes and, as it first appears, waves. Big round handles on the
// hands, feet, head, tail tip and wing tips: dragging one bends that limb (A1's PuppetSolve.reach).
// One finger on the character moves it; two fingers move, pinch and twist it; Reset puts it back.
// Faces swaps the faces he drew; Fix joints shows a fat dot on every joint (and the ends) to drag
// where it really is (kept with the puppet); Draw goes back to the drawing.
//
// Made of plain pieces taking state and lambdas (StageState, PuppetStage), so the screen tests run
// on a wooden doll, and so the next sessions add to it with small hooks: PuppetStage's `bottom`
// slot is the row along the bottom (the Moves buttons, then the frames strip), its `rail` slot the
// extra rail buttons (Moves, My moves); StageState.play runs any motion on the character, and
// StageState.ghost draws a faint pose behind it (onion skin).

/** Something that moves the character on the Stage: the pose at [millis] since it started, or null once it is over. */
fun interface StageMotion {
    fun poseAt(millis: Long): Pose?

    companion object {
        /** [move] played on [puppet] [times] times (PuppetPlay.FOREVER: until stopped). */
        fun of(puppet: Puppet, move: Move, times: Int = 1): StageMotion {
            val length = PuppetPlay.length(move, times)
            return StageMotion { t ->
                when {
                    times != PuppetPlay.FOREVER && t > length -> null
                    else -> PuppetPlay.poseAt(puppet, move, t.toFloat(), times)
                }
            }
        }
    }
}

/** A dot of Fix joints: [bone]'s joint, or its tip if [tip] (a hand, a foot, the top of the head...). */
data class FixDot(val bone: String, val tip: Boolean)

/**
 * The Stage's state, with no engine: the puppet ([loaded]), his pose, where the character stands,
 * the face, Fix joints, and the stage clock. Positions are the stage canvas's pixels. [onFixed] is
 * told the puppet each time Fix joints is left with a joint moved (to keep it).
 */
class StageState(loaded: LoadedPuppet, private val onFixed: (Puppet) -> Unit = {}) {
    var loaded by mutableStateOf(loaded)
        private set

    val puppet: Puppet get() = loaded.puppet

    /** His pose (every bone named), as he left it. */
    var pose by mutableStateOf(PuppetSolve.drawnPose(loaded.puppet))
        private set

    /** The face chosen (null: the first he drew). */
    var face by mutableStateOf<CharacterPart?>(null)
        private set

    /** Where the character stands, stage pixels for its feet (null until the stage has a size). */
    var place by mutableStateOf<PuppetPlace?>(null)
        private set

    /** Where it stands at the start and after Reset: as large as fits, in the middle. */
    var home by mutableStateOf<PuppetPlace?>(null)
        private set

    /** The faces' buttons are open. */
    var facesOpen by mutableStateOf(false)
        private set

    /** Fix joints is showing. */
    var fixing by mutableStateOf(false)
        private set

    /** The handle being dragged (a bone's name). */
    var held by mutableStateOf<String?>(null)
        private set

    /** The joint or end being dragged in Fix joints. */
    var heldDot by mutableStateOf<FixDot?>(null)
        private set

    /** A faint pose drawn behind the character (the frame before, as onion skin), or none. */
    var ghost by mutableStateOf<Pose?>(null)

    /** Whether it breathes while nothing else moves it. */
    var breathes by mutableStateOf(true)

    /** The stage clock, milliseconds (moved on by the screen each frame). */
    var now by mutableLongStateOf(0L)
        private set

    private var motion by mutableStateOf<StageMotion?>(null)
    private var motionStart = 0L
    private var motionPose: Pose? = null
    private var waved = false
    private var width = 0f
    private var height = 0f
    private var grabOffset = PuppetPoint.ZERO

    /** The canvas-to-stage map while fixing: page = canvas × [fixScale] + [fixShift]. */
    private var fixScale = 1f
    private var fixShift = PuppetPoint.ZERO
    private var fixedAny = false

    /** Something plays on the character (a move). */
    val playing: Boolean get() = motion != null

    /** The stage is [w] × [h] pixels: the character placed in the middle, as large as fits (kept where he put it if the size didn't change). */
    fun layout(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val changed = w != width || h != height
        width = w
        height = h
        if (!changed && place != null) return
        val fit = fit()
        val before = home
        home = fit
        val cur = place
        place = if (cur == null || before == null) fit else cur.copy(x = cur.x - before.x + fit.x, y = cur.y - before.y + fit.y)
    }

    private fun fit(): PuppetPlace {
        val box = PuppetCanvas.drawnBox(puppet)
        // room above and beside for arms raised and legs kicked, and for the shadow below
        val s = min(width * 0.6f / box.width().coerceAtLeast(1f), height * 0.62f / box.height().coerceAtLeast(1f))
        return PuppetCanvas.mapping(puppet, s, width / 2f - box.centerX() * s, height * 0.52f - box.centerY() * s)
    }

    /** The clock moved on to [millis]: a motion that is over leaves its last pose. */
    fun tick(millis: Long) {
        now = millis
        val m = motion ?: return
        val p = m.poseAt(millis - motionStart)
        if (p == null) {
            motion = null
            motionPose?.let { pose = PuppetSolve.named(puppet, it.copy(face = null)) }
            motionPose = null
        } else {
            motionPose = p
        }
    }

    /** [m] plays on the character from now (in place of what played). */
    fun play(m: StageMotion) {
        held = null
        motion = m
        motionStart = now
        motionPose = m.poseAt(0)
    }

    /** What plays stops where it is. */
    fun stop() {
        motionPose?.let { pose = PuppetSolve.named(puppet, it.copy(face = null)) }
        motion = null
        motionPose = null
    }

    /** The little wave as the character first appears (once). */
    fun waveHello() {
        if (waved) return
        waved = true
        play(StageMotion.of(puppet, StageWave.move(puppet.skeleton)))
    }

    /** The pose showing now: what plays, else his pose breathing (not while a handle is held). */
    fun shownPose(): Pose {
        val base = motionPose?.takeIf { motion != null } ?: pose
        val withFace = if (face != null) base.copy(face = face) else base
        if (!breathes || held != null || motion != null || fixing) return withFace
        val breath = 1f + BREATH * sin(2.0 * PI * now / BREATH_MILLIS).toFloat()
        return withFace.copy(shift = withFace.shift.copy(stretch = withFace.shift.stretch * breath))
    }

    /** Where the character is drawn now (the place while fixing keeps the drawing still). */
    fun shownPlace(): PuppetPlace? = if (fixing) PuppetCanvas.mapping(puppet, fixScale, fixShift.x, fixShift.y) else place

    /** The character as it shows now, or null before the stage has a size. */
    fun frame(): PuppetFrame? {
        val at = shownPlace() ?: return null
        return PuppetSolve.solve(puppet, if (fixing) Pose(face = face) else shownPose(), at)
    }

    // ---- handles ----

    /** Every handle the character has (a bone's name) and where it is on the stage. */
    fun handlePoints(): Map<String, PuppetPoint> {
        val f = frame() ?: return emptyMap()
        return PuppetSkeletons.handles(puppet.skeleton).mapNotNull { h -> f.handlePoint(h.bone)?.let { h.bone to it } }.toMap()
    }

    /** A finger down at ([x], [y]): the nearest handle within [reach] is held. */
    fun grab(x: Float, y: Float, reach: Float): Boolean {
        if (fixing) return false
        val finger = PuppetPoint(x, y)
        val (bone, at) = handlePoints().entries.minByOrNull { it.value.distanceTo(finger) }?.toPair() ?: return false
        if (at.distanceTo(finger) > reach) return false
        // from the pose showing (a wave stopped where it is), without the breath
        stop()
        held = bone
        grabOffset = at - finger
        return true
    }

    /** The held handle's finger at ([x], [y]): the limb follows. */
    fun dragTo(x: Float, y: Float) {
        val bone = held ?: return
        val at = place ?: return
        pose = PuppetSolve.reach(puppet, pose, bone, PuppetPoint(x, y) + grabOffset, at)
    }

    /** The finger lifted: the pose stays as it is. */
    fun release() {
        held = null
    }

    /** Whether ([x], [y]) is on the character (inside the box of its pictures). */
    fun onCharacter(x: Float, y: Float): Boolean {
        val b = frame()?.let(PuppetCanvas::bounds) ?: return false
        return x in b.left..b.right && y in b.top..b.bottom
    }

    /** The whole character moved by ([dx], [dy]). */
    fun moveBy(dx: Float, dy: Float) {
        val p = place ?: return
        place = p.copy(x = p.x + dx, y = p.y + dy)
    }

    /** Two fingers: moved by ([panX], [panY]), sized by [zoom] and turned by [turn] degrees (clockwise) about ([cx], [cy]). */
    fun transform(panX: Float, panY: Float, zoom: Float, turn: Float, cx: Float, cy: Float) {
        val p = place ?: return
        val h = home ?: p
        val size = (p.size * zoom).coerceIn(h.size * 0.25f, h.size * 4f)
        val k = size / p.size
        val r = Math.toRadians(turn.toDouble())
        val co = cos(r).toFloat()
        val si = sin(r).toFloat()
        val dx = p.x - cx
        val dy = p.y - cy
        place = p.copy(
            x = cx + k * (co * dx - si * dy) + panX,
            y = cy + k * (si * dx + co * dy) + panY,
            size = size,
            turn = PuppetMath.normalize(p.turn + turn),
        )
    }

    /** Reset: standing as drawn, in the middle, its first face. */
    fun reset() {
        motion = null
        motionPose = null
        held = null
        pose = PuppetSolve.drawnPose(puppet)
        face = null
        place = home
    }

    // ---- faces ----

    fun toggleFaces() {
        facesOpen = !facesOpen
    }

    fun pickFace(f: CharacterPart) {
        if (f in puppet.faces) face = f
    }

    /** The face showing. */
    val shownFace: CharacterPart? get() = face?.takeIf { it in puppet.faces } ?: puppet.faces.firstOrNull()

    // ---- Fix joints ----

    /** Fix joints opened: the character as drawn, standing still where it stood at home. */
    fun startFixing() {
        stop()
        held = null
        facesOpen = false
        val h = home ?: return
        val a = PuppetSolve.anchor(puppet)
        fixScale = h.size
        fixShift = PuppetPoint(h.x - a.x * h.size, h.y - a.y * h.size)
        fixedAny = false
        fixing = true
    }

    /** Done: the joints kept (told to [onFixed] if any moved), and the character back on the stage as drawn. */
    fun doneFixing() {
        if (!fixing) return
        fixing = false
        heldDot = null
        if (fixedAny) {
            onFixed(puppet)
            pose = PuppetSolve.drawnPose(puppet)
            val f = fit()
            home = f
            place = f
        }
    }

    /** Every dot of Fix joints and where it is on the stage: each bone's joint, and the ends a handle moves. */
    fun fixDots(): Map<FixDot, PuppetPoint> {
        val out = LinkedHashMap<FixDot, PuppetPoint>()
        for (b in puppet.bones) out[FixDot(b.name, tip = false)] = toStage(b.joint)
        for (h in PuppetSkeletons.handles(puppet.skeleton)) puppet.bone(h.bone)?.let { out[FixDot(h.bone, tip = true)] = toStage(it.tip) }
        return out
    }

    private fun toStage(p: PuppetPoint) = PuppetPoint(p.x * fixScale + fixShift.x, p.y * fixScale + fixShift.y)

    private fun toCanvas(p: PuppetPoint) = PuppetPoint((p.x - fixShift.x) / fixScale, (p.y - fixShift.y) / fixScale)

    /** A finger down at ([x], [y]) in Fix joints: the nearest dot within [reach] is held. */
    fun grabDot(x: Float, y: Float, reach: Float): Boolean {
        if (!fixing) return false
        val finger = PuppetPoint(x, y)
        val (dot, at) = fixDots().entries.minByOrNull { it.value.distanceTo(finger) }?.toPair() ?: return false
        if (at.distanceTo(finger) > reach) return false
        heldDot = dot
        grabOffset = at - finger
        return true
    }

    /** The held dot's finger at ([x], [y]): that joint (or end) moves there. */
    fun dragDot(x: Float, y: Float) {
        val dot = heldDot ?: return
        val p = toCanvas(PuppetPoint(x, y) + grabOffset)
        val moved = if (dot.tip) PuppetSolve.moveTip(puppet, dot.bone, p) else PuppetSolve.moveJoint(puppet, dot.bone, p)
        if (moved !== puppet) {
            loaded = loaded.with(moved)
            fixedAny = true
        }
    }

    fun releaseDot() {
        heldDot = null
    }

    companion object {
        /** How much it rises and falls breathing (a share of its height), and how long a breath takes. */
        const val BREATH = 0.016f
        const val BREATH_MILLIS = 3200.0
    }
}

/** The little wave the character gives as it first appears, as an A1 Move (the Moves session's presets replace it). */
object StageWave {
    fun move(skeleton: Skeleton): Move {
        val s = PuppetSkeletons
        val frames: List<Pose> = if (skeleton == Skeleton.FOUR_LEGS) {
            // the near front paw lifted forward and waved, the head up a little
            val up = Pose().with(s.FRONT_LEG_1_UPPER, 25f).with(s.HEAD, -12f)
            listOf(up.with(s.FRONT_LEG_1_LOWER, 30f), up.with(s.FRONT_LEG_1_LOWER, 95f), up.with(s.FRONT_LEG_1_LOWER, 30f), up.with(s.FRONT_LEG_1_LOWER, 95f))
        } else {
            // the arm on the right of the picture (its left) up, the hand waving side to side, the head tilted
            val up = Pose().with(s.ARM_LEFT_UPPER, -15f).with(s.HEAD, 8f)
            val flap = skeleton == Skeleton.WINGS
            fun wings(p: Pose, k: Float) = if (flap) p.with(s.WING_LEFT, -25f * k).with(s.WING_RIGHT, 25f * k) else p
            listOf(
                wings(up.with(s.ARM_LEFT_LOWER, -75f), 0f),
                wings(up.with(s.ARM_LEFT_LOWER, -120f), 1f),
                wings(up.with(s.ARM_LEFT_LOWER, -70f), 0f),
                wings(up.with(s.ARM_LEFT_LOWER, -120f), 1f),
            )
        }
        val all = listOf(MoveFrame(Pose(), millis = 250)) + frames.map { MoveFrame(it, millis = 300) } + MoveFrame(Pose(), millis = 300)
        return Move("hello", "Hello", skeleton, all, end = SmoothEnd.ONCE, smooth = Smooth.LITTLE)
    }
}

/** The Stage's sizes, dp. */
internal object StageSizes {
    /** A handle as drawn, and how far from it a finger still takes it (a target well over 56dp across). */
    const val HANDLE = 20f
    const val HANDLE_REACH = 40f

    /** A dot of Fix joints as drawn, and its reach. */
    const val DOT = 15f
    const val DOT_REACH = 34f

    /** The rail's tiles. */
    const val TILE_WIDTH = 120f
    const val TILE_HEIGHT = 92f
}

private val HandleWhite = Color.White
private val JointOrange = Color(0xFFF08A24)
private val GoGreen = Color(0xFF2E9E5B)

/**
 * The Stage: [state]'s character, the top row (Home, Draw, Reset; Done while fixing), and the rail
 * (Faces, Fix joints, then [rail], the next sessions' buttons: Moves, My moves). [bottom] is the row
 * along the bottom (the Moves buttons, then the frames strip). [animate] runs the stage clock
 * (breathing, the wave): the tests turn it off.
 */
@Composable
fun PuppetStage(
    state: StageState,
    onHome: () -> Unit,
    onDraw: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    rail: @Composable ColumnScope.() -> Unit = {},
    bottom: @Composable () -> Unit = {},
) {
    BackHandler { if (state.fixing) state.doneFixing() else onHome() }
    if (animate) {
        LaunchedEffect(state) {
            val start = withFrameMillis { it } - state.now
            state.waveHello()
            while (true) withFrameMillis { state.tick(it - start) }
        }
    }
    Box(modifier.fillMaxSize().background(Kid.Paper)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            StageTop(state, onHome, onDraw)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                StageCanvas(state, Modifier.weight(1f).fillMaxHeight())
                if (!state.fixing) {
                    Spacer(Modifier.width(10.dp))
                    StageRail(state, rail)
                }
            }
            if (!state.fixing) bottom()
        }
    }
}

/** The top row: Home, Draw and Reset; while fixing, Done and what to do. */
@Composable
private fun StageTop(state: StageState, onHome: () -> Unit, onDraw: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.fixing) {
            KidWideButton("Done", null, GoGreen, Color.White, height = 72.dp, onClick = state::doneFixing)
            Text("Drag a dot to where the joint really is.", color = Kid.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            return@Row
        }
        KidWideButton("Home", KidGlyph.HOME, Kid.Button, Kid.Ink, height = 72.dp, onClick = onHome)
        KidWideButton("Draw", KidGlyph.PENCIL, Kid.Button, Kid.Ink, height = 72.dp, onClick = onDraw)
        Spacer(Modifier.weight(1f))
        KidWideButton("Reset", KidGlyph.UNDO, Kid.Button, Kid.Ink, height = 72.dp, onClick = state::reset)
    }
}

/** The rail: Faces (if he drew more than one) and its faces while open, Fix joints, then [more]. */
@Composable
private fun StageRail(state: StageState, more: @Composable ColumnScope.() -> Unit) {
    KidPanel {
        Column(
            Modifier.fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val faces = state.puppet.faces
            if (faces.size > 1) {
                StageTile("Faces", selected = state.facesOpen, onClick = state::toggleFaces) { ink -> drawSmile(ink) }
                if (state.facesOpen) {
                    for (f in faces) {
                        val part = state.puppet.parts.firstOrNull { it.face == f }
                        val pic = part?.let { state.loaded.picture(it) }
                        StageTile(f.label, selected = state.shownFace == f, onClick = { state.pickFace(f) }, picture = pic) { ink -> drawSmile(ink) }
                    }
                }
            }
            StageTile("Fix joints", selected = false, onClick = state::startFixing) { ink -> drawJointsIcon(ink) }
            more()
        }
    }
}

/** A rail tile: a picture over a short label (or, given [picture], his own drawing as the picture). */
@Composable
internal fun StageTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    width: Dp = StageSizes.TILE_WIDTH.dp,
    height: Dp = StageSizes.TILE_HEIGHT.dp,
    picture: android.graphics.Bitmap? = null,
    icon: DrawScope.(Color) -> Unit,
) {
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        Modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(fill)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (picture != null) {
            Image(picture.asImageBitmap(), contentDescription = null, modifier = Modifier.size(height * 0.5f).clip(RoundedCornerShape(10.dp)).background(Color.White))
        } else {
            Canvas(Modifier.size(height * 0.45f)) { icon(ink) }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** The character on the stage, its handles (or Fix joints' dots), and the fingers on it. */
@Composable
private fun StageCanvas(state: StageState, modifier: Modifier) {
    Canvas(
        modifier
            .clip(RoundedCornerShape(26.dp))
            .background(Kid.Paper)
            .border(1.5.dp, Kid.Line, RoundedCornerShape(26.dp))
            .onSizeChanged { state.layout(it.width.toFloat(), it.height.toFloat()) }
            .testTag(STAGE_TAG)
            .pointerInput(state) { stageTouches(state) },
    ) {
        val frame = state.frame() ?: return@Canvas
        val at = state.shownPlace() ?: return@Canvas
        val bounds = PuppetCanvas.bounds(frame)
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            if (bounds != null) PuppetCanvas.shadow(nc, at.x, at.y, bounds.width() * 0.75f)
            state.ghost?.takeIf { !state.fixing }?.let { g -> PuppetCanvas.draw(nc, PuppetSolve.solve(state.puppet, g, at), state.loaded::picture, alpha = 0.3f) }
            PuppetCanvas.draw(nc, frame, state.loaded::picture, alpha = if (state.fixing) 0.75f else 1f)
        }
        if (state.fixing) {
            drawBones(state)
            val r = StageSizes.DOT.dp.toPx()
            for ((dot, p) in state.fixDots()) {
                val c = Offset(p.x, p.y)
                val held = state.heldDot == dot
                if (dot.tip) {
                    drawCircle(HandleWhite, r * 0.85f, c)
                    drawCircle(JointOrange, r * 0.85f, c, style = Stroke(r * 0.35f))
                } else {
                    drawCircle(if (held) Kid.Accent else JointOrange, r * (if (held) 1.25f else 1f), c)
                    drawCircle(Color.White, r * 0.35f, c)
                }
            }
        } else {
            val r = StageSizes.HANDLE.dp.toPx()
            for ((bone, p) in state.handlePoints()) {
                val c = Offset(p.x, p.y)
                val held = state.held == bone
                drawCircle(Color(0x33000000), r * 1.08f, c + Offset(0f, r * 0.12f))
                drawCircle(if (held) Kid.Accent else HandleWhite, r, c)
                drawCircle(Kid.Accent, r, c, style = Stroke(r * 0.24f))
            }
        }
    }
}

/** Fix joints: each bone as a line from its joint to its tip, faint. */
private fun DrawScope.drawBones(state: StageState) {
    val dots = state.fixDots()
    val w = 4.dp.toPx()
    for (b in state.puppet.bones) {
        val j = dots[FixDot(b.name, false)] ?: continue
        val t = dots[FixDot(b.name, true)] ?: state.puppet.bones.firstOrNull { it.parent == b.name && it.joint.distanceTo(b.tip) <= PuppetSolve.JOINT_MEETS }?.let { dots[FixDot(it.name, false)] }
            ?: continue
        drawLine(JointOrange.copy(alpha = 0.55f), Offset(j.x, j.y), Offset(t.x, t.y), strokeWidth = w, cap = StrokeCap.Round)
    }
}

/** The fingers on the stage: a handle dragged, the character moved by one finger, moved, pinched and twisted by two; in Fix joints, a dot dragged. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.stageTouches(state: StageState) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var mode = when {
            state.fixing -> if (state.grabDot(down.position.x, down.position.y, StageSizes.DOT_REACH.dp.toPx())) 'D' else '-'
            state.grab(down.position.x, down.position.y, StageSizes.HANDLE_REACH.dp.toPx()) -> 'H'
            state.onCharacter(down.position.x, down.position.y) -> 'M'
            else -> '-'
        }
        if (mode != '-') down.consume()
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2 && !state.fixing) {
                if (mode == 'H') state.release()
                mode = '2'
                val c = event.calculateCentroid(useCurrent = false)
                val pan = event.calculatePan()
                state.transform(pan.x, pan.y, event.calculateZoom(), event.calculateRotation(), c.x, c.y)
                event.changes.forEach { it.consume() }
                continue
            }
            val ch = pressed.first()
            when (mode) {
                'H' -> state.dragTo(ch.position.x, ch.position.y)
                'D' -> state.dragDot(ch.position.x, ch.position.y)
                'M' -> ch.positionChange().let { state.moveBy(it.x, it.y) }
                else -> continue
            }
            ch.consume()
        }
        if (mode == 'H') state.release()
        if (mode == 'D') state.releaseDot()
    }
}

/** The Stage's canvas, for the tests. */
const val STAGE_TAG = "puppet-stage"

/** Character mode's big green button: Make it move! */
@Composable
internal fun MakeItMoveButton(width: Dp, height: Dp, onClick: () -> Unit) {
    Row(
        Modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(GoGreen)
            .clickable(role = Role.Button, onClickLabel = "Make it move!", onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(min(height.value * 0.62f, 44f).dp)) { drawWaver(Color.White) }
        Spacer(Modifier.width(6.dp))
        Text("Make it move!", color = Color.White, fontSize = if (width < 150.dp) 15.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
    }
}

// ---- the Stage's own pictures ----

/** A little figure waving, with lines for the movement. */
private fun DrawScope.drawWaver(ink: Color) {
    val w = size.width
    val h = size.height
    val line = w * 0.09f
    fun o(x: Float, y: Float) = Offset(x * w, y * h)
    drawCircle(ink, w * 0.11f, o(0.45f, 0.18f))
    drawLine(ink, o(0.45f, 0.3f), o(0.45f, 0.62f), line, StrokeCap.Round)
    drawLine(ink, o(0.45f, 0.62f), o(0.32f, 0.92f), line, StrokeCap.Round)
    drawLine(ink, o(0.45f, 0.62f), o(0.58f, 0.92f), line, StrokeCap.Round)
    drawLine(ink, o(0.45f, 0.38f), o(0.25f, 0.55f), line, StrokeCap.Round)
    drawLine(ink, o(0.45f, 0.38f), o(0.66f, 0.3f), line, StrokeCap.Round)
    drawLine(ink, o(0.66f, 0.3f), o(0.7f, 0.08f), line, StrokeCap.Round)
    drawLine(ink, o(0.82f, 0.08f), o(0.9f, 0.16f), line * 0.6f, StrokeCap.Round)
    drawLine(ink, o(0.84f, 0.26f), o(0.94f, 0.3f), line * 0.6f, StrokeCap.Round)
}

/** A smiling face. */
private fun DrawScope.drawSmile(ink: Color) {
    val w = size.width
    val stroke = Stroke(w * 0.08f, cap = StrokeCap.Round)
    drawCircle(ink, w * 0.44f, Offset(w / 2, w / 2), style = stroke)
    drawCircle(ink, w * 0.06f, Offset(w * 0.36f, w * 0.4f))
    drawCircle(ink, w * 0.06f, Offset(w * 0.64f, w * 0.4f))
    drawArc(ink, 25f, 130f, false, Offset(w * 0.28f, w * 0.36f), androidx.compose.ui.geometry.Size(w * 0.44f, w * 0.36f), style = stroke)
}

/** A bent arm with dots at its joints. */
private fun DrawScope.drawJointsIcon(ink: Color) {
    val w = size.width
    fun o(x: Float, y: Float) = Offset(x * w, y * w)
    drawLine(ink, o(0.15f, 0.8f), o(0.5f, 0.55f), w * 0.1f, StrokeCap.Round)
    drawLine(ink, o(0.5f, 0.55f), o(0.75f, 0.15f), w * 0.1f, StrokeCap.Round)
    for (p in listOf(o(0.15f, 0.8f), o(0.5f, 0.55f), o(0.75f, 0.15f))) {
        drawCircle(JointOrange, w * 0.12f, p)
        drawCircle(ink, w * 0.12f, p, style = Stroke(w * 0.04f))
    }
}
