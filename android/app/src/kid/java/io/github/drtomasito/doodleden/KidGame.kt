package io.github.drtomasito.doodleden

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.GesturePurpose
import io.github.artcraftandroid.procraft.core.PenSample
import io.github.artcraftandroid.procraft.core.PointerKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

// M13: the two-tablet drawing game, on the full app's model and canvas: finding the other tablet
// (Nearby), the game's turns (GameMatch), the strokes drawn here caught (GameCapture) and the other
// player's drawn on the engine's canvas as a pen would draw them (strokeBegin/Add/End, the calls the
// canvas view makes for a real pen), and a practice game for one tablet. Screens: GameScreens.kt.

/** What the game screen shows, worked out from the game (plain, tested). */
data class GameView(
    val practice: Boolean,
    /** The line over the canvas ("Your turn!", "Dad is drawing…"). */
    val banner: String,
    /** The player at this screen may draw now (the rail and colours show). */
    val canDraw: Boolean,
    /** The dots of this turn, first to last: true for each still full. */
    val dots: List<Boolean>,
    /** The turn's player's name. */
    val turnName: String,
    val canUndo: Boolean,
    val canPass: Boolean,
    val ended: Boolean,
    /** Said while the last dot's stroke can still be taken back. */
    val passing: String?,
)

/**
 * The game screen's view of [match]: [practice] (both players at this screen), [passing] (the last
 * dot drawn, the turn about to pass), [replaying] (the other's strokes being drawn on the canvas,
 * or, in practice, the turn just over drawn again from its messages).
 */
internal fun gameView(match: GameMatch, practice: Boolean, passing: Boolean, replaying: Boolean): GameView {
    val r = match.rules
    val turnName = match.nameOf(r.turnSeat)
    val mine = match.myTurn
    val canDraw = mine && !replaying && !r.ended && !r.full
    val banner = when {
        r.ended -> "The end!"
        practice && replaying -> "Watch what ${match.nameOf(1 - r.turnSeat)} drew…"
        else -> GameWords.banner(practice, mine, turnName)
    }
    val next = match.nameOf(1 - r.turnSeat)
    return GameView(
        practice = practice,
        banner = banner,
        canDraw = canDraw,
        dots = r.dots(),
        turnName = turnName,
        canUndo = mine && !replaying && r.canUndo(match.mySeat),
        canPass = mine && !replaying && !passing && r.canPass(match.mySeat),
        ended = r.ended,
        passing = if (passing && !r.ended) GameWords.passing(next, practice, nextIsHere = practice) else null,
    )
}

/** The permissions Nearby asks for, by Android version, each with a sentence a parent can read. */
object GamePermissions {
    private const val ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE"
    private const val CONNECT = "android.permission.BLUETOOTH_CONNECT"
    private const val SCAN = "android.permission.BLUETOOTH_SCAN"
    private const val WIFI = "android.permission.NEARBY_WIFI_DEVICES"
    private const val FINE = "android.permission.ACCESS_FINE_LOCATION"
    private const val COARSE = "android.permission.ACCESS_COARSE_LOCATION"

    /**
     * Those asked while the game runs on Android [sdk] (as Google's Nearby Connections guide lists
     * them): from Android 13 the three Bluetooth ones and nearby Wi-Fi devices (together, one
     * question: "nearby devices"); Android 12 the Bluetooth ones and location; before, location.
     */
    fun needed(sdk: Int): List<String> = when {
        sdk >= 33 -> listOf(ADVERTISE, CONNECT, SCAN, WIFI)
        sdk >= 31 -> listOf(ADVERTISE, CONNECT, SCAN, FINE, COARSE)
        sdk >= 29 -> listOf(FINE, COARSE)
        else -> listOf(COARSE)
    }

    /** What each is for, in plain words (one sentence for the Bluetooth three). */
    fun sentence(permission: String): String = when (permission) {
        ADVERTISE, CONNECT, SCAN -> "Bluetooth: to find the other tablet and talk to it straight, with no internet."
        WIFI -> "Nearby Wi-Fi devices: to send the strokes straight to the other tablet. Nothing goes online."
        FINE, COARSE -> "Location: older Android calls finding nearby tablets \"location\". The app never looks at where you are."
        else -> permission
    }

    /** The sentences for [permissions], each once. */
    fun sentences(permissions: List<String>): List<String> = permissions.map(::sentence).distinct()
}

