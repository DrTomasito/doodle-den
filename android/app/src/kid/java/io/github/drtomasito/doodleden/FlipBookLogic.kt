package io.github.drtomasito.doodleden

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

// The flip book's plain rules, with no engine and no screen: the kid choices and the engine's
// numbers each stands for, the order a saved movie plays its frames in, and the saved files' names.

/** How fast the flip book plays: the engine's frames per second behind each choice. */
enum class FlipSpeed(val label: String, val fps: Int) {
    SLOW("Slow", 6),
    NORMAL("Normal", 12),
    FAST("Fast", 18),
    ;

    companion object {
        /** A new flip book plays at this speed. */
        val START = NORMAL

        /** The choice nearest [fps] (a flip book made elsewhere may play at any speed); Normal on a tie. */
        fun of(fps: Int): FlipSpeed = listOf(NORMAL, SLOW, FAST).minBy { abs(it.fps - fps) }
    }
}

/** How much of the frames before and after shows faintly while drawing: the engine's onion skin frames behind each choice. */
enum class OnionSkin(val label: String, val frames: Int) {
    OFF("Off", 0),
    LITTLE("A little", 1),
    LOT("A lot", 3),
    ;

    companion object {
        /** A new flip book starts with this. */
        val START = LITTLE

        /** How strongly the onion skins show (0..1), whichever is chosen. */
        const val OPACITY = 0.5f

        /** The choice for [frames] onion skin frames: none is Off, one or two A little, more A lot. */
        fun of(frames: Int): OnionSkin = when {
            frames <= 0 -> OFF
            frames <= 2 -> LITTLE
            else -> LOT
        }
    }
}

object FlipBook {
    /** The holds offered: a frame shows once (1×), twice (2×) or three times (3×); the engine counts the extra times (0, 1, 2). */
    val HOLDS: List<Int> = listOf(0, 1, 2)

    /** A hold's label: the engine's extra times [hold] as how many times the frame shows ("1×", "2×", …). */
    fun holdLabel(hold: Int): String = "${hold.coerceAtLeast(0) + 1}×"

    /** The badge a frame held [hold] extra times shows on the strip; none for a frame shown once. */
    fun holdBadge(hold: Int): String? = if (hold > 0) holdLabel(hold) else null

    /** Each frame's hold (extra times shown), from the engine's timeline places (each frame's index, again for each time it is held). */
    fun holdsOf(frameCount: Int, slots: List<Int>): List<Int> =
        List(frameCount.coerceAtLeast(0)) { i -> (slots.count { it == i } - 1).coerceAtLeast(0) }

    /** A frame card's width to height on the strip: the canvas's, kept between half and twice as wide as tall (2:3 if not known). */
    fun aspect(width: Int, height: Int): Float =
        if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.5f, 2f) else 1.5f

    /** The longest side a saved movie has, at most (smaller drawings keep their size). */
    const val MOVIE_SIDE = 1280

    /** A saved movie's longest side for a [width] × [height] drawing. */
    fun movieSide(width: Int, height: Int): Int = maxOf(width, height).coerceIn(1, MOVIE_SIDE)

    /** [order] played forward then back once, the ends not shown twice: 0 1 2 3 → 0 1 2 3 2 1. */
    fun pingPongOrder(order: List<Int>): List<Int> =
        if (order.size < 3) order else order + order.subList(1, order.size - 1).reversed()

    /**
     * The frames a saved movie (the video and the GIF alike) shows, in order, each for one
     * frame's time: [order] is how they play, a held frame listed once for each time it shows
     * (the engine's play order); there and back once if [pingPong].
     */
    fun movieOrder(order: List<Int>, pingPong: Boolean): List<Int> = if (pingPong) pingPongOrder(order) else order
}

/** The names a saved flip book movie and its folders get. */
object MovieNames {
    /** A movie's file name, by when it was saved: "Flip book 2026-12-24 09.30.05.gif". */
    fun fileName(timeMillis: Long, extension: String, zone: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).apply { timeZone = zone }
        return "Flip book ${format.format(Date(timeMillis))}.$extension"
    }

    /** Where an animated GIF goes: with the pictures. */
    fun gifPath(label: String): String = PhotoNames.relativePath(label)

    /** Where a video goes: the shared Movies folder, in a folder named after the app. */
    fun videoPath(label: String): String = "Movies/${PhotoNames.folderName(label)}"
}
