package io.github.drtomasito.doodleden

// M13: the two-tablet game's rules as plain logic (no screen, no radio), so they are tested alone.
// Two seats: 0 started the game (or is the first player of a practice game), 1 joined. The player
// whose turn it is draws up to [GameRules.strokesPerTurn] strokes (the dots), may take back their
// own strokes of this turn, and passes the turn on (by drawing the last dot, or Pass).

class GameRules(strokesPerTurn: Int, firstSeat: Int = 0) {
    val strokesPerTurn: Int = clampStrokes(strokesPerTurn)

    /** Whose turn it is. */
    var turnSeat: Int = firstSeat.coerceIn(0, 1)
        private set

    /** The turn's number, from 1. */
    var turn: Int = 1
        private set

    /** Strokes drawn this turn. */
    var used: Int = 0
        private set

    var ended: Boolean = false
        private set

    /** The dots still full this turn. */
    val left: Int get() = (strokesPerTurn - used).coerceAtLeast(0)

    /** Every dot of this turn used: the turn passes on (after a moment to take one back). */
    val full: Boolean get() = used >= strokesPerTurn

    fun canDraw(seat: Int): Boolean = !ended && seat == turnSeat && used < strokesPerTurn

    fun canUndo(seat: Int): Boolean = !ended && seat == turnSeat && used > 0

    /** Passing before the dots are used: only once something is drawn. */
    fun canPass(seat: Int): Boolean = !ended && seat == turnSeat && used > 0

    /** [seat] drew a stroke: true if it was theirs to draw. */
    fun drew(seat: Int): Boolean {
        if (!canDraw(seat)) return false
        used++
        return true
    }

    /**
     * [seat]'s stroke came from the other tablet: it is taken whatever this tablet thought (both
     * tablets keep the same drawing). One that came out of turn starts [seat]'s turn.
     */
    fun drewThere(seat: Int) {
        if (ended) return
        if (seat != turnSeat) startTurn(seat)
        used = (used + 1).coerceAtMost(strokesPerTurn)
    }

    /** [seat] took back a stroke: true if it was theirs to take back. */
    fun undid(seat: Int): Boolean {
        if (!canUndo(seat)) return false
        used--
        return true
    }

    /** The other tablet took back a stroke (taken whatever this tablet thought). */
    fun undidThere(seat: Int) {
        if (!ended && seat == turnSeat && used > 0) used--
    }

    /** [seat] passed the turn on: true if it was theirs. */
    fun pass(seat: Int): Boolean {
        if (ended || seat != turnSeat) return false
        startTurn(1 - seat)
        return true
    }

    /** The other tablet passed: the turn is the other's (this one's) from now. */
    fun passThere(seat: Int) {
        if (ended) return
        startTurn(1 - seat)
    }

    fun end() {
        ended = true
    }

    /** The dots to show, first to last: true for each still full. */
    fun dots(): List<Boolean> = List(strokesPerTurn) { it < left }

    private fun startTurn(seat: Int) {
        turnSeat = seat.coerceIn(0, 1)
        turn++
        used = 0
    }

    companion object {
        const val LEAST_STROKES = 1
        const val MOST_STROKES = 5
        const val START_STROKES = 3

        /** The canvas every game is drawn on, whatever the tablets' screens (each zooms and pans on its own). */
        const val CANVAS_WIDTH = 2400
        const val CANVAS_HEIGHT = 1600

        /** How long the last dot's stroke can still be taken back before the turn passes on, ms. */
        const val LAST_DOT_WAIT_MS = 2500L

        fun clampStrokes(n: Int): Int = n.coerceIn(LEAST_STROKES, MOST_STROKES)
    }
}

/** One stroke of the game: who drew it, in which turn. */
data class LoggedStroke(val seat: Int, val turn: Int, val stroke: GameStroke)

/** One turn of the game, for the replay at the end. */
data class GameTurn(val seat: Int, val number: Int, val strokes: List<GameStroke>)

/** Every stroke of the game in the order drawn (both tablets keep the same), for the replay. */
class GameLog {
    private val all = ArrayList<LoggedStroke>()

    val strokes: List<LoggedStroke> get() = all

    val size: Int get() = all.size

    fun add(seat: Int, turn: Int, stroke: GameStroke) {
        all += LoggedStroke(seat, turn, stroke)
    }

