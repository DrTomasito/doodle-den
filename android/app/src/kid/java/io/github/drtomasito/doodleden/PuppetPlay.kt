package io.github.drtomasito.doodleden

import kotlin.math.ceil
import kotlin.math.floor

// Animation A1: playing. Gliding between two poses, a move at a time (frames and their lengths;
// Loop, Ping-Pong, once), a queue of moves (motion cards) blending one into the next, lengths, and
// poses at a steady number of pictures a second for saving a video. Times are milliseconds. Every
// function takes the puppet it plays on: its own limits keep each bone where it may go.
//
// Smooth works as in the flip book: Off holds each frame and snaps to the next; A little eases
// from each frame into the next; A lot eases and overshoots a little, then settles. A frame's time
// is the glide from it into the next frame, so a looping move's last frame glides into its first
// (no jump at the seam) and a move played once holds its last frame.
//
// Gliding works on each bone's turn against its parent (PuppetSolve.turns), so what hangs from a
// bone turns with it; a bone with a limit glides through the turns it is allowed (an elbow from
// straight to bent goes through bent, never round the back), the rest the short way round.
//
// Ideas (not code) from research/ (permissive): Bone-2D's close-the-loop, Ping-Pong and overshoot
// timing (loops.ts, playback.ts, tween.ts) and Rigby2D's queue of blended motions (state.rs).

object PuppetPlay {
    /** How long a queue blends one move into the next, and a switch from one move to another. */
    const val BLEND_MILLIS = 300

    /** Play a move this many times to mean "until stopped". */
    const val FOREVER = 0

    /** How far "A lot" overshoots: the classic back-ease constant, about 10% past the next pose. */
    private const val OVERSHOOT = 1.70158f

    /** How much of the next frame shows [t] (0..1) of the way through a frame's time, for [smooth]. Above 1 overshoots. */
    fun ease(smooth: Smooth, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (smooth) {
            Smooth.OFF -> 0f
            Smooth.LITTLE -> x * x * (3f - 2f * x)
            Smooth.LOT -> {
                val s = x * x * (3f - 2f * x) - 1f
                1f + (OVERSHOOT + 1f) * s * s * s + OVERSHOOT * s * s
            }
        }
    }

    /** Where [turn] lies along [limit]'s allowed range, 0 at its start (brought inside first). */
    private fun along(limit: Limit, turn: Float): Float {
        val span = limit.to - limit.from
        val d = PuppetMath.wrap360(limit.clamp(turn) - limit.from)
        return when {
            d <= span -> d
            d > 180f + span / 2f -> 0f
            else -> span
        }
    }

    /**
     * [amount] of the way from pose [a] to pose [b] on [puppet] (above 1 overshoots): each bone's
     * turn against its parent glides through what its limit allows (unlimited ones the short way
     * round), and stays within it; the shift's move, size and squash in a straight line and its
     * turn the short way; the flip and the face change halfway. Every bone is named in the pose
     * returned.
     */
    fun blend(puppet: Puppet, a: Pose, b: Pose, amount: Float): Pose {
        val rig = Rig(puppet)
        val ta = PuppetSolve.turnsOf(rig, PuppetSolve.worlds(rig, a))
        val tb = PuppetSolve.turnsOf(rig, PuppetSolve.worlds(rig, b))
        val t = LinkedHashMap<String, Float>()
        for (bone in rig.order) {
            val x = ta.getValue(bone.name)
            val y = tb.getValue(bone.name)
            val limit = bone.limit.takeIf { rig.parent[bone.name] != null }
            t[bone.name] = if (limit == null) {
                PuppetMath.normalize(PuppetMath.lerpAngle(x, y, amount))
            } else {
                val ux = along(limit, x)
                val uy = along(limit, y)
                limit.from + (ux + (uy - ux) * amount).coerceIn(0f, limit.to - limit.from)
            }
        }
        val sa = a.shift
        val sb = b.shift
        val shift = PoseShift(
            x = sa.x + (sb.x - sa.x) * amount,
            y = sa.y + (sb.y - sa.y) * amount,
            size = (sa.size + (sb.size - sa.size) * amount).coerceAtLeast(0.01f),
            turn = PuppetMath.lerpAngle(sa.turn, sb.turn, amount),
            flipped = if (amount < 0.5f) sa.flipped else sb.flipped,
            stretch = (sa.stretch + (sb.stretch - sa.stretch) * amount).coerceAtLeast(0.05f),
        )
        val base = Pose(shift = shift, face = if (amount < 0.5f) a.face else b.face)
        return PuppetSolve.poseFrom(rig, PuppetSolve.worldsFromTurns(rig, t), base)
    }

