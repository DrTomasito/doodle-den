package io.github.drtomasito.doodleden

import kotlin.math.floor
import kotlin.math.sqrt

// M10: the flip book's Smooth setting, its plain rules with no engine and no screen. With Smooth
// on, the flip book plays (and its video saves) with in-between pictures between each pair of
// drawings: each a blend of the two (a cross-fade). They share the time of the drawing before
// them, so the movie keeps its speed; a held drawing holds, and blends only into the next drawing.
// The drawings themselves are never changed and nothing is added to the strip.

/** How smooth the flip book plays: how many in-between pictures go between two drawings. */
enum class Smooth(val label: String, val inbetweens: Int) {
    OFF("Off", 0),
    LITTLE("A little", 1),
    LOT("A lot", 3),
    ;

    companion object {
        /** A flip book starts with this: it plays exactly as it always did. */
        val START = OFF

        /** The choice saved as [name], or [START] if none (or one not known). */
        fun of(name: String?): Smooth = entries.firstOrNull { it.name == name } ?: START
    }
}

/** What happens at the end of the frames while playing: round again, back the other way, or stop. */
enum class SmoothEnd { LOOP, PING_PONG, ONCE }

/** Where playing is: place [at] of the frames that play, going [step] (+1 forward, -1 back). */
data class PlayPlace(val at: Int, val step: Int)

/**
 * A picture of the smoothed movie: played drawing [from] (as the engine numbers them for
 * `animationFrame`), with [amount] (0..1) of drawing [to] blended over it. [amount] 0 is the
 * drawing itself.
 */
data class SmoothMix(val from: Int, val to: Int, val amount: Float) {
    /** Only the drawing [from], nothing blended in. */
    val plain: Boolean get() = amount <= 0f || from == to
}

object SmoothPlay {
    /**
     * Where playing goes after place [at] of [len] places, going [step]: on, round again (Loop),
     * turned back (Ping-Pong), or none when a single pass ends. The same as the engine's
     * `animation_next_step`, which ProCraft's playing steps by.
     */
    fun next(end: SmoothEnd, len: Int, at: Int, step: Int): PlayPlace? {
        val s = if (step < 0) -1 else 1
        val n = at + s
        if (n in 0 until len) return PlayPlace(n, s)
        return when {
            end == SmoothEnd.LOOP && len > 0 -> PlayPlace(0, s)
            end == SmoothEnd.PING_PONG && len > 1 -> (at - s).takeIf { it in 0 until len }?.let { PlayPlace(it, -s) }
            else -> null
        }
    }

    /**
     * Which way playing goes at place [at], having been at [before] (none: it just started).
     * Looping always goes forward; Ping-Pong goes the way it last moved (forward from the start).
     */
    fun step(end: SmoothEnd, before: Int?, at: Int): Int = when {
        end != SmoothEnd.PING_PONG || before == null || before == at -> 1
        at > before -> 1
        else -> -1
    }

    /**
     * How much of the next drawing shows [fraction] (0..1) of the way through a drawing's time,
     * with [inbetweens] in-betweens sharing that time: the time cut in equal parts, the drawing
     * itself first, then each in-between (1 of 2, then 1 of 4, 2 of 4, 3 of 4 …).
     */
    fun amount(fraction: Float, inbetweens: Int): Float {
        if (inbetweens <= 0) return 0f
        val parts = inbetweens + 1
        val part = floor(fraction.coerceIn(0f, 1f) * parts).toInt().coerceIn(0, inbetweens)
        return part.toFloat() / parts
    }

    /**
     * The picture shown at place [at] (going [step]) of the played drawings [order] (each place's
     * drawing, a held one listed again for each time it shows), [fraction] of the way through the
     * place's time. A held drawing's places before its last show it alone; so does the end of a
     * single pass.
     */
    fun mix(order: List<Int>, end: SmoothEnd, at: Int, step: Int, smooth: Smooth, fraction: Float): SmoothMix? {
        val from = order.getOrNull(at) ?: return null
        if (smooth == Smooth.OFF) return SmoothMix(from, from, 0f)
        val next = next(end, order.size, at, step) ?: return SmoothMix(from, from, 0f)
        val to = order[next.at]
        if (to == from) return SmoothMix(from, from, 0f)
        return SmoothMix(from, to, amount(fraction, smooth.inbetweens))
    }

    /**
     * A saved movie's pictures, each for an equal time: [movie] is its drawings in order (as
     * `FlipBook.movieOrder` gives them, a held one again for each time it shows), each cut into
     * [inbetweens] + 1 pictures blending into the next drawing; the last into the first when the
     * movie goes round ([wraps]), else held.
     */
    fun movie(movie: List<Int>, inbetweens: Int, wraps: Boolean): List<SmoothMix> {
        val parts = inbetweens.coerceAtLeast(0) + 1
        return movie.indices.flatMap { k ->
            val from = movie[k]
            val to = movie.getOrNull(k + 1) ?: (if (wraps) movie.first() else from)
            List(parts) { j -> if (to == from || j == 0) SmoothMix(from, from, 0f) else SmoothMix(from, to, j.toFloat() / parts) }
        }
    }

    /** The most pictures a second a saved video has: past it, fewer in-betweens (the speed stays the same). */
    const val VIDEO_MOST_FPS = 60

    /** How many in-betweens a saved video at [fps] drawings a second has for [smooth]: as many as fit under [VIDEO_MOST_FPS]. */
    fun videoInbetweens(fps: Int, smooth: Smooth): Int {
        val fit = VIDEO_MOST_FPS / fps.coerceAtLeast(1) - 1
        return smooth.inbetweens.coerceAtMost(fit).coerceAtLeast(0)
    }

    /**
     * The most pictures a second a saved GIF has (P4, B36): past it, fewer in-betweens. Lower than
     * the video's, so the GIF stays a sensible size, and every picture shows for 2 hundredths of a
     * second or more (some viewers slow quicker GIFs down).
     */
    const val GIF_MOST_FPS = 36

    /** The longest side of a saved GIF with in-betweens (P4): it has up to 4 times the pictures. */
    const val GIF_SIDE = 960

    /** How many in-betweens a saved GIF at [fps] drawings a second has for [smooth]: as many as fit under [GIF_MOST_FPS]. */
    fun gifInbetweens(fps: Int, smooth: Smooth): Int {
        val fit = GIF_MOST_FPS / fps.coerceAtLeast(1) - 1
        return smooth.inbetweens.coerceAtMost(fit).coerceAtLeast(0)
    }

    /** The most memory (bytes) the pictures read for playing smoothly take: past it they are smaller. */
    const val PICTURES_MOST = 160e6

    /** The smallest a picture read for playing is (its longest side), however many frames. */
    const val SMALLEST_SIDE = 256

    /**
     * The longest side to read [frames] pictures at for playing smoothly: as big as the [canvas]'s
     * longest side shows on screen ([onScreen] pixels), no bigger than the canvas, and small
     * enough that all of them fit in [PICTURES_MOST].
     */
    fun pictureSide(canvas: Int, onScreen: Float, frames: Int): Int {
        val fit = sqrt(PICTURES_MOST / 4.0 / frames.coerceAtLeast(1)).toInt()
        val shown = if (onScreen.isFinite() && onScreen > 0f) kotlin.math.ceil(onScreen).toInt() else canvas
        return minOf(canvas, shown, fit).coerceAtLeast(minOf(SMALLEST_SIDE, canvas)).coerceAtLeast(1)
    }
}
