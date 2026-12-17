package io.github.drtomasito.doodleden

import kotlin.math.abs

// Milestone 6, the history strip, as plain logic: which pictures the strip shows, which one is now,
// and how many taps of Undo or Redo reach another. Read from the engine's undo history each time
// (see KidHistory.kt), so nothing here has to guess what happened in between.

/** A step of the engine's undo history: its number (a newer step has a higher one) and its name. */
data class HistoryStep(val made: Long, val name: String?)

/**
 * The engine's undo history as it stands: the steps Undo would take back ([undo], the next one
 * first) and those Redo would bring back ([redo], the next one first); [settled] when no stroke is
 * open and no work is queued, so a picture of the canvas read now is the picture of this place.
 */
data class HistoryTrail(val undo: List<HistoryStep>, val redo: List<HistoryStep>, val settled: Boolean = true)

/**
 * The places a child can go back or forward to, oldest first, each known by a key (the number of
 * the step that made it, [UndoHistory.START] for the start of the history), and the one the drawing
 * is at now ([current]).
 */
data class HistoryStates(val keys: List<Long>, val current: Int) {
    val currentKey: Long get() = keys[current]

    /** How many taps reach place [index]: Redo if more than 0, Undo (as many) if less. */
    fun stepsTo(index: Int): Int = index.coerceIn(0, keys.lastIndex) - current

    companion object {
        /** A drawing with nothing to undo or redo. */
        val EMPTY = HistoryStates(listOf(UndoHistory.START), 0)
    }
}

object UndoHistory {
    /** The key of the start of the history (steps are numbered from 1). */
    const val START = 0L

    /** How many steps each way are read from the engine (it keeps at most 100). */
    const val MOST_STEPS = 100

    /**
     * The places in [trail], one for each tap of Undo or Redo. In a coloring picture ([grouped]),
     * a layer button's step (a layer chosen, the Outline locked or unlocked) and a step of making
     * the picture go with the place before them, as the Undo and Redo buttons take them (see
     * KidColoring.undo): they change nothing in the picture.
     *
     * With as many steps to undo as were read ([most]), older ones may have been left out (or the
     * engine let them go): the oldest place is then known by its first step, not as the start.
     */
    fun states(trail: HistoryTrail, grouped: Boolean, most: Int = MOST_STEPS): HistoryStates {
        val keys = ArrayList<Long>()
        keys += if (trail.undo.size >= most && trail.undo.isNotEmpty()) -trail.undo.last().made else START
        var current = 0
        // oldest first: the steps done, then those that can be redone
        val line = trail.undo.asReversed() + trail.redo
        for ((i, step) in line.withIndex()) {
            if (!goesWithBefore(step, grouped)) keys += step.made
            if (i < trail.undo.size) current = keys.lastIndex
        }
        return HistoryStates(keys, current)
    }

    /** Whether [step] is no place of its own, but part of the one before it. */
    fun goesWithBefore(step: HistoryStep, grouped: Boolean): Boolean =
        grouped && ColoringRules.groupsWithBefore(step.name) // M16: a layer he added is a place of its own
}

/** A picture in the strip: place [index] (key [key]), its [picture] if one was taken, and whether it is [current]. */
data class HistoryCard<P>(val index: Int, val key: Long, val picture: P?, val current: Boolean)

/**
 * The small pictures of the places, by key: at most [most] (the farthest from now let go first,
 * the oldest of two as far), and only of places the history still has.
 */
class HistoryPictures<P : Any>(private val most: Int = MOST_PICTURES) {
    private val pictures = HashMap<Long, P>()

    val size: Int get() = pictures.size

    fun has(key: Long): Boolean = key in pictures

    /** The key of the place now, if its picture is still to be taken. */
    fun wanted(states: HistoryStates): Long? = states.currentKey.takeIf { it !in pictures }

    /** [picture] kept as place [key]'s (if [states] still has it); the farthest let go past the most. */
    fun keep(key: Long, picture: P, states: HistoryStates) {
        if (key !in states.keys) return
        pictures[key] = picture
        prune(states)
    }

    /** The pictures of places [states] no longer has let go, then those past the most, the farthest from now first. */
    fun prune(states: HistoryStates) {
        val place = states.keys.withIndex().associate { (i, k) -> k to i }
        pictures.keys.retainAll(place.keys)
        while (pictures.size > most) {
            // farthest from now; of two as far, the older
            val drop = pictures.keys.maxWith(compareBy<Long> { abs(place.getValue(it) - states.current) }.thenByDescending { place.getValue(it) })
            pictures.remove(drop)
        }
    }

    fun clear() = pictures.clear()

    /** The strip's cards, oldest first: every place with a picture, and the place now (with its picture or not yet). */
    fun cards(states: HistoryStates): List<HistoryCard<P>> = states.keys.mapIndexedNotNull { i, key ->
        val picture = pictures[key]
        if (picture == null && i != states.current) null else HistoryCard(i, key, picture, i == states.current)
    }

    companion object {
        /** About the last twenty steps (each picture some 100 KB). */
        const val MOST_PICTURES = 20
    }
}
