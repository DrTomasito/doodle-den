package io.github.drtomasito.doodleden

// Polish round 2 (B14): a new drawing, coloring picture or flip book left without anything drawn
// on it is not kept, so tapping "New drawing" five times doesn't leave five blank cards. A scanned
// picture is never one of these (it is made with its lines already in it), nor is a drawing that
// was opened from the gallery.

internal object UntouchedNew {
    /**
     * Whether the drawing being left goes, rather than being kept: it was made new by the kid
     * screens ([startedNew]); nothing was drawn since it opened ([drew]: undo became possible at
     * some point); there is nothing to undo or redo now; and the engine's count of its edits is
     * what it was as it opened ([editsAtOpen], [editsNow]; a stroke counts from the pen's lift,
     * so one lifted just before Home keeps it). Unknown counts keep it.
     */
    fun dropOnLeave(
        startedNew: Boolean,
        drew: Boolean,
        canUndo: Boolean,
        canRedo: Boolean,
        editsAtOpen: ULong?,
        editsNow: ULong?,
    ): Boolean = startedNew && !drew && !canUndo && !canRedo && editsAtOpen != null && editsAtOpen == editsNow
}
