package io.github.drtomasito.doodleden

// M13: one tablet's side of a game: its rules and log, what it tells the other tablet (through a
// GameLink: Nearby, or the loopback of a practice game) and what it does with what it hears (through
// a GameCanvas: the engine's canvas, or a stand-in in tests). No Android here, so a whole game is
// played in the unit tests.

/** Where the other player's strokes go. */
interface GameCanvas {
    /** The other player's [stroke], drawn on this tablet's canvas as fast as it was drawn. */
    suspend fun play(stroke: GameStroke)

    /** The other player took back their last stroke: it goes here too. */
    fun takeBack()

    /** This tablet's player took back their own last stroke. */
    fun undoOwn()

    /** The other player's turn is over. */
    suspend fun turnPassed() {}
}

/**
 * This tablet's side of one game: [mySeat] (0 started it), the game's [gameId], the players'
 * names, the strokes per turn and the canvas's size (the same on both tablets).
 */
class GameMatch(
    val mySeat: Int,
    val gameId: Long,
    myName: String,
    strokesPerTurn: Int,
    val width: Int,
    val height: Int,
    private val link: GameLink,
    private val canvas: GameCanvas,
) {
    val rules = GameRules(strokesPerTurn)
    val log = GameLog()

    val theirSeat: Int get() = 1 - mySeat

    /** The name typed for this tablet's player (sent; empty if none). */
    private val typedName: String = GameWire.cleanName(myName)

    val myName: String = GameWords.name(typedName, mine = true)

    /** The other player's name (from their hello; "You" until then, or if none was typed). */
    var theirName: String = GameWords.YOU
        private set

    /** The other tablet has said hello (it plays). */
    var heard: Boolean = false
        private set

    /** The other tablet speaks another version of the wire (an older or newer app). */
    var wrongVersion: Boolean = false
        private set

    /** The other player left the game on purpose. */
    var theyLeft: Boolean = false
        private set

    /** Told after every change (to redraw the screen). */
    var onChange: () -> Unit = {}

    /** Told each hello heard. */
    var onHello: (GameMessage.Hello) -> Unit = {}

    fun nameOf(seat: Int): String = if (seat == mySeat) myName else theirName

    val myTurn: Boolean get() = !rules.ended && rules.turnSeat == mySeat

    // the numbered messages sent (kept to send again after a drop) and the other's heard so far
    private var sent = 0
    private val outbox = ArrayList<Pair<Int, ByteArray>>()
    private var received = 0
    private val chunks = WireChunks()

    /** Said on connecting, and again on connecting back. */
    fun hello() {
        transmit(GameWire.encode(GameMessage.Hello(GameWire.VERSION, gameId, typedName, mySeat, rules.strokesPerTurn, width, height, received)))
    }

    /** This tablet's player drew [stroke] (already on the canvas): true if it was theirs to draw. */
    fun drew(stroke: GameStroke): Boolean {
        if (!rules.drew(mySeat)) return false
        log.add(mySeat, rules.turn, stroke)
        numbered { GameMessage.Stroke(it, stroke) }
        onChange()
        return true
    }

    /** Takes back this tablet's player's last stroke, on their turn only. */
    fun undo(): Boolean {
        if (!rules.undid(mySeat)) return false
        log.takeBack(mySeat)
        canvas.undoOwn()
        numbered { GameMessage.Undo(it) }
        onChange()
        return true
    }

    /** The turn passes to the other player. */
    fun pass(): Boolean {
        if (!rules.canPass(mySeat) || !rules.pass(mySeat)) return false
        numbered { GameMessage.Pass(it) }
        onChange()
        return true
    }

    /** The game is finished, on both tablets. */
    fun finish() {
        if (rules.ended) return
        rules.end()
        numbered { GameMessage.End(it) }
        onChange()
    }

    /** This tablet leaves the game (the other is told, and offered to play on alone). */
    fun leave() {
        numbered { GameMessage.Bye(it) }
    }

    /** A piece of a message from the other tablet, in the order sent. */
    suspend fun receive(piece: ByteArray) {
        val whole = chunks.join(piece) ?: return
        val m = GameWire.decode(whole) ?: return
        handle(m)
    }

    private suspend fun handle(m: GameMessage) {
        if (m is GameMessage.Hello) {
            wrongVersion = m.version != GameWire.VERSION
            theirName = GameWords.name(m.name, mine = false)
            heard = true
            // what they missed (sent while the link was down) goes again
            for ((seq, bytes) in outbox) if (seq > m.received) transmit(bytes)
            onHello(m)
            onChange()
            return
        }
        val seq = m.seq ?: return
        // each message once, in order (one heard again after a drop is left)
        if (seq != received + 1) return
        received = seq
        when (m) {
            is GameMessage.Stroke -> {
                rules.drewThere(theirSeat)
                log.add(theirSeat, rules.turn, m.stroke)
                onChange()
                canvas.play(m.stroke)
            }
            is GameMessage.Undo -> {
                rules.undidThere(theirSeat)
                if (log.takeBack(theirSeat)) canvas.takeBack()
                onChange()
            }
            is GameMessage.Pass -> {
                rules.passThere(theirSeat)
                onChange()
                canvas.turnPassed()
            }
            is GameMessage.End -> {
                rules.end()
                onChange()
            }
            is GameMessage.Bye -> {
                theyLeft = true
                onChange()
            }
            is GameMessage.Hello -> Unit
        }
    }

    private fun numbered(make: (Int) -> GameMessage) {
        val seq = ++sent
        val bytes = GameWire.encode(make(seq))
        outbox += seq to bytes
        transmit(bytes)
    }

    private fun transmit(bytes: ByteArray) {
        for (piece in chunks.cut(bytes)) link.send(piece)
    }
}

/**
 * A practice game's canvas for one seat: both players draw on this one tablet, so the other's
 * strokes are already on the canvas (drawn live). They are kept as they came over the wire and,
 * as their turn ends, taken off and drawn again from those messages, as fast as they were drawn:
 * just what the other tablet would show. So a practice game tries the whole way a stroke goes but
 * the radio.
 */
class PracticeCanvas(private val engine: GameCanvas, private val replayingChanged: (Boolean) -> Unit = {}) : GameCanvas {
    private val waiting = ArrayList<GameStroke>()

    /** The strokes heard this turn, still to be drawn again. */
    val heard: List<GameStroke> get() = waiting

    /** Set while the turn's strokes are drawn again. */
    var replaying: Boolean = false
        private set(value) {
            field = value
            replayingChanged(value)
        }

    override suspend fun play(stroke: GameStroke) {
        waiting += stroke
    }

    override fun takeBack() {
        if (waiting.isNotEmpty()) waiting.removeAt(waiting.size - 1)
    }

    override fun undoOwn() = engine.undoOwn()

    override suspend fun turnPassed() {
        val strokes = waiting.toList()
        waiting.clear()
        if (strokes.isEmpty()) return
        replaying = true
        try {
            // the live strokes off (each was one step), then the ones heard drawn in their place
            repeat(strokes.size) { engine.takeBack() }
            for (s in strokes) engine.play(s)
        } finally {
            replaying = false
        }
    }
}