class KidGame(private val vm: CanvasViewModel, private val engine: KidEngine, context: Context) : GameTouches {
    private val app: Context = context.applicationContext
    private val scope get() = vm.viewModelScope
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- the lobby: starting, joining or practising ----

    enum class Step { CHOOSE, START, JOIN, PRACTICE, ASK_PERMISSION, NO_PERMISSION, WAITING, LOOKING, CONFIRM, CONFIRMED, PROBLEM }

    /** A game found nearby: its endpoint, its starter's name, its number. */
    data class Found(val endpointId: String, val name: String, val gameId: Long)

    /** The four digits both tablets show, to be sure they found each other. */
    data class Confirm(val endpointId: String, val digits: String, val name: String)

    var lobbyOpen by mutableStateOf(false)
        private set
    var step by mutableStateOf(Step.CHOOSE)
        private set
    var strokesPerTurn by mutableIntStateOf(prefs.getInt(STROKES, GameRules.START_STROKES))
        private set

    /** The names typed (by a grown-up) for this game; never kept. The second is a practice game's other player. */
    var names by mutableStateOf(listOf("", ""))
        private set
    var found by mutableStateOf<List<Found>>(emptyList())
        private set
    var confirming by mutableStateOf<Confirm?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    private enum class Role { HOST, GUEST }

    private var role: Role? = null
    private var gameId = 0L

    fun openLobby() {
        restoreTapUndo()
        names = listOf("", "")
        step = Step.CHOOSE
        problem = null
        lobbyOpen = true
    }

    fun closeLobby() {
        nearby?.stop()
        role = null
        found = emptyList()
        confirming = null
        lobbyOpen = false
    }

    fun choose(next: Step) {
        if (next == Step.CHOOSE) {
            nearby?.stop()
            role = null
            found = emptyList()
            confirming = null
        }
        problem = null
        step = next
    }

    fun changeStrokes(n: Int) {
        strokesPerTurn = GameRules.clampStrokes(n)
        prefs.edit().putInt(STROKES, strokesPerTurn).apply()
    }

    fun changeName(index: Int, name: String) {
        names = names.toMutableList().also { it[index] = name.take(GameWire.NAME_MOST) }
    }

    /** The permissions still to be asked for here (none once allowed). */
    fun missingPermissions(): List<String> = GamePermissions.needed(Build.VERSION.SDK_INT)
        .filter { ContextCompat.checkSelfPermission(app, it) != PackageManager.PERMISSION_GRANTED }

    /** Start a game (others find it), or look for one: asked for the permissions first if they are missing. */
    fun begin(host: Boolean) {
        role = if (host) Role.HOST else Role.GUEST
        if (missingPermissions().isNotEmpty()) {
            step = Step.ASK_PERMISSION
            return
        }
        go()
    }

    /** The permissions answered: on if all were allowed. */
    fun permissionsAnswered() {
        if (missingPermissions().isNotEmpty()) {
            step = Step.NO_PERMISSION
            return
        }
        go()
    }

    private fun go() {
        val link = nearbyLink()
        if (link.unavailable) {
            problem = "This tablet can't play with another one: it has no Google Play services."
            step = Step.PROBLEM
            return
        }
        when (role) {
            Role.HOST -> {
                gameId = Random.nextLong() and Long.MAX_VALUE
                link.advertise(GameEndpointName.make(gameId, names[0]))
                step = Step.WAITING
            }
            Role.GUEST -> {
                found = emptyList()
                link.discover()
                step = Step.LOOKING
            }
            null -> step = Step.CHOOSE
        }
    }

    /** The joining tablet chose [game]: asked to connect. */
    fun join(game: Found) {
        gameId = game.gameId
        nearby?.connect(game.endpointId, GameEndpointName.make(gameId, names[0]))
    }

    /** Both tablets show the same digits: yes. */
    fun sameDigits() {
        val c = confirming ?: return
        nearby?.accept(c.endpointId)
        step = Step.CONFIRMED
    }

    /** They don't (or this isn't the right tablet): no, and back to waiting or looking. */
    fun notSameDigits() {
        val c = confirming ?: return
        nearby?.reject(c.endpointId)
        confirming = null
        step = if (role == Role.HOST) Step.WAITING else Step.LOOKING
    }

