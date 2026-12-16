package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

// M13: the two-tablet game's screens: finding the other tablet (the lobby, over the home screen),
// the game's drawing screen (the canvas, the brushes and colours on your turn, the turn and its
// dots above), the questions, and the replay at the end. The screens below the two entry points
// take plain values and lambdas, so the tests show them with made-up games.

/** The "Draw together" button's colour. */
internal val GameFill = Color(0xFFD6336C)

/** M13: the "Draw together" picture: a sheet with two pencils drawing on it from either side. */
internal fun DrawScope.drawTogether(ink: Color, paint: Color, line: Float) {
    val w = size.width
    val h = size.height
    val thin = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * w, y * h)
    drawRoundRect(paint, p(0.18f, 0.22f), androidx.compose.ui.geometry.Size(0.64f * w, 0.56f * h), androidx.compose.ui.geometry.CornerRadius(0.05f * w))
    drawRoundRect(ink, p(0.18f, 0.22f), androidx.compose.ui.geometry.Size(0.64f * w, 0.56f * h), androidx.compose.ui.geometry.CornerRadius(0.05f * w), style = thin)
    // two lines meeting in the middle, one from each pencil
    val wave = Path().apply {
        moveTo(0.30f * w, 0.62f * h)
        cubicTo(0.40f * w, 0.40f * h, 0.48f * w, 0.70f * h, 0.56f * w, 0.48f * h)
    }
    drawPath(wave, ink, style = thin)
    fun pencil(angle: Float, tipX: Float, tipY: Float, body: Color) = rotate(angle, p(tipX, tipY)) {
        drawRect(body, p(tipX, tipY - 0.05f), androidx.compose.ui.geometry.Size(0.30f * w, 0.10f * h))
        drawRect(ink, p(tipX, tipY - 0.05f), androidx.compose.ui.geometry.Size(0.30f * w, 0.10f * h), style = thin)
        val tip = Path().apply {
            moveTo(tipX * w, tipY * h)
            lineTo((tipX + 0.0f) * w, (tipY - 0.05f) * h)
            lineTo((tipX - 0.08f) * w, tipY * h)
            lineTo(tipX * w, (tipY + 0.05f) * h)
            close()
        }
        drawPath(tip, Color(0xFFF2CC8F))
        drawPath(tip, ink, style = thin)
    }
    pencil(-35f, 0.62f, 0.40f, Color(0xFF4DABF7))
    pencil(215f, 0.28f, 0.64f, Color(0xFFFFD43B))
}

// ---- the lobby ----