    /** [seat]'s last stroke taken out (an undo); false if the last stroke isn't [seat]'s. */
    fun takeBack(seat: Int): Boolean {
        val last = all.lastOrNull() ?: return false
        if (last.seat != seat) return false
        all.removeAt(all.size - 1)
        return true
    }

    /** The strokes turn by turn (a turn with none left out), numbered 1, 2, 3 as they show. */
    fun turns(): List<GameTurn> {
        val out = ArrayList<GameTurn>()
        var current: MutableList<GameStroke>? = null
        var key: Pair<Int, Int>? = null
        for (s in all) {
            if (key != s.turn to s.seat) {
                current = ArrayList()
                key = s.turn to s.seat
                out += GameTurn(s.seat, out.size + 1, current)
            }
            current?.add(s.stroke)
        }
        return out
    }
}

/**
 * The replay at the end: every turn in order, each stroke drawn as fast as it was (sped up by
 * [speed], no stroke longer than [STROKE_MOST_MS]), a short gap between strokes and a longer one
 * (its name shown) between turns. [at] says what shows at a time from the replay's start.
 */
class ReplayPlan(turns: List<GameTurn>, private val speed: Float = 2f) {
    /** A stroke's place in the replay: its turn, and when it starts and ends, ms. */
    data class Part(val turn: GameTurn, val stroke: GameStroke, val start: Long, val end: Long)

    /** What shows at one moment: the strokes drawn whole, the one being drawn and how many of its points, and the turn. */
    data class Moment(val done: Int, val drawing: GameStroke?, val points: Int, val turn: GameTurn?, val over: Boolean)

    val parts: List<Part>
    val length: Long

    init {
        var t = 0L
        val list = ArrayList<Part>()
        for (turn in turns) {
            t += TURN_GAP_MS
            for (s in turn.strokes) {
                val d = (s.duration / speed).toLong().coerceIn(1L, STROKE_MOST_MS)
                list += Part(turn, s, t, t + d)
                t += d + STROKE_GAP_MS
            }
        }
        parts = list
        length = t
    }

    fun at(ms: Long): Moment {
        if (parts.isEmpty()) return Moment(0, null, 0, null, over = true)
        var done = 0
        for (p in parts) {
            if (ms >= p.end) {
                done++
                continue
            }
            if (ms < p.start) {
                // between strokes (or before a turn's first): the coming one's turn shows
                return Moment(done, null, 0, p.turn, over = false)
            }
            val share = (ms - p.start).toFloat() / (p.end - p.start).coerceAtLeast(1L)
            // the points drawn by now, as their own times say (sped up as the stroke is)
            val until = share * p.stroke.duration
            val n = p.stroke.points.count { it.t <= until }.coerceAtLeast(1)
            return Moment(done, p.stroke, n, p.turn, over = false)
        }
        return Moment(done, null, 0, parts.last().turn, over = ms >= length)
    }

    companion object {
        const val TURN_GAP_MS = 900L
        const val STROKE_GAP_MS = 150L
        const val STROKE_MOST_MS = 3000L
    }
}

/** The words the game shows, from one tablet's side (plain functions, tested). */
object GameWords {
    const val ME = "Me"
    const val YOU = "You"

    /** A player's name: the one typed, else "Me" for this tablet's player and "You" for the other. */
    fun name(typed: String?, mine: Boolean): String = GameWire.cleanName(typed.orEmpty()).ifEmpty { if (mine) ME else YOU }

    /**
     * The line over the canvas: on this tablet's turn "Your turn!", on the other's "Dad is
     * drawing…" (its name, or "The other tablet" if none was typed). A practice game (both
     * players here): "Turn: Me".
     */
    fun banner(practice: Boolean, mine: Boolean, name: String): String = when {
        practice -> "Turn: $name"
        mine -> "Your turn!"
        name == YOU || name.isBlank() -> "The other tablet is drawing…"
        else -> "$name is drawing…"
    }

    /** Said while the last dot's stroke can still be taken back. */
    fun passing(nextName: String, practice: Boolean, nextIsHere: Boolean): String = when {
        practice || nextIsHere -> "Now it's $nextName's turn…"
        nextName == YOU -> "Passing to the other tablet…"
        else -> "Passing to $nextName…"
    }

    /** A found game's button on the joining tablet. */
    fun joinLabel(hostName: String, index: Int, count: Int): String = when {
        hostName.isNotBlank() && hostName != ME -> "Join $hostName's game"
        count > 1 -> "Join game ${index + 1}"
        else -> "Join the game"
    }
}
