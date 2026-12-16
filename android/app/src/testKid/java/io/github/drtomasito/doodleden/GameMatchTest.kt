package io.github.drtomasito.doodleden

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M13: whole games between two tablets' sides, through the real messages and bytes (a loopback in
 * place of Nearby), each with a stand-in canvas: both keep the same drawing through strokes,
 * undo, passing, the end, a dropped link and a goodbye. And the practice game's way of drawing
 * the turn again from its messages.
 */
class GameMatchTest {
    /** A canvas standing in for the engine's: the strokes on it, in order. */
    private class FakeCanvas : GameCanvas {
        val strokes = ArrayList<GameStroke>()
        val log = ArrayList<String>()

        override suspend fun play(stroke: GameStroke) {
            strokes += stroke
            log += "play"
        }

        override fun takeBack() {
            strokes.removeAt(strokes.size - 1)
            log += "takeBack"
        }

        override fun undoOwn() {
            strokes.removeAt(strokes.size - 1)
            log += "undoOwn"
        }
    }

    /** Two tablets: A started the game (seat 0), B joined; their messages wait until [pump]. A link [down] loses them. */
    private inner class Two(strokes: Int = 3, aName: String = "", bName: String = "") {
        val toA = ArrayList<ByteArray>()
        val toB = ArrayList<ByteArray>()
        var down = false
        val canvasA = FakeCanvas()
        val canvasB = FakeCanvas()
        private val links = LoopbackLink.pair(toFirst = { if (!down) toA += it }, toSecond = { if (!down) toB += it })
        val a = GameMatch(0, 42L, aName, strokes, 2400, 1600, links.first, canvasA)
        val b = GameMatch(1, 42L, bName, strokes, 2400, 1600, links.second, canvasB)

        fun pump() = runBlocking {
            while (toA.isNotEmpty() || toB.isNotEmpty()) {
                if (toA.isNotEmpty()) a.receive(toA.removeAt(0))
                if (toB.isNotEmpty()) b.receive(toB.removeAt(0))
            }
        }

        /** [m]'s player draws [s] on their own tablet (the engine draws it there; the game is told). */
        fun draw(m: GameMatch, s: GameStroke): Boolean {
            val canvas = if (m === a) canvasA else canvasB
            canvas.strokes += s
            val took = m.drew(s)
            if (!took) canvas.strokes.removeAt(canvas.strokes.size - 1)
            return took
        }
    }

    private var n = 0

    private fun s(): GameStroke {
        n++
        return GameStroke("marker", n, 0.3f, false, 20f, true, listOf(GamePoint(n.toFloat(), 1f, 0f, t = 0), GamePoint(n + 10f, 5f, 1f, t = 30)))
        // (pressures the wire carries exactly: it keeps pressure to 1/65535)
    }

    @Test
    fun aWholeGameKeepsBothDrawingsTheSame() {
        val g = Two(strokes = 2, aName = "Dad")
        g.a.hello()
        g.b.hello()
        g.pump()
        assertEquals("Dad", g.b.theirName)
        assertEquals("You", g.a.theirName) // nothing typed on B
        assertEquals("Me", g.b.myName)
        assertTrue(g.a.myTurn)
        assertFalse(g.b.myTurn)

        // A's turn: two strokes, then pass
        assertTrue(g.draw(g.a, s()))
        assertFalse(g.draw(g.b, s())) // not B's turn: nothing
        assertTrue(g.draw(g.a, s()))
        assertFalse(g.draw(g.a, s())) // no third dot
        g.pump()
        assertEquals(g.canvasA.strokes, g.canvasB.strokes)
        assertEquals(2, g.b.rules.used)
        assertTrue(g.a.pass())
        g.pump()
        assertTrue(g.b.myTurn)
        assertFalse(g.a.myTurn)

        // B's turn: one stroke, taken back, two more
        assertTrue(g.draw(g.b, s()))
        g.pump()
        assertEquals(3, g.canvasA.strokes.size)
        assertFalse(g.a.undo()) // A can't take back B's stroke
        assertTrue(g.b.undo())
        g.pump()
        assertEquals(2, g.canvasA.strokes.size)
        assertEquals(g.canvasA.strokes, g.canvasB.strokes)
        assertTrue(g.draw(g.b, s()))
        assertTrue(g.draw(g.b, s()))
        assertTrue(g.b.rules.full)
        assertTrue(g.b.pass())
        g.pump()
        assertEquals(g.canvasA.strokes, g.canvasB.strokes)
        assertEquals(4, g.canvasA.strokes.size)

        // the end, from A: both ended, both logs the same, three turns
        g.a.finish()
        g.pump()
        assertTrue(g.a.rules.ended)
        assertTrue(g.b.rules.ended)
        assertEquals(g.a.log.strokes, g.b.log.strokes)
        assertEquals(listOf(0, 1), g.a.log.turns().map { it.seat })
        assertEquals(listOf(2, 2), g.a.log.turns().map { it.strokes.size })
    }

