package io.github.drtomasito.doodleden

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M13: every game message goes to bytes and back the same; long strokes go in pieces; bad bytes never crash. */
class GameWireTest {
    private fun stroke(n: Int = 5, step: Int = 7) = GameStroke(
        brush = "marker",
        color = 0x2F5FD0,
        size = 0.42f,
        erase = false,
        width = 31.5f,
        pen = true,
        points = List(n) { i -> GamePoint(100f + i * 3.25f, 2000f - i * 1.5f, (i % 10) / 9f, (i % 4) * 0.3f, (i % 600) * 0.01f - 3f, i * step) },
    )

    private fun assertSameStroke(a: GameStroke, b: GameStroke) {
        assertEquals(a.brush, b.brush)
        assertEquals(a.color, b.color)
        assertEquals(a.size, b.size, 0f)
        assertEquals(a.erase, b.erase)
        assertEquals(a.width, b.width, 0f)
        assertEquals(a.pen, b.pen)
        assertEquals(a.points.size, b.points.size)
        for ((p, q) in a.points.zip(b.points)) {
            assertEquals(p.x, q.x, 0f) // places exactly
            assertEquals(p.y, q.y, 0f)
            assertEquals(p.pressure, q.pressure, 1f / 60000f)
            assertEquals(p.tilt, q.tilt, 0.0001f)
            assertEquals(p.orientation, q.orientation, 0.0002f)
            assertEquals(p.t, q.t)
        }
    }

    @Test
    fun aStrokeGoesAndComesBackTheSame() {
        val s = stroke(200)
        val back = GameWire.decode(GameWire.encode(GameMessage.Stroke(7, s))) as GameMessage.Stroke
        assertEquals(7, back.seq)
        assertSameStroke(s, back.stroke)
    }

    @Test
    fun anEraserStrokeAndAFingerOneToo() {
        val s = stroke(3).copy(brush = "", erase = true, size = -1f, pen = false, color = 0xFFFFFF)
        val back = (GameWire.decode(GameWire.encode(GameMessage.Stroke(1, s))) as GameMessage.Stroke).stroke
        assertSameStroke(s, back)
    }

    @Test
    fun aDotOfOnePoint() {
        val s = stroke(1)
        assertSameStroke(s, (GameWire.decode(GameWire.encode(GameMessage.Stroke(2, s))) as GameMessage.Stroke).stroke)
    }

    @Test
    fun everyOtherMessage() {
        val hello = GameMessage.Hello(GameWire.VERSION, 0x7123456789ABCDEFL, "Dad", 0, 3, 2400, 1600, 12)
        assertEquals(hello, GameWire.decode(GameWire.encode(hello)))
        for (m in listOf(GameMessage.Undo(3), GameMessage.Pass(4), GameMessage.End(5), GameMessage.Bye(6))) {
            assertEquals(m, GameWire.decode(GameWire.encode(m)))
        }
    }

    @Test
    fun aTypedNameIsTrimmedAndKeptShort() {
        val hello = GameMessage.Hello(GameWire.VERSION, 1L, "  A very very very long name indeed\n", 1, 3, 10, 10, 0)
        val back = GameWire.decode(GameWire.encode(hello)) as GameMessage.Hello
        assertEquals("A very very very long na", back.name)
        assertEquals(GameWire.NAME_MOST, back.name.length)
    }

    @Test
    fun timesNeverGoBack() {
        // a point listed earlier than the one before it keeps its order on the way
        val s = stroke(3).let { it.copy(points = listOf(it.points[0].copy(t = 10), it.points[1].copy(t = 5), it.points[2].copy(t = 20))) }
        val back = (GameWire.decode(GameWire.encode(GameMessage.Stroke(1, s))) as GameMessage.Stroke).stroke
        assertEquals(listOf(10, 10, 20), back.points.map { it.t })
    }

    @Test
    fun aThreeStrokeTurnIsAFewKilobytes() {
        // about two seconds of a pen at 120 points a second
        val bytes = GameWire.encode(GameMessage.Stroke(1, stroke(240, 8))).size
        assertTrue("a stroke of 240 points took $bytes bytes", bytes < 240 * 16 + 64)
    }

    @Test
    fun badBytesAreNoMessage() {
        assertNull(GameWire.decode(ByteArray(0)))
        assertNull(GameWire.decode(byteArrayOf(1, 2, 3)))
        assertNull(GameWire.decode(byteArrayOf(0x44, 99)))
        val good = GameWire.encode(GameMessage.Stroke(1, stroke(50)))
        // cut short anywhere: nothing, never a crash
        for (n in 1 until good.size step 13) assertNull(GameWire.decode(good.copyOf(n)))
    }

    @Test
    fun aLongStrokeGoesInPiecesAndComesBackWhole() {
        val long = GameWire.encode(GameMessage.Stroke(9, stroke(5000, 4)))
        assertTrue(long.size > WireChunks.MOST)
        val sender = WireChunks()
        val pieces = sender.cut(long)
        assertTrue(pieces.size > 1)
        for (p in pieces) assertTrue(p.size <= WireChunks.MOST)
        val receiver = WireChunks()
        val got = pieces.mapNotNull { receiver.join(it) }
        assertEquals(1, got.size)
        assertArrayEquals(long, got[0])
        assertSameStroke(stroke(5000, 4), (GameWire.decode(got[0]) as GameMessage.Stroke).stroke)
    }

    @Test
    fun piecesInAnyOrder() {
        val long = GameWire.encode(GameMessage.Stroke(9, stroke(6000, 4)))
        val pieces = WireChunks().cut(long)
        val receiver = WireChunks()
        val got = pieces.reversed().mapNotNull { receiver.join(it) }
        assertArrayEquals(long, got.single())
    }

    @Test
    fun aShortMessageGoesAsItIs() {
        val m = GameWire.encode(GameMessage.Pass(2))
        val pieces = WireChunks().cut(m)
        assertEquals(1, pieces.size)
        assertArrayEquals(m, pieces[0])
        assertArrayEquals(m, WireChunks().join(m))
    }

    @Test
    fun theEndpointNameCarriesTheGameAndTheName() {
        val id = 0x7FEDCBA987654321L
        assertEquals(id to "Dad", GameEndpointName.read(GameEndpointName.make(id, "Dad")))
        assertEquals(5L to "", GameEndpointName.read(GameEndpointName.make(5L, "")))
        assertNull(GameEndpointName.readOrNull("someone's phone"))
        assertNull(GameEndpointName.readOrNull("zz|x"))
    }
}