    /** A practice game on this tablet: the two players take turns at it. */
    fun startPractice() {
        val id = Random.nextLong() and Long.MAX_VALUE
        lateinit var first: GameMatch
        lateinit var second: GameMatch
        val (a, b) = LoopbackLink.pair(toFirst = { deliver(first, it) }, toSecond = { deliver(second, it) })
        val name0 = GameWords.name(names[0], mine = true)
        val name1 = GameWire.cleanName(names[1]).ifEmpty { GameWords.YOU }
        first = GameMatch(0, id, name0, strokesPerTurn, GameRules.CANVAS_WIDTH, GameRules.CANVAS_HEIGHT, a, PracticeCanvas(engineCanvas, ::practiceReplaying))
        second = GameMatch(1, id, name1, strokesPerTurn, GameRules.CANVAS_WIDTH, GameRules.CANVAS_HEIGHT, b, PracticeCanvas(engineCanvas, ::practiceReplaying))
        practice = true
        startPlaying(listOf(first, second))
        first.hello()
        second.hello()
        openDrawing(GameRules.CANVAS_WIDTH, GameRules.CANVAS_HEIGHT)
    }

    // ---- Nearby ----

    private var nearby: NearbyGame? = null

    private fun nearbyLink(): NearbyGame = nearby ?: NearbyGame(app, nearbyEvents).also { nearby = it }

    private val nearbyEvents = object : NearbyGame.Events {
        override fun found(endpointId: String, name: String) {
            val (id, who) = GameEndpointName.readOrNull(name) ?: return
            // dropped from a game: the same game is joined again at once
            if (waitingBack && role == Role.GUEST && id == gameId) {
                nearby?.connect(endpointId, GameEndpointName.make(gameId, names[0]))
                return
            }
            if (found.none { it.endpointId == endpointId }) found = found + Found(endpointId, who, id)
        }

        override fun lost(endpointId: String) {
            found = found.filterNot { it.endpointId == endpointId }
        }

        override fun asking(endpointId: String, name: String, digits: String, incoming: Boolean) {
            val (id, who) = GameEndpointName.readOrNull(name) ?: (0L to GameWords.YOU)
            // a dropped game coming back: its own tablet, known by the game's number
            if (waitingBack && id == gameId) {
                nearby?.accept(endpointId)
                return
            }
            if (playing) {
                nearby?.reject(endpointId)
                return
            }
            confirming = Confirm(endpointId, digits, who)
            step = Step.CONFIRM
        }

        override fun connected(endpointId: String) {
            nearby?.quiet()
            if (waitingBack) {
                waitingBack = false
                connection = Connection.UP
                matches.firstOrNull()?.hello()
                return
            }
            confirming = null
            if (role == Role.HOST) {
                val m = GameMatch(0, gameId, names[0], strokesPerTurn, GameRules.CANVAS_WIDTH, GameRules.CANVAS_HEIGHT, nearbyLink(), engineCanvas)
                practice = false
                startPlaying(listOf(m))
                m.hello()
                openDrawing(m.width, m.height)
            } else {
                // the starter's hello says the game's size and strokes: the match is made as it comes
                practice = false
                step = Step.CONFIRMED
            }
        }

        override fun refused(endpointId: String) {
            if (playing) return
            confirming = null
            problem = "The other tablet said no, or didn't answer. Try again."
            step = if (role == Role.HOST) Step.WAITING else Step.LOOKING
            if (role == Role.GUEST) nearby?.discover()
        }

        override fun disconnected(endpointId: String) {
            if (playing) {
                val m = matches.firstOrNull()
                if (m != null && !m.rules.ended && !m.theyLeft) connection = if (waitingBack) Connection.WAITING else Connection.DOWN
                return
            }
            if (lobbyOpen) {
                choose(Step.CHOOSE)
                problem = "The other tablet went away. Try again."
            }
        }

        override fun received(bytes: ByteArray) {
            val m = matches.firstOrNull()
            if (m != null) {
                deliver(m, bytes)
                return
            }
            // the joining tablet: the starter's hello makes the game
            if (role != Role.GUEST) return
            val hello = GameWire.decode(bytes) as? GameMessage.Hello ?: return
            val made = GameMatch(1, hello.gameId, names[0], hello.strokesPerTurn, hello.width, hello.height, nearbyLink(), engineCanvas)
            gameId = hello.gameId
            startPlaying(listOf(made))
            deliver(made, bytes)
            made.hello()
            openDrawing(hello.width, hello.height)
        }

        override fun failed(what: String) {
            if (playing) return
            problem = if (what == NearbyGame.NO_PLAY_SERVICES) {
                "This tablet can't play with another one: it has no Google Play services."
            } else {
                "The tablets couldn't find each other. Check that Bluetooth and Wi-Fi are on, then try again."
            }
            step = Step.PROBLEM
        }
    }