/** M13: finding the other tablet, or a practice game: over the home screen while it is open. */
@Composable
internal fun GameLobby(game: KidGame) {
    if (!game.lobbyOpen) return
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { game.permissionsAnswered() }
    val back = {
        when (game.step) {
            KidGame.Step.CHOOSE -> game.closeLobby()
            else -> game.choose(KidGame.Step.CHOOSE)
        }
    }
    BackHandler(onBack = back)
    LobbyFrame(onBack = back) {
        when (game.step) {
            KidGame.Step.CHOOSE -> GameChoose(game.problem, onStart = { game.choose(KidGame.Step.START) }, onJoin = { game.choose(KidGame.Step.JOIN) }, onPractice = { game.choose(KidGame.Step.PRACTICE) })
            KidGame.Step.START -> GameSetup(
                title = "Start a game",
                strokes = game.strokesPerTurn,
                onStrokes = game::changeStrokes,
                nameLabels = listOf("Your name (a grown-up can type it, or leave it as Me)"),
                names = game.names.take(1),
                onName = game::changeName,
                go = "Start",
                onGo = { game.begin(host = true) },
            )
            KidGame.Step.JOIN -> GameSetup(
                title = "Join a game",
                strokes = null,
                onStrokes = {},
                nameLabels = listOf("Your name (a grown-up can type it, or leave it as Me)"),
                names = game.names.take(1),
                onName = game::changeName,
                go = "Look for the game",
                onGo = { game.begin(host = false) },
            )
            KidGame.Step.PRACTICE -> GameSetup(
                title = "Practice on this tablet",
                strokes = game.strokesPerTurn,
                onStrokes = game::changeStrokes,
                nameLabels = listOf("First player (or Me)", "Second player (or You)"),
                names = game.names,
                onName = game::changeName,
                go = "Start practice",
                onGo = game::startPractice,
            )
            KidGame.Step.ASK_PERMISSION -> GamePermissionAsk(GamePermissions.sentences(game.missingPermissions())) { ask.launch(game.missingPermissions().toTypedArray()) }
            KidGame.Step.NO_PERMISSION -> GameProblem(
                "Draw together needs that permission to find the other tablet.",
                again = "Ask again",
                onAgain = { game.choose(KidGame.Step.ASK_PERMISSION) },
                onPractice = { game.choose(KidGame.Step.PRACTICE) },
            )
            KidGame.Step.PROBLEM -> GameProblem(game.problem ?: "Something went wrong.", again = "Try again", onAgain = { game.choose(KidGame.Step.CHOOSE) }, onPractice = { game.choose(KidGame.Step.PRACTICE) })
            KidGame.Step.WAITING -> GameWait(
                "Waiting for the other tablet…",
                "On the other tablet, tap Draw together, then Join a game.",
                game.problem,
            )
            KidGame.Step.LOOKING -> GameFoundList(
                labels = game.found.mapIndexed { i, f -> GameWords.joinLabel(f.name, i, game.found.size) },
                problem = game.problem,
                onJoin = { i -> game.found.getOrNull(i)?.let(game::join) },
            )
            KidGame.Step.CONFIRM -> game.confirming?.let { c -> GameConfirm(c.digits, onYes = game::sameDigits, onNo = game::notSameDigits) }
            KidGame.Step.CONFIRMED -> GameWait("Connecting…", "Waiting for the other tablet to say yes too.", null)
        }
    }
}

/** The lobby's page: the paper, a Back button, the title "Draw together" and [content] in the middle. */
@Composable
private fun LobbyFrame(onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Kid.Paper).takesTouches().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp)) {
        KidToolButton("Back", KidGlyph.CLOSE, Modifier.align(Alignment.TopStart), onClick = onBack)
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxWidth().padding(top = 96.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            KidIcon(KidGlyph.TOGETHER, Kid.Ink, Modifier.size(72.dp), paint = Color.White)
            Text("Draw together", color = Kid.Ink, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            content()
        }
    }
}

