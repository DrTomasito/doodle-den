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
 * holds the last picture. The move is drawn on a [stageWidth] × [stageHeight] stage, scaled down
 * into the video ([fitTo]). A movie longer than [FilmPlans.MOST_PICTURES] is [cut] there: never
 * sped up.
 */
data class FilmPlan(
    val width: Int,
    val height: Int,
    val fps: Int,
    val count: Int,
    val totalMillis: Float,
    val loops: Boolean,
    val moveMillis: Float = totalMillis,
    val stageWidth: Int = width,
    val stageHeight: Int = height,
    val cut: Boolean = false,
) {
    /** The moment (ms into the move) picture [i] shows. */
    fun timeOf(i: Int): Float =
        if (loops) totalMillis * i / count else minOf(i * 1000f / fps, moveMillis)

    /** How the stage goes into a video [videoWidth] × [videoHeight] (the size the encoder took). */
    fun fitTo(videoWidth: Int, videoHeight: Int): FilmFit = FilmPlans.fit(stageWidth, stageHeight, videoWidth, videoHeight)
}

/** The stage drawn into the video: scaled by [scale] (the same across and down), then moved [dx], [dy] (video pixels). */
data class FilmFit(val scale: Float, val dx: Float, val dy: Float)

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
        val sw = width.coerceAtLeast(1)
        val sh = height.coerceAtLeast(1)
        val rate = fps.coerceIn(1, 120)
        val step = 1000f / rate
        val round = roundMillis.coerceAtLeast(1).toFloat()
        return if (loops) {
            val rounds = Math.round(LOOP_MILLIS / round).coerceAtLeast(1)
            val total = round * rounds
            val count = Math.round(total * rate / 1000f).coerceAtLeast(1)
            if (count <= MOST_PICTURES) {
                FilmPlan(w, h, rate, count, total, true, stageWidth = sw, stageHeight = sh)
            } else {
                // too long: the first minute at the steady rate (the pictures [timeOf] spreads over it)
                FilmPlan(w, h, rate, MOST_PICTURES, MOST_PICTURES * step, true, stageWidth = sw, stageHeight = sh, cut = true)
            }
        } else {
            val total = round + HOLD_MILLIS
            val count = ceil(total * rate / 1000f - 1e-3f).toInt() + 1
            if (count <= MOST_PICTURES) {
                FilmPlan(w, h, rate, count, total, false, round, sw, sh)
            } else {
                // too long: a steady rate to the cap, holding the end for as long as fits (cut if the move does not)
                val shown = (MOST_PICTURES - 1) * step
                FilmPlan(w, h, rate, MOST_PICTURES, shown, false, minOf(round, shown), sw, sh, cut = round > shown + 1e-3f)
            }
        }
    }

    /**
     * How a [stageWidth] × [stageHeight] stage goes into a [videoWidth] × [videoHeight] video:
     * all of it, the same shape, as big as fits, in the middle.
     */
    fun fit(stageWidth: Int, stageHeight: Int, videoWidth: Int, videoHeight: Int): FilmFit {
        val sw = stageWidth.coerceAtLeast(1).toFloat()
        val sh = stageHeight.coerceAtLeast(1).toFloat()
        val vw = videoWidth.coerceAtLeast(1).toFloat()
        val vh = videoHeight.coerceAtLeast(1).toFloat()
        val k = minOf(vw / sw, vh / sh)
        return FilmFit(k, (vw - sw * k) / 2f, (vh - sh * k) / 2f)
    }

    /** How far saving is, 0..1, from [progress] as told (anything not a number counts as not started). */
    fun done(progress: Float): Float = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)

    /** How far saving is as a whole percent, 0..100 (never fails, whatever [progress] is). */
    fun percent(progress: Float): Int = Math.round(done(progress) * 100f)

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