    // ---- playing ----

    /** A game is being played (its drawing shows the game's screen). */
    var playing by mutableStateOf(false)
        private set

    /** Both players at this tablet (a practice game). */
    var practice by mutableStateOf(false)
        private set

    enum class Connection { UP, DOWN, WAITING }

    /** The link to the other tablet (always up in practice). */
    var connection by mutableStateOf(Connection.UP)
        private set

    private var waitingBack = false

    /** Bumped at each change of the game (the screen reads [view]). */
    private var changes by mutableIntStateOf(0)

    /** The other player's strokes being drawn on the canvas now. */
    var replaying by mutableStateOf(false)
        private set
    private var practiceReplays by mutableIntStateOf(0)

    private var passJob: Job? = null
    private var passing by mutableStateOf(false)

    private var matches: List<GameMatch> = emptyList()
    private val inboxes = ArrayList<Job>()

    /** The match at this screen: in practice the one whose turn it is (else the first). */
    private val shown: GameMatch?
        get() = matches.firstOrNull { it.myTurn } ?: matches.firstOrNull()

    private val anyReplaying: Boolean get() = replaying || practiceReplays > 0

    /** What the game screen shows now. */
    val view: GameView?
        get() {
            changes // (read: the screen follows each change)
            val m = shown ?: return null
            return gameView(m, practice, passing, anyReplaying)
        }

    /** The other player left on purpose. */
    val theyLeft: Boolean get() = changes.let { !practice && matches.firstOrNull()?.theyLeft == true }

    /** The other tablet's app is another version (it may play wrongly). */
    val wrongVersion: Boolean get() = changes.let { matches.firstOrNull()?.wrongVersion == true }

    /** Every turn so far, for the replay. */
    fun turns(): List<GameTurn> = matches.firstOrNull()?.log?.turns().orEmpty()

    /** The names by seat (0 started), for the replay. */
    fun seatNames(): List<String> = matches.firstOrNull()?.let { m -> listOf(m.nameOf(0), m.nameOf(1)) } ?: listOf(GameWords.ME, GameWords.YOU)