    @Test
    fun aDroppedLinkLosesNothing() {
        val g = Two()
        g.a.hello()
        g.b.hello()
        g.pump()
        g.draw(g.a, s())
        g.pump()
        // the link drops: A draws on; nothing arrives
        g.down = true
        g.draw(g.a, s())
        g.draw(g.a, s())
        g.a.pass()
        g.pump()
        assertEquals(1, g.canvasB.strokes.size)
        assertFalse(g.b.myTurn)
        // back: each says hello with what it has; what was missed comes, once
        g.down = false
        g.a.hello()
        g.b.hello()
        g.pump()
        assertEquals(g.canvasA.strokes, g.canvasB.strokes)
        assertTrue(g.b.myTurn)
        // said again: nothing is taken twice
        g.a.hello()
        g.b.hello()
        g.pump()
        assertEquals(3, g.canvasB.strokes.size)
        assertEquals(g.a.log.strokes, g.b.log.strokes)
    }

    @Test
    fun aGoodbyeIsHeard() {
        val g = Two()
        g.a.leave()
        g.pump()
        assertTrue(g.b.theyLeft)
        assertFalse(g.a.theyLeft)
    }

    @Test
    fun anotherVersionIsSaid() {
        val g = Two()
        val hello = GameWire.encode(GameMessage.Hello(GameWire.VERSION + 1, 42L, "", 0, 3, 2400, 1600, 0))
        runBlocking { g.b.receive(hello) }
        assertTrue(g.b.wrongVersion)
    }

    @Test
    fun aLongStrokeCrossesInPieces() {
        val g = Two()
        val long = GameStroke("pencil", 1, 0.5f, false, 4f, true, List(6000) { GamePoint(it.toFloat(), it * 0.5f, 0.5f, t = it * 4) })
        g.draw(g.a, long)
        assertTrue(g.toB.size > 1)
        g.pump()
        assertEquals(6000, g.canvasB.strokes.single().points.size)
    }

    @Test
    fun theScreensWords() {
        val g = Two(aName = "Dad")
        g.a.hello()
        g.b.hello()
        g.pump()
        val aView = gameView(g.a, practice = false, passing = false, replaying = false)
        assertEquals("Your turn!", aView.banner)
        assertTrue(aView.canDraw)
        assertFalse(aView.canUndo)
        assertFalse(aView.canPass)
        val bView = gameView(g.b, practice = false, passing = false, replaying = false)
        assertEquals("Dad is drawing…", bView.banner)
        assertFalse(bView.canDraw)
        g.draw(g.a, s())
        assertTrue(gameView(g.a, practice = false, passing = false, replaying = false).canUndo)
        // while the other's stroke is drawn here, nothing can be done
        assertFalse(gameView(g.a, practice = false, passing = false, replaying = true).canDraw)
        // the last dot: passing, said
        g.draw(g.a, s())
        g.draw(g.a, s())
        val full = gameView(g.a, practice = false, passing = true, replaying = false)
        assertFalse(full.canDraw)
        assertTrue(full.canUndo)
        assertEquals("Passing to the other tablet…", full.passing)
        g.a.finish()
        assertEquals("The end!", gameView(g.a, practice = false, passing = false, replaying = false).banner)
    }

    @Test
    fun aPracticeGameDrawsTheTurnAgainFromItsMessages() = runBlocking {
        // one tablet: both seats' strokes go on the one canvas (drawn live), and through the loopback
        val engine = FakeCanvas()
        val toFirst = ArrayList<ByteArray>()
        val toSecond = ArrayList<ByteArray>()
        val (la, lb) = LoopbackLink.pair(toFirst = { toFirst += it }, toSecond = { toSecond += it })
        val first = GameMatch(0, 1L, "Me", 3, 2400, 1600, la, PracticeCanvas(engine))
        val secondCanvas = PracticeCanvas(engine)
        val second = GameMatch(1, 1L, "You", 3, 2400, 1600, lb, secondCanvas)
        suspend fun pump() {
            while (toFirst.isNotEmpty() || toSecond.isNotEmpty()) {
                if (toFirst.isNotEmpty()) first.receive(toFirst.removeAt(0))
                if (toSecond.isNotEmpty()) second.receive(toSecond.removeAt(0))
            }
        }
        first.hello()
        second.hello()
        pump()
        assertEquals("Me", second.theirName)
        assertEquals("You", first.theirName)
        // Me draws three (live on the canvas), takes one back, draws again
        val drawn = List(3) { s() }
        for (x in drawn) {
            engine.strokes += x
            assertTrue(first.drew(x))
        }
        pump()
        assertEquals(3, secondCanvas.heard.size)
        assertTrue(first.undo()) // on the canvas at once (undoOwn), and the heard one dropped
        pump()
        assertEquals(2, engine.strokes.size)
        assertEquals(2, secondCanvas.heard.size)
        val again = s()
        engine.strokes += again
        first.drew(again)
        first.pass()
        engine.log.clear()
        pump()
        // the turn over: its three live strokes off, and the three heard drawn in their place
        assertEquals(listOf("takeBack", "takeBack", "takeBack", "play", "play", "play"), engine.log)
        assertEquals(listOf(drawn[0], drawn[1], again), engine.strokes)
        assertTrue(secondCanvas.heard.isEmpty())
        assertTrue(second.myTurn)
        assertFalse(first.myTurn)
        assertEquals("Turn: You", gameView(second, practice = true, passing = false, replaying = false).banner)
        assertEquals("Watch what Me drew…", gameView(second, practice = true, passing = false, replaying = true).banner)
        assertNull(gameView(second, practice = true, passing = false, replaying = false).passing)
    }
}