    /** Switching moves while playing: [elapsed] ms after the switch, from the pose showing then ([from]) into the new move's pose ([to]). */
    fun crossfade(puppet: Puppet, from: Pose, to: Pose, elapsed: Float, blendMillis: Int = BLEND_MILLIS): Pose {
        if (blendMillis <= 0 || elapsed >= blendMillis) return to
        return blend(puppet, from, to, PuppetMath.smoothstep(0f, 1f, elapsed / blendMillis))
    }

    // ---- a move ----

    /**
     * The frames one round of [move] visits, in order (indexes into its frames): Loop and once go
     * 0, 1, 2; Ping-Pong goes there and back without repeating the ends, 0, 1, 2, 1 (then 0 again).
     */
    fun visits(move: Move): List<Int> {
        val n = move.frames.size
        if (n == 0) return emptyList()
        if (move.end != SmoothEnd.PING_PONG || n < 3) return (0 until n).toList()
        return (0 until n).toList() + (n - 2 downTo 1).toList()
    }

    /** How long one round of [move] takes (ms). */
    fun roundLength(move: Move): Int = visits(move).sumOf { move.frames[it].length }

    /** How long [move] played [times] times takes (ms); [FOREVER] has no end (Int.MAX_VALUE). */
    fun length(move: Move, times: Int = 1): Int {
        if (times <= FOREVER) return Int.MAX_VALUE
        val round = roundLength(move).toLong() * times
        return round.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** The pose [move] ends on, on [puppet]: once, its last frame; Loop and Ping-Pong come back to the first. As drawn if it has no frames. */
    fun endPose(puppet: Puppet, move: Move): Pose {
        val f = move.frames
        if (f.isEmpty()) return PuppetSolve.drawnPose(puppet)
        val last = if (move.end == SmoothEnd.ONCE) f.last() else f.first()
        return blend(puppet, last.pose, last.pose, 0f)
    }

    /** The pose of [move] on [puppet] [atMillis] after it starts, played [times] times ([FOREVER]: round and round). After the end, [endPose]. */
    fun poseAt(puppet: Puppet, move: Move, atMillis: Float, times: Int = 1): Pose {
        val order = visits(move)
        val round = roundLength(move)
        if (order.isEmpty() || round <= 0) return PuppetSolve.drawnPose(puppet)
        val t = if (atMillis.isFinite()) atMillis.coerceAtLeast(0f) else 0f
        val forever = times <= FOREVER
        if (!forever && t >= round.toFloat() * times) return endPose(puppet, move)
        val lap = floor(t / round).toInt()
        var local = t - lap.toFloat() * round
        if (local >= round) local = round - 0.001f
        var start = 0f
        var k = 0
        while (k < order.size - 1 && local >= start + move.frames[order[k]].length) {
            start += move.frames[order[k]].length
            k++
        }
        val frame = move.frames[order[k]]
        val lastVisit = k == order.size - 1
        val moreLaps = forever || lap < times - 1
        val next: Int? = when {
            !lastVisit -> order[k + 1]
            move.end != SmoothEnd.ONCE || moreLaps -> order[0]
            else -> null
        }
        if (next != null && move.curve && move.smooth == Smooth.LITTLE) { // A3: one flowing curve through the frames
            return PuppetGlide.through(puppet, move, order, k, lap, moreLaps, (local - start) / frame.length)
        }
        val amount = if (next == null) 0f else ease(move.smooth, (local - start) / frame.length)
        val to = next?.let { move.frames[it].pose } ?: frame.pose
        return blend(puppet, frame.pose, to, amount)
    }

    /**
     * [move] on [puppet] played [times] times as pictures [fps] a second, each the pose at its
     * moment (picture i at i / fps seconds). A looping or Ping-Pong move leaves out the moment it
     * ends (it is its first picture again, so the video can loop); a move played once ends on its
     * last pose.
     */
    fun pictures(puppet: Puppet, move: Move, fps: Int, times: Int = 1): List<Pose> {
        val n = times.coerceAtLeast(1)
        val total = length(move, n).toFloat()
        return sample(total, fps, move.end == SmoothEnd.ONCE) { poseAt(puppet, move, it, n) }
    }

    internal fun sample(total: Float, fps: Int, withEnd: Boolean, at: (Float) -> Pose): List<Pose> {
        val step = 1000f / fps.coerceAtLeast(1)
        val count = ceil(total / step - 1e-3f).toInt().coerceAtLeast(1)
        val out = ArrayList<Pose>(count + 1)
        for (i in 0 until count) out += at(i * step)
        if (withEnd) out += at(total)
        return out
    }
}

/** A motion card made ready to play: [move] [times] times. */
data class QueuedMove(val move: Move, val times: Int = 1)

/**
 * A row of motion cards played on [puppet] one after another (this move twice, then that one).
 * Each move starts from its own first frame, blending in from where the one before ended over
 * [blendMillis] (or the whole card, if it is shorter); the blends take no extra time. If it
 * [loops] (a movie that loops), after the last card it starts again, the first card blending in
 * from where the last ended; it is then never over.
 */
class MoveQueue(val puppet: Puppet, cards: List<QueuedMove>, val blendMillis: Int = PuppetPlay.BLEND_MILLIS, val loops: Boolean = false) {
    /** The cards that play (a move with no frames never does). */
    val cards: List<QueuedMove> = cards.filter { it.move.frames.isNotEmpty() }.map { it.copy(times = it.times.coerceAtLeast(1)) }

