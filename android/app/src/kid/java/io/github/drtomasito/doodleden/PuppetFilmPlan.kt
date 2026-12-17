package io.github.drtomasito.doodleden

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

// Animation A3: the plain rules of saving a movie of a move (no Android here, so they can be
// tested): how big the video is, how many pictures it has and the moment each one shows, what the
// file is called and what the child is told. PuppetFilm.kt makes the video by these rules.

/**
 * A movie to make: [width] × [height] (even), [fps] pictures a second, [count] pictures over
 * [totalMillis] of the move. A [loops] movie spreads its pictures evenly over whole rounds, leaving
 * out the end (it is the start again); one played once shows it at a steady rate to its end, then
 * holds the last picture.
 */
data class FilmPlan(val width: Int, val height: Int, val fps: Int, val count: Int, val totalMillis: Float, val loops: Boolean, val moveMillis: Float = totalMillis) {
    /** The moment (ms into the move) picture [i] shows. */
    fun timeOf(i: Int): Float =
        if (loops) totalMillis * i / count else minOf(i * 1000f / fps, moveMillis)
}

/** How saving a movie went. */
enum class FilmResult { SAVED, STOPPED, FAILED, NOT_SUPPORTED }

object FilmPlans {
    /** Pictures a second in a saved movie. */
    const val FPS = 30

    /** About how long a looping move's movie is (ms): whole rounds of it. */
    const val LOOP_MILLIS = 4000

    /** How long the last picture of a move played once is held at the end (ms). */
    const val HOLD_MILLIS = 600

    /** The longest side of a saved movie (as the flip book's movies, FlipBook.MOVIE_SIDE). */
    const val MOST_SIDE = 1280

    /** The most pictures a movie has (a minute). */
    const val MOST_PICTURES = FPS * 60

    /** [width] × [height] made no longer than [mostSide] on its long side, the same shape, both sides even and at least 2. */
    fun size(width: Int, height: Int, mostSide: Int = MOST_SIDE): Pair<Int, Int> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val k = minOf(1f, mostSide / maxOf(w, h).toFloat())
        fun even(v: Float) = ((v.toInt() / 2) * 2).coerceAtLeast(2)
        return even(w * k) to even(h * k)
    }

    /** The movie of [move] on a [width] × [height] stage: a looping move a few rounds (about [LOOP_MILLIS]), one played once to its end and held. */
    fun forMove(move: Move, width: Int, height: Int, fps: Int = FPS): FilmPlan =
        forLength(PuppetPlay.roundLength(move), move.end != SmoothEnd.ONCE, width, height, fps)

    /**
     * A movie of something [roundMillis] long (a move's round, or a row of motion cards): if it
     * [loops], whole rounds making about [LOOP_MILLIS]; else once, and the last picture held.
     */
    fun forLength(roundMillis: Int, loops: Boolean, width: Int, height: Int, fps: Int = FPS): FilmPlan {
        val (w, h) = size(width, height)
        val rate = fps.coerceIn(1, 120)
        val round = roundMillis.coerceAtLeast(1).toFloat()
        return if (loops) {
            val rounds = Math.round(LOOP_MILLIS / round).coerceAtLeast(1)
            val total = round * rounds
            val count = Math.round(total * rate / 1000f).coerceIn(1, MOST_PICTURES)
            FilmPlan(w, h, rate, count, total, true)
        } else {
            val total = round + HOLD_MILLIS
            val count = (ceil(total * rate / 1000f - 1e-3f).toInt() + 1).coerceIn(1, MOST_PICTURES)
            FilmPlan(w, h, rate, count, total, false, round)
        }
    }

    /** A saved movie's file name: "[title] 2026-12-24 09.30.05.mp4" (the move's name and when). */
    fun fileName(timeMillis: Long, title: String, zone: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).apply { timeZone = zone }
        val name = title.map { if (it.isLetterOrDigit() || it == ' ' || it == '-') it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ")
        return "${name.ifEmpty { "Movie" }} ${format.format(Date(timeMillis))}.mp4"
    }

    /** What the child is told when saving is over (nothing when he stopped it), as the flip book says it. */
    fun message(result: FilmResult): String? = when (result) {
        FilmResult.SAVED -> "Saved to Photos!"
        FilmResult.STOPPED -> null
        FilmResult.FAILED -> "Oops, that didn't save. Try again."
        FilmResult.NOT_SUPPORTED -> "Saving to Photos doesn't work on this tablet."
    }
}
