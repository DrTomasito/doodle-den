package io.github.drtomasito.doodleden

/**
 * Polish round 1: which brushes have their width settled, so a brush starts at its own width
 * ([KidBrushes.START_SHARES]) once and his own size wins from then on. A brush is settled when its
 * starting width is given (the first time it is chosen), or when he moves the size slider while
 * it paints (even before it was ever given one: an older build's brush he had resized). The ids
 * settled are kept by the app ([ids]), so this survives closing it.
 */
class StartSizes(settled: Set<String>) {
    private val done = settled.toMutableSet()

    /** The brushes settled, to keep. */
    val ids: Set<String> get() = done.toSet()

    /** Whether brush [id], just chosen, takes its starting width now. */
    fun wants(id: String): Boolean = id !in done && KidBrushes.startShare(id) != null

    /** Brush [id] settled (its starting width given, or his own size set): true if it wasn't already. */
    fun settle(id: String): Boolean = done.add(id)
}