    private val starts: IntArray
    private val lengths: IntArray

    /** How long the whole row takes once (ms). */
    val length: Int

    init {
        lengths = IntArray(this.cards.size) { PuppetPlay.length(this.cards[it].move, this.cards[it].times) }
        starts = IntArray(this.cards.size)
        var s = 0L
        for (k in this.cards.indices) {
            starts[k] = s.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            s += lengths[k]
        }
        length = s.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** When card [index] starts (ms, in the first round). */
    fun startOf(index: Int): Int = starts[index]

    /** Whether the row has finished [atMillis] after it started (never, if it loops and has cards). */
    fun isOver(atMillis: Float): Boolean = if (loops && length > 0) false else atMillis >= length

    /** Where in a round [atMillis] is, and which round. */
    private fun inRound(atMillis: Float): Pair<Float, Int> {
        val t = if (atMillis.isFinite()) atMillis.coerceAtLeast(0f) else 0f
        if (!loops || length <= 0) return t to 0
        val lap = floor(t / length).toInt()
        return (t - lap.toFloat() * length).coerceIn(0f, length - 0.001f) to lap
    }

    /** Which card plays [atMillis] after the start, or -1 once it is over (or empty). */
    fun cardAt(atMillis: Float): Int {
        if (cards.isEmpty() || isOver(atMillis)) return -1
        val (t, _) = inRound(atMillis)
        var k = 0
        while (k < cards.size - 1 && t >= starts[k + 1]) k++
        return k
    }

    /** The pose [atMillis] after the start; after the end, the last card's end pose; empty, as drawn. */
    fun poseAt(atMillis: Float): Pose {
        if (cards.isEmpty()) return PuppetSolve.drawnPose(puppet)
        val k = cardAt(atMillis)
        if (k < 0) return PuppetPlay.endPose(puppet, cards.last().move)
        val (t, lap) = inRound(atMillis)
        val card = cards[k]
        val local = t - starts[k]
        val pose = PuppetPlay.poseAt(puppet, card.move, local, card.times)
        val blend = minOf(blendMillis, lengths[k])
        if (local >= blend) return pose
        val before = when {
            k > 0 -> cards[k - 1].move
            loops && lap > 0 -> cards.last().move
            else -> return pose
        }
        return PuppetPlay.crossfade(puppet, PuppetPlay.endPose(puppet, before), pose, local, blend)
    }

    /** The row as pictures [fps] a second: ending on its last pose, or (if it loops) leaving out the end, which is its start again. */
    fun pictures(fps: Int): List<Pose> = if (cards.isEmpty()) emptyList() else PuppetPlay.sample(length.toFloat(), fps, !loops) { poseAt(it) }
}
