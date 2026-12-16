package io.github.drtomasito.doodleden

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.math.PI
import kotlin.math.roundToInt

// M13: the two-tablet game's messages and their bytes. Strokes go as pen points, never as pictures:
// each point's place on the canvas (canvas pixels, the same fixed canvas on both tablets), its
// pressure, the pen's lean and when it came (ms from the stroke's start); with the stroke's brush,
// colour and size. Plain Kotlin, so every message is tested going to bytes and back.

/** One pen point of a stroke: canvas pixels, pressure 0..1, lean (radians from upright), its direction (radians), ms from the stroke's start. */
data class GamePoint(val x: Float, val y: Float, val pressure: Float, val tilt: Float = 0f, val orientation: Float = 0f, val t: Int)

/**
 * One stroke as it was drawn: the kid brush's id ([KidBrush.id]; empty if it was none of them), its
 * colour (sRGB 0xRRGGBB), its size slider (0..1; below 0: the eraser's own size, for the pen's
 * button), whether it erased, its width on the canvas at a full press (pixels, for the replay at the
 * end), whether a pen drew it (else a finger), and its points.
 */
data class GameStroke(
    val brush: String,
    val color: Int,
    val size: Float,
    val erase: Boolean,
    val width: Float,
    val pen: Boolean,
    val points: List<GamePoint>,
) {
    /** How long it took to draw, ms. */
    val duration: Int get() = points.lastOrNull()?.t ?: 0
}

/** What one tablet tells the other. Every message but [Hello] is numbered ([seq], from 1 on each tablet) so none is taken twice and a lost one can be sent again. */
sealed class GameMessage {
    /**
     * Said first on connecting (and again on connecting back after a drop): the wire's [version],
     * the game's [gameId], the sender's [name] and [seat] (0 started the game), the strokes per
     * turn and the canvas's size (the starter's), and how many of the other's numbered messages
     * the sender has ([received]: the ones after it are sent again).
     */
    data class Hello(
        val version: Int,
        val gameId: Long,
        val name: String,
        val seat: Int,
        val strokesPerTurn: Int,
        val width: Int,
        val height: Int,
        val received: Int,
    ) : GameMessage()

    data class Stroke(val seq: Int, val stroke: GameStroke) : GameMessage()

    /** The sender took back its last stroke. */
    data class Undo(val seq: Int) : GameMessage()

    /** The sender's turn is over: the other draws now. */
    data class Pass(val seq: Int) : GameMessage()

    /** The game is finished (either may finish it). */
    data class End(val seq: Int) : GameMessage()

    /** The sender left the game on purpose (not a drop). */
    data class Bye(val seq: Int) : GameMessage()
}

/** The number of a numbered message, or null for [GameMessage.Hello]. */
val GameMessage.seq: Int?
    get() = when (this) {
        is GameMessage.Hello -> null
        is GameMessage.Stroke -> seq
        is GameMessage.Undo -> seq
        is GameMessage.Pass -> seq
        is GameMessage.End -> seq
        is GameMessage.Bye -> seq
    }

/** The messages as bytes, and back. A message that can't be read comes back as null, never as a crash. */
object GameWire {
    /** The wire's version: a tablet with another one says so instead of playing wrongly. */
    const val VERSION = 1

    /** The first byte of every message. */
    private const val MAGIC: Byte = 0x44

    private const val HELLO: Byte = 1
    private const val STROKE: Byte = 2
    private const val UNDO: Byte = 3
    private const val PASS: Byte = 4
    private const val END: Byte = 5
    private const val BYE: Byte = 6
    internal const val CHUNK: Byte = 9

    /** The longest name sent (a grown-up types it). */
    const val NAME_MOST = 24

    /** The most points one stroke may carry (about 40 s of a fast pen); more are left off its end. */
    const val POINTS_MOST = 20_000