    private fun startPlaying(list: List<GameMatch>) {
        matches = list
        for (m in list) {
            m.onChange = { changes++ }
            val inbox = Channel<ByteArray>(Channel.UNLIMITED)
            inboxFor[m] = inbox
            // each match takes its messages one at a time, in order (a stroke drawn before the next)
            inboxes += scope.launch {
                for (bytes in inbox) {
                    try {
                        m.receive(bytes)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "a message from the other tablet couldn't be taken", e)
                    }
                }
            }
        }
        connection = Connection.UP
        waitingBack = false
        // (two fingers tapped undo in the full app: in a game only the Undo button may, on your turn)
        if (!prefs.contains(TAP_UNDO_WAS)) prefs.edit().putBoolean(TAP_UNDO_WAS, vm.gestures.isOn(GesturePurpose.GENERAL, NO_TAP_UNDO)).apply()
        vm.gestures.set(GesturePurpose.GENERAL, NO_TAP_UNDO, true)
        lobbyOpen = false
        playing = true
        changes++
    }

    private val inboxFor = HashMap<GameMatch, Channel<ByteArray>>()

    private fun deliver(m: GameMatch, bytes: ByteArray) {
        inboxFor[m]?.trySend(bytes)
    }

    private fun practiceReplaying(on: Boolean) {
        practiceReplays = (practiceReplays + if (on) 1 else -1).coerceAtLeast(0)
    }

    /** The game's drawing: a new one of the game's fixed size. */
    private fun openDrawing(width: Int, height: Int) {
        engine.newDrawing(width, height)
    }

    /** The game screen shows (its drawing open). */
    fun screenShown() {
        changes++
    }

    private fun stopPlaying() {
        passJob?.cancel()
        passJob = null
        passing = false
        for (j in inboxes) j.cancel()
        inboxes.clear()
        inboxFor.clear()
        matches = emptyList()
        nearby?.stop()
        nearby = null
        role = null
        waitingBack = false
        playing = false
        replaying = false
        practiceReplays = 0
        restoreTapUndo()
    }

    /** Two-finger tap undo as it was before the game (also after the app was closed during one). */
    private fun restoreTapUndo() {
        if (!prefs.contains(TAP_UNDO_WAS)) return
        runCatching { vm.gestures.set(GesturePurpose.GENERAL, NO_TAP_UNDO, prefs.getBoolean(TAP_UNDO_WAS, false)) }
        prefs.edit().remove(TAP_UNDO_WAS).apply()
    }

    // ---- the buttons ----

    fun undo() {
        val m = shown ?: return
        if (!m.myTurn || anyReplaying) return
        passJob?.cancel()
        passJob = null
        passing = false
        m.undo()
    }

    /** The turn passed on before the dots are used. */
    fun passNow() {
        val m = shown ?: return
        if (anyReplaying) return
        passJob?.cancel()
        passJob = null
        passing = false
        m.pass()
    }

    /** The game finished, on both tablets. */
    fun finish() {
        passJob?.cancel()
        passJob = null
        passing = false
        (shown ?: return).finish()
    }

    /** This tablet leaves the game: the other is told; the drawing is saved and closed. */
    fun leave() {
        if (!practice) matches.firstOrNull()?.leave()
        // (a moment for the goodbye to go before the link closes)
        val hadLink = !practice && connection == Connection.UP
        scope.launch {
            if (hadLink) delay(300)
            // the drawing saved and closed first (the game's screen stays meanwhile), then the game stops
            engine.goHome()
            withTimeoutOrNull(LEAVE_WAIT_MS) { snapshotFlow { engine.onCanvas }.first { !it } }
            stopPlaying()
        }
    }

    /** The game stops; the drawing stays open, as an ordinary drawing, to go on alone. */
    fun playOnAlone() {
        stopPlaying()
    }

    /** Dropped: wait for the other tablet to come back (it finds this game again by its number). */
    fun waitForThem() {
        val link = nearby ?: return
        waitingBack = true
        connection = Connection.WAITING
        if (matches.firstOrNull()?.mySeat == 0) {
            link.advertise(GameEndpointName.make(gameId, names[0]))
        } else {
            link.discover()
        }
    }

    fun saveToPhotos() = engine.saveToPhotos()

    // ---- this tablet's strokes (GameTouches, for the frame around the canvas) ----

    private var editsAtTouch: ULong? = null
    private var wornAtTouch: Worn? = null
    private var widthAtTouch = 0f
    private var counting = 0

    override fun takesTouch(): Boolean {
        val m = shown ?: return false
        if (!playing || anyReplaying || passing || connection != Connection.UP && !practice) return false
        return m.rules.canDraw(m.mySeat) && m.rules.used + counting < m.rules.strokesPerTurn
    }

    override fun touchStarting() {
        editsAtTouch = edits()
        wornAtTouch = wornNow()
        widthAtTouch = runCatching { vm.session?.info()?.brushDiameter }.getOrNull() ?: 0f
    }

    override fun viewMap(): ViewMap? = ViewMap.of(runCatching { vm.session?.viewMatrix() }.getOrNull())

    override fun erasing(): Boolean = engine.erasing

    override fun lifted(raw: StrokeRecorder.Raw) {
        val m = shown ?: return
        val before = editsAtTouch
        val worn = wornAtTouch ?: wornNow()
        val width = widthAtTouch
        if (raw.points.isEmpty()) return
        counting++
        scope.launch {
            // a stroke counts once the engine took it as one (a pinch or a tap on nothing makes no step)
            var counted = false
            for (i in 0 until COUNT_TRIES) {
                if (edits() != before) {
                    counted = true
                    break
                }
                delay(COUNT_WAIT_MS)
            }
            counting--
            if (!counted || !playing) return@launch
            val stroke = GameStroke(
                brush = worn.brushId.orEmpty(),
                color = worn.color,
                // the pen's button erased (the eraser not chosen): the eraser's own size
                size = if (raw.erase && !worn.erasing) -1f else worn.size,
                erase = raw.erase || worn.erasing,
                width = width,
                pen = raw.pen,
                points = raw.points,
            )
            if (m.drew(stroke) && m.rules.full) lastDotDrawn(m)
        }
    }

    /** Every dot used: a moment to take the last stroke back, then the turn passes on. */
    private fun lastDotDrawn(m: GameMatch) {
        passJob?.cancel()
        passing = true
        passJob = scope.launch {
            delay(GameRules.LAST_DOT_WAIT_MS)
            passing = false
            passJob = null
            m.pass()
        }
    }

    private fun edits(): ULong? = runCatching { vm.session?.edits() }.getOrNull()

    // ---- the other player's strokes, drawn on the engine's canvas ----

    /** The tool, brush, colour and size here, to be put back after the other player's stroke. */
    private data class Worn(val erasing: Boolean, val brushId: String?, val color: Int, val size: Float)

    private fun wornNow() = Worn(engine.erasing, engine.paintBrushId, engine.color, engine.size)

    private fun wear(s: GameStroke) {
        val brush = KidBrushes.byId(s.brush)
        if (brush != null) engine.chooseBrush(brush)
        engine.paintIn(s.color)
        if (s.erase) engine.erase()
        if (s.size >= 0f) vm.changeSize(s.size.coerceIn(0f, 1f))
    }

    private fun wearBack(w: Worn) {
        KidBrushes.byId(w.brushId)?.let(engine::chooseBrush)
        engine.paintIn(w.color)
        if (w.erasing) engine.erase()
        vm.changeSize(w.size.coerceIn(0f, 1f))
    }

    private val engineCanvas = object : GameCanvas {
        override suspend fun play(stroke: GameStroke) = playOnEngine(stroke)

        override fun takeBack() = engine.undo()

        override fun undoOwn() = engine.undo()
    }

    /**
     * [stroke] drawn on the canvas as the pen drew it on the other tablet: its points turned from
     * canvas pixels into this window's (each tablet zooms and pans on its own), handed to the engine
     * with the calls the canvas view makes for a real pen, at the times they came. The tool, brush,
     * colour and size here are put back after.
     */
    private suspend fun playOnEngine(stroke: GameStroke) {
        // (the game's drawing opened first: strokes heard before it shows wait for it)
        snapshotFlow { vm.session != null && !vm.opening && engine.onCanvas }.first { it }
        val s = vm.session ?: return
        val points = stroke.points
        if (points.isEmpty()) return
        replaying = true
        val mine = wornNow()
        var open = false
        try {
            wear(stroke)
            val kind = if (stroke.pen) PointerKind.STYLUS else PointerKind.FINGER
            val base = SystemClock.uptimeMillis()
            fun sample(p: GamePoint): PenSample? {
                val map = ViewMap.of(runCatching { s.viewMatrix() }.getOrNull()) ?: return null
                val (x, y) = map.toWindow(p.x, p.y)
                return PenSample(x, y, p.pressure, p.tilt, p.orientation, (base + p.t).toDouble())
            }
            s.strokeBegin(kind, listOfNotNull(sample(points[0])))
            open = true
            val last = points.size - 1
            var i = 1
            while (i < last) {
                val wait = base + points[i].t - SystemClock.uptimeMillis()
                if (wait > 0) delay(minOf(wait, FRAME_MS))
                val now = SystemClock.uptimeMillis() - base
                val batch = ArrayList<PenSample>()
                while (i < last && points[i].t <= now) {
                    sample(points[i])?.let(batch::add)
                    i++
                }
                if (batch.isNotEmpty()) s.strokeAdd(batch)
            }
            val wait = base + points[last].t - SystemClock.uptimeMillis()
            if (wait > 0) delay(wait)
            s.strokeEnd(listOfNotNull(sample(points[last])))
            open = false
            vm.strokeEnded()
        } catch (e: CancellationException) {
            if (open) runCatching { s.strokeCancel() }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "the other player's stroke couldn't be drawn", e)
            if (open) runCatching { s.strokeCancel() }
        } finally {
            runCatching { wearBack(mine) }
            replaying = false
        }
    }

    companion object {
        private const val PREFS = "kid"
        private const val STROKES = "game_strokes"
        private const val TAP_UNDO_WAS = "game_tap_undo_was" // set while a game turned two-finger undo off
        private const val NO_TAP_UNDO = "NO_UNDO"
        private const val TAG = "kid-game"
        private const val COUNT_TRIES = 20
        private const val COUNT_WAIT_MS = 25L
        private const val FRAME_MS = 16L
        private const val LEAVE_WAIT_MS = 15_000L
    }
}