@Composable
internal fun GameChoose(problem: String?, onStart: () -> Unit, onJoin: () -> Unit, onPractice: () -> Unit) {
    if (problem != null) ProblemLine(problem)
    Text("Each player draws a few lines, then the other adds theirs.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
    KidWideButton("Start a game", KidGlyph.NEW, GameFill, Color.White, Modifier.width(420.dp), height = 80.dp, onClick = onStart)
    KidWideButton("Join a game", KidGlyph.TOGETHER, Kid.Accent, Color.White, Modifier.width(420.dp), height = 80.dp, onClick = onJoin)
    KidWideButton("Practice on this tablet", KidGlyph.DRAWING, Kid.Button, Kid.Ink, Modifier.width(420.dp), height = 80.dp, onClick = onPractice)
}

/**
 * Setting a game up: the strokes each turn ([strokes]; none when joining, the starter's count is
 * the game's), the names to type, and the button that goes on.
 */
@Composable
internal fun GameSetup(
    title: String,
    strokes: Int?,
    onStrokes: (Int) -> Unit,
    nameLabels: List<String>,
    names: List<String>,
    onName: (Int, String) -> Unit,
    go: String,
    onGo: () -> Unit,
) {
    Text(title, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    if (strokes != null) {
        Text("Lines each turn", color = Kid.Ink, fontSize = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (n in GameRules.LEAST_STROKES..GameRules.MOST_STROKES) StrokeCountButton(n, selected = n == strokes) { onStrokes(n) }
        }
    }
    for ((i, label) in nameLabels.withIndex()) {
        OutlinedTextField(
            value = names.getOrElse(i) { "" },
            onValueChange = { onName(i, it) },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    KidWideButton(go, null, GameFill, Color.White, Modifier.width(360.dp), height = 80.dp, onClick = onGo)
}

@Composable
private fun StrokeCountButton(n: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(if (selected) GameFill else Kid.Button)
            .clickable(role = Role.Button, onClickLabel = "$n", onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", color = if (selected) Color.White else Kid.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    }
}

/** Before Android asks: what the game needs, in a sentence each, for the grown-up who answers. */
@Composable
internal fun GamePermissionAsk(sentences: List<String>, onOk: () -> Unit) {
    Text("To find the other tablet, the tablet will ask a grown-up:", color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    for (s in sentences) Text(s, color = Kid.Ink, fontSize = 18.sp, textAlign = TextAlign.Center)
    Text("Tap Allow when it asks.", color = Kid.Ink, fontSize = 18.sp)
    KidWideButton("OK", null, GameFill, Color.White, Modifier.width(240.dp), height = 72.dp, onClick = onOk)
}

@Composable
internal fun GameProblem(text: String, again: String, onAgain: () -> Unit, onPractice: () -> Unit) {
    ProblemLine(text)
    KidWideButton(again, null, GameFill, Color.White, Modifier.width(360.dp), height = 72.dp, onClick = onAgain)
    KidWideButton("Practice on this tablet", KidGlyph.DRAWING, Kid.Button, Kid.Ink, Modifier.width(360.dp), height = 72.dp, onClick = onPractice)
}

@Composable
private fun ProblemLine(text: String) {
    Text(text, color = Kid.Danger, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}

@Composable
internal fun GameWait(title: String, line: String, problem: String?) {
    if (problem != null) ProblemLine(problem)
    Text(title, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Text(line, color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
    WaitingDots()
}

/** The games found nearby, a big button each; still looking while none is. */
@Composable
internal fun GameFoundList(labels: List<String>, problem: String?, onJoin: (Int) -> Unit) {
    if (problem != null) ProblemLine(problem)
    if (labels.isEmpty()) {
        Text("Looking for the game…", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("On the other tablet, tap Draw together, then Start a game.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        WaitingDots()
    } else {
        Text("Found it!", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        for ((i, label) in labels.withIndex()) KidWideButton(label, KidGlyph.TOGETHER, GameFill, Color.White, Modifier.width(420.dp), height = 80.dp) { onJoin(i) }
    }
}

/** Both tablets show the same four digits and picture: the grown-up (or child) checks, then yes or no. */
@Composable
internal fun GameConfirm(digits: String, onYes: () -> Unit, onNo: () -> Unit) {
    Text("Do both tablets show the same?", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    DigitsPicture(digits)
    Text(digits, color = Kid.Ink, fontSize = 56.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { contentDescription = "Code $digits" })
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        KidWideButton("Yes, the same", null, GameFill, Color.White, Modifier.width(240.dp), height = 80.dp, onClick = onYes)
        KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 80.dp, onClick = onNo)
    }
}

/** A picture made from the digits (a coloured shape for each), easier for a child to compare than numbers. */
@Composable
internal fun DigitsPicture(digits: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for (ch in digits.take(6)) {
            val d = ch.digitToIntOrNull() ?: 0
            Canvas(Modifier.size(64.dp)) {
                val c = DIGIT_COLORS[d % DIGIT_COLORS.size]
                when (d % 3) {
                    0 -> drawCircle(c, size.minDimension / 2.2f)
                    1 -> drawRoundRect(c, Offset(size.width * 0.08f, size.height * 0.08f), androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.84f), androidx.compose.ui.geometry.CornerRadius(size.width * 0.12f))
                    else -> drawPath(Path().apply { moveTo(size.width / 2f, size.height * 0.06f); lineTo(size.width * 0.96f, size.height * 0.92f); lineTo(size.width * 0.04f, size.height * 0.92f); close() }, c)
                }
            }
        }
    }
}

private val DIGIT_COLORS = listOf(
    Color(0xFFEF4444), Color(0xFFFF8A1F), Color(0xFFFFD43B), Color(0xFF37B24D), Color(0xFF4DABF7),
    Color(0xFF2F5FD0), Color(0xFF8E5CE6), Color(0xFFF06595), Color(0xFF7A4A2A), Color(0xFF1E1E1E),
)

@Composable
private fun WaitingDots() {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(450)
            n = (n + 1) % 4
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { i -> Box(Modifier.size(20.dp).clip(CircleShape).background(if (i < n) GameFill else Kid.Button)) }
    }
}

// ---- the game's drawing screen ----

/** M13: a game's drawing: the canvas (each stroke caught for the other tablet), the bars, the questions. */
@Composable
internal fun KidGameScreen(engine: KidEngine) {
    val game = engine.game
    val view = game.view
    var moreColors by remember { mutableStateOf(false) }
    var moreBrushes by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var replay by remember { mutableStateOf(false) }
    BackHandler {
        when {
            moreColors -> moreColors = false
            moreBrushes -> moreBrushes = false
            else -> leaving = true
        }
    }
    LaunchedEffect(Unit) {
        engine.canvasOpened()
        game.screenShown()
    }
    LifecycleResumeEffect(engine) {
        engine.keepClear()
        onPauseOrDispose { }
    }
    // the canvas fitted into the room the bars leave (as the drawing screen does); the rail and the
    // colours keep their room on the other's turn too, so the canvas never moves between turns
    var screen by remember { mutableStateOf<ScreenBox?>(null) }
    var topBox by remember { mutableStateOf<ScreenBox?>(null) }
    var railBox by remember { mutableStateOf<ScreenBox?>(null) }
    var bottomBox by remember { mutableStateOf<ScreenBox?>(null) }
    val margin = with(LocalDensity.current) { 8.dp.toPx() }
    val insets = screen?.let { s ->
        fun ScreenBox.onScreen() = ScreenBox(this.left - s.left, this.top - s.top, this.right - s.left, this.bottom - s.top)
        val bar = topBox ?: return@let null
        KidFit.insets(s.right - s.left, s.bottom - s.top, bar.onScreen(), railBox?.onScreen(), bottomBox?.onScreen(), margin)
    }
    LaunchedEffect(insets) {
        val now = insets ?: return@LaunchedEffect
        delay(60)
        engine.fitInside(now)
        engine.refit(animated = false)
    }
    val canDraw = view?.canDraw == true
    Box(Modifier.fillMaxSize().background(Kid.Surround).onGloballyPositioned { screen = gameBox(it) }) {
        AndroidView(factory = { GameTouchFrame(it, engine.canvasView(it), game) }, modifier = Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            Column(Modifier.onGloballyPositioned { topBox = gameBox(it) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (view != null) {
                    GameTopBar(view, onHome = { leaving = true }, onUndo = game::undo, onPass = game::passNow, onFinish = { finishing = true })
                }
                OffTurn(canDraw) {
                    KidPanel(Modifier.width(420.dp)) {
                        val density = LocalDensity.current
                        val brushWidth = remember(engine.size, engine.currentBrushId, engine.erasing) { engine.brushWidthOnScreen() }
                        SizeControl(
                            value = engine.size,
                            dotWidth = if (brushWidth > 0f) with(density) { brushWidth.toDp() } else (4f + engine.size * 44f).dp,
                            color = if (engine.erasing) Kid.Ink.copy(alpha = 0.25f) else rgbColor(engine.color),
                            onChange = engine::changeSize,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                OffTurn(canDraw, Modifier.align(Alignment.CenterStart).onGloballyPositioned { railBox = gameBox(it) }) {
                    BrushRail(engine, onMore = { moreBrushes = true }, modifier = Modifier)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().onGloballyPositioned { bottomBox = gameBox(it) }) {
                OffTurn(canDraw) { BottomColors(engine, onMore = { moreColors = true }) }
            }
        }
    }
    if (moreColors) {
        MoreColors(onPick = { engine.chooseColor(it); moreColors = false }, onClose = { moreColors = false })
    }
    if (moreBrushes) {
        val specials = engine.trayBrushes
        MoreBrushes(
            brushes = specials.map { it.first },
            available = { kb -> specials.firstOrNull { it.first.id == kb.id }?.second != null },
            current = engine.currentBrushId,
            paint = rgbColor(engine.color),
            onPick = { engine.chooseBrush(it); moreBrushes = false },
            onClose = { moreBrushes = false },
        )
    }
    when {
        replay -> GameReplay(game.turns(), game.seatNames(), onClose = { replay = false })
        leaving -> GameQuestion("Leave the game?", "The drawing is kept.", yes = "Leave", no = "Stay", onYes = { leaving = false; game.leave() }, onNo = { leaving = false })
        finishing -> GameQuestion("Finish the game?", "Both tablets will see the end.", yes = "Finish", no = "Not yet", onYes = { finishing = false; game.finish() }, onNo = { finishing = false })
        view?.ended == true -> GameEndSheet(practice = view?.practice == true, onReplay = { replay = true }, onSave = game::saveToPhotos, onAlone = game::playOnAlone, onHome = game::leave)
        game.theyLeft -> GameDropped(left = true, waiting = false, onWait = {}, onAlone = game::playOnAlone, onSave = game::saveToPhotos, onHome = game::leave)
        game.connection != KidGame.Connection.UP -> GameDropped(left = false, waiting = game.connection == KidGame.Connection.WAITING, onWait = game::waitForThem, onAlone = game::playOnAlone, onSave = game::saveToPhotos, onHome = game::leave)
    }
    KidMessage(engine.message, onGone = engine::clearMessage)
}

private fun gameBox(it: LayoutCoordinates): ScreenBox = it.boundsInWindow().let { r -> ScreenBox(r.left, r.top, r.right, r.bottom) }

/** [content] as it is on this player's turn; dimmed, and taking no taps, on the other's. */
@Composable
private fun OffTurn(on: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        Box(Modifier.alpha(if (on) 1f else 0.35f)) { content() }
        if (!on) Box(Modifier.matchParentSize().takesTouches())
    }
}

/**
 * The game's top bar: Home and Undo on the left, the turn in the middle (its name, or "Passing…",
 * and its dots), Pass and Finish on the right.
 */
@Composable
internal fun GameTopBar(view: GameView, onHome: () -> Unit, onUndo: () -> Unit, onPass: () -> Unit, onFinish: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KidPanel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KidToolButton("Home", KidGlyph.HOME, onClick = onHome)
                KidToolButton("Undo", KidGlyph.UNDO, enabled = view.canUndo, onClick = onUndo)
            }
        }
        KidPanel(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().height(76.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(view.passing ?: view.banner, color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                GameDots(view.dots)
            }
        }
        KidPanel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KidToolButton("Pass", KidGlyph.REDO, enabled = view.canPass, onClick = onPass)
                KidToolButton("Finish", KidGlyph.CLOSE, enabled = !view.ended, onClick = onFinish)
            }
        }
    }
}

/** The turn's dots: full for each line still to draw, empty for each drawn. */
@Composable
internal fun GameDots(dots: List<Boolean>, size: Dp = 26.dp) {
    val left = dots.count { it }
    Row(Modifier.semantics { contentDescription = "$left of ${dots.size} lines left" }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (full in dots) {
            Box(
                Modifier.size(size).clip(CircleShape).background(if (full) GameFill else Color.White)
                    .border(2.dp, if (full) GameFill else Kid.Ink.copy(alpha = 0.4f), CircleShape),
            )
        }
    }
}

@Composable
internal fun GameQuestion(title: String, line: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        Text(title, color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(line, color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton(yes, null, GameFill, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onYes)
            KidWideButton(no, null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

/** The game finished: the replay, Photos, drawing on alone, or home. */
@Composable
internal fun GameEndSheet(practice: Boolean, onReplay: () -> Unit, onSave: () -> Unit, onAlone: () -> Unit, onHome: () -> Unit) {
    KidSheet(onDismiss = {}) {
        Text("The end!", color = Kid.Ink, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
        Text(if (practice) "What a picture!" else "What a picture! Both tablets have it.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        KidWideButton("Watch the replay", KidGlyph.FLIP_BOOK, GameFill, Color.White, Modifier.width(340.dp), height = 72.dp, onClick = onReplay)
        KidWideButton("Save to Photos", KidGlyph.PHOTO, Kid.Accent, Color.White, Modifier.width(340.dp), height = 72.dp, onClick = onSave)
        KidWideButton("Keep drawing alone", KidGlyph.DRAWING, Kid.Button, Kid.Ink, Modifier.width(340.dp), height = 72.dp, onClick = onAlone)
        KidWideButton("Home", KidGlyph.HOME, Kid.Button, Kid.Ink, Modifier.width(340.dp), height = 72.dp, onClick = onHome)
    }
}

/** The link to the other tablet dropped ([left]: they left on purpose): nothing is lost; wait, play on alone, save or go home. */
@Composable
internal fun GameDropped(left: Boolean, waiting: Boolean, onWait: () -> Unit, onAlone: () -> Unit, onSave: () -> Unit, onHome: () -> Unit) {
    KidSheet(onDismiss = {}) {
        Text(
            when {
                left -> "The other player left the game."
                waiting -> "Waiting for the other tablet…"
                else -> "The other tablet went away."
            },
            color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        Text("Nothing is lost: the drawing is here.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        if (waiting) WaitingDots()
        if (!left && !waiting) KidWideButton("Wait for it", null, GameFill, Color.White, Modifier.width(340.dp), height = 72.dp, onClick = onWait)
        KidWideButton("Play on alone", KidGlyph.DRAWING, Kid.Accent, Color.White, Modifier.width(340.dp), height = 72.dp, onClick = onAlone)
        KidWideButton("Save to Photos", KidGlyph.PHOTO, Kid.Button, Kid.Ink, Modifier.width(340.dp), height = 72.dp, onClick = onSave)
        KidWideButton("Home", KidGlyph.HOME, Kid.Button, Kid.Ink, Modifier.width(340.dp), height = 72.dp, onClick = onHome)
    }
}

// ---- the replay at the end ----

/**
 * The whole game again, turn by turn: each line drawn as it was (twice as fast), the turn's
 * player named above. A sketch of the strokes in their colours and widths, drawn over the screen
 * (the drawing itself is never touched).
 */
@Composable
internal fun GameReplay(turns: List<GameTurn>, names: List<String>, onClose: () -> Unit) {
    val plan = remember(turns) { ReplayPlan(turns) }
    var round by remember { mutableIntStateOf(0) }
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(round) {
        val start = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it } - start
            ms = now
            if (now > plan.length) break
        }
    }
    val moment = plan.at(ms)
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Kid.Surround).takesTouches().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                moment.turn?.let { "Turn ${it.number}: ${names.getOrElse(it.seat) { "" }}" } ?: if (plan.parts.isEmpty()) "Nothing was drawn." else "",
                color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val ratio = GameRules.CANVAS_WIDTH.toFloat() / GameRules.CANVAS_HEIGHT
                Canvas(Modifier.aspectRatio(ratio).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                    val k = size.width / GameRules.CANVAS_WIDTH
                    withTransform({ scale(k, k, Offset.Zero) }) {
                        for (p in plan.parts.take(moment.done)) drawReplayStroke(p.stroke, p.stroke.points.size)
                        moment.drawing?.let { drawReplayStroke(it, moment.points) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                KidWideButton("Again", KidGlyph.REDO, GameFill, Color.White, Modifier.width(200.dp), height = 72.dp) {
                    ms = 0L
                    round++
                }
                KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(200.dp), height = 72.dp, onClick = onClose)
            }
        }
    }
}

/** The first [count] points of [s] as a line (canvas pixels): its colour (white for the eraser) and about its width. */
private fun DrawScope.drawReplayStroke(s: GameStroke, count: Int) {
    val pts = s.points.take(count)
    if (pts.isEmpty()) return
    val pressure = pts.map { if (s.pen) it.pressure else 1f }.average().toFloat().coerceIn(0.3f, 1f)
    val width = (if (s.width > 0f) s.width else 12f) * pressure
    val color = if (s.erase) Color.White else rgbColor(s.color)
    if (pts.size == 1) {
        drawCircle(color, width / 2f, Offset(pts[0].x, pts[0].y))
        return
    }
    val path = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (p in pts.drop(1)) lineTo(p.x, p.y)
    }
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