    fun encode(m: GameMessage): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(MAGIC.toInt())
            when (m) {
                is GameMessage.Hello -> {
                    out.writeByte(HELLO.toInt())
                    out.writeInt(m.version)
                    out.writeLong(m.gameId)
                    out.writeUTF(cleanName(m.name))
                    out.writeByte(m.seat)
                    out.writeByte(m.strokesPerTurn)
                    out.writeInt(m.width)
                    out.writeInt(m.height)
                    out.writeInt(m.received)
                }
                is GameMessage.Stroke -> {
                    out.writeByte(STROKE.toInt())
                    out.writeInt(m.seq)
                    writeStroke(out, m.stroke)
                }
                is GameMessage.Undo -> numbered(out, UNDO, m.seq)
                is GameMessage.Pass -> numbered(out, PASS, m.seq)
                is GameMessage.End -> numbered(out, END, m.seq)
                is GameMessage.Bye -> numbered(out, BYE, m.seq)
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): GameMessage? = try {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            if (input.readByte() != MAGIC) return null
            when (input.readByte()) {
                HELLO -> GameMessage.Hello(
                    version = input.readInt(),
                    gameId = input.readLong(),
                    name = cleanName(input.readUTF()),
                    seat = input.readUnsignedByte(),
                    strokesPerTurn = input.readUnsignedByte(),
                    width = input.readInt(),
                    height = input.readInt(),
                    received = input.readInt(),
                )
                STROKE -> {
                    val seq = input.readInt()
                    GameMessage.Stroke(seq, readStroke(input) ?: return null)
                }
                UNDO -> GameMessage.Undo(input.readInt())
                PASS -> GameMessage.Pass(input.readInt())
                END -> GameMessage.End(input.readInt())
                BYE -> GameMessage.Bye(input.readInt())
                else -> null
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /** A typed name as it is kept and sent: trimmed, no line breaks, at most [NAME_MOST] characters. */
    fun cleanName(name: String): String = name.replace(Regex("[\\r\\n\\t]"), " ").trim().take(NAME_MOST)

    private fun numbered(out: DataOutputStream, type: Byte, seq: Int) {
        out.writeByte(type.toInt())
        out.writeInt(seq)
    }

    private fun writeStroke(out: DataOutputStream, s: GameStroke) {
        out.writeUTF(s.brush.take(64))
        out.writeInt(s.color and 0xFFFFFF)
        out.writeFloat(s.size)
        out.writeBoolean(s.erase)
        out.writeFloat(s.width)
        out.writeBoolean(s.pen)
        val points = s.points.take(POINTS_MOST)
        out.writeInt(points.size)
        var last = 0
        for (p in points) {
            out.writeFloat(p.x)
            out.writeFloat(p.y)
            out.writeShort(unit16(p.pressure))
            out.writeShort(unit16(p.tilt / HALF_PI))
            out.writeShort((p.orientation / PI.toFloat() * 32767f).roundToInt().coerceIn(-32767, 32767))
            // time as the step from the point before (a few ms), never back
            val step = (p.t - last).coerceAtLeast(0)
            writeVarInt(out, step)
            last += step
        }
    }

    private fun readStroke(input: DataInputStream): GameStroke? {
        val brush = input.readUTF()
        val color = input.readInt() and 0xFFFFFF
        val size = input.readFloat()
        val erase = input.readBoolean()
        val width = input.readFloat()
        val pen = input.readBoolean()
        val count = input.readInt()
        if (count < 0 || count > POINTS_MOST) return null
        val points = ArrayList<GamePoint>(count)
        var t = 0
        repeat(count) {
            val x = input.readFloat()
            val y = input.readFloat()
            val pressure = input.readUnsignedShort() / 65535f
            val tilt = input.readUnsignedShort() / 65535f * HALF_PI
            val orientation = input.readShort() / 32767f * PI.toFloat()
            t += readVarInt(input)
            if (!x.isFinite() || !y.isFinite()) return null
            points += GamePoint(x, y, pressure, tilt, orientation, t)
        }
        return GameStroke(brush, color, if (size.isFinite()) size else 0.5f, erase, if (width.isFinite()) width else 0f, pen, points)
    }

    private fun unit16(v: Float): Int = (v.coerceIn(0f, 1f) * 65535f).roundToInt()

    private fun writeVarInt(out: DataOutputStream, value: Int) {
        var v = value
        while (v >= 0x80) {
            out.writeByte((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.writeByte(v)
    }

    private fun readVarInt(input: DataInputStream): Int {
        var shift = 0
        var v = 0
        while (shift < 32) {
            val b = input.readUnsignedByte()
            v = v or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return v
            shift += 7
        }
        throw IOException("a number too long")
    }

    private const val HALF_PI = (PI / 2).toFloat()
}

/**
 * Messages cut to fit the link's largest message (Nearby's is 32 KB) and joined again on the other
 * side. A message that fits goes as it is; a longer one (a very long stroke) goes in numbered
 * pieces, each with the message's own number, its place and the count.
 */
class WireChunks(private val most: Int = MOST) {
    private var nextId = 1

    /** [message]'s bytes as the pieces to send, in order. */
    fun cut(message: ByteArray): List<ByteArray> {
        if (message.size <= most) return listOf(message)
        val room = most - HEADER
        val count = (message.size + room - 1) / room
        val id = nextId++
        return List(count) { i ->
            val from = i * room
            val to = minOf(message.size, from + room)
            val bytes = ByteArrayOutputStream(HEADER + to - from)
            DataOutputStream(bytes).use { out ->
                out.writeByte(0x44)
                out.writeByte(GameWire.CHUNK.toInt())
                out.writeInt(id)
                out.writeShort(i)
                out.writeShort(count)
                out.write(message, from, to - from)
            }
            bytes.toByteArray()
        }
    }

    private val waiting = HashMap<Int, Array<ByteArray?>>()

    /** A piece received: the whole message once its last piece is in, else null. A message that isn't in pieces comes back as it is. */
    fun join(piece: ByteArray): ByteArray? {
        if (piece.size < 2 || piece[0] != 0x44.toByte() || piece[1] != GameWire.CHUNK) return piece
        if (piece.size < HEADER) return null
        val input = DataInputStream(ByteArrayInputStream(piece))
        input.skipBytes(2)
        val id = input.readInt()
        val index = input.readUnsignedShort()
        val count = input.readUnsignedShort()
        if (count == 0 || index >= count) return null
        val parts = waiting.getOrPut(id) { arrayOfNulls(count) }
        if (parts.size != count) return null
        parts[index] = piece.copyOfRange(HEADER, piece.size)
        if (parts.any { it == null }) return null
        waiting.remove(id)
        val whole = ByteArrayOutputStream()
        for (p in parts) whole.write(p!!)
        return whole.toByteArray()
    }

    companion object {
        /** Nearby Connections' largest message of bytes (ConnectionsClient.MAX_BYTES_DATA_SIZE), with room to spare. */
        const val MOST = 32 * 1024 - 64
        private const val HEADER = 2 + 4 + 2 + 2
    }
}
