package io.github.drtomasito.doodleden

// Milestone 15, the flip book everywhere: its plain rules, with no engine and no screen. The Flip
// book button on the drawing screen (New drawing and coloring pictures), and "Make a flip book" on
// a drawing's card at Home. KidFlipFrom.kt applies them to the engine.
//
// The design, so the child never loses a drawing by it:
// - A plain drawing of one layer becomes a flip book where it is: its picture is page 1, nothing
//   else changes. The same button (or Undo) takes it back while it still has only one page.
// - Anything else (a coloring picture, a drawing of more than one layer, such as a scan kept in
//   its colours) is copied: a new flip book whose page 1 is the whole picture as it shows (the
//   Sketch's guide lines left out), asked first. The picture itself stays as it was.
// - "Make a flip book" at Home always copies, the same way.

/** What the Flip book button does when tapped. */
enum class FlipButtonTap {
    /** The drawing becomes a flip book where it is (its picture page 1); the strip shows. */
    TURN_ON,

    /** A flip book of one page becomes a drawing again (nothing drawn is lost). */
    TURN_OFF,

    /** A flip book's strip shown again. */
    SHOW_STRIP,

    /** A flip book's strip put away (it stays a flip book). */
    HIDE_STRIP,

    /** Asked first: a new flip book made from a copy of the picture. */
    ASK_COPY,
}

/** The open drawing as the Flip book button sees it. */
data class FlipButtonState(
    /** It is a flip book (Animation Assist on). */
    val flipBook: Boolean,
    /** How many pages (frames) it has, as a flip book. */
    val pages: Int,
    /** Its strip of pages shows. */
    val stripShown: Boolean,
    /** It can become a flip book where it is: a plain drawing of one layer (see [FlipEverywhere.convertible]). */
    val convertible: Boolean,
)

object FlipEverywhere {
    /** The button's label. */
    const val LABEL = "Flip book"

    /** The card menu's item at Home. */
    const val MENU_LABEL = "Make a flip book"

    /** Asked before a copy is made (from the button in a coloring picture, or a drawing of many layers). */
    const val QUESTION = "Make a flip book from this picture?"

    /** Said under the question: the picture is safe. */
    const val QUESTION_NOTE = "Your picture stays just as it is."

    /** Said as the copy opens. */
    const val MADE = "Your picture is page 1!"

    /** Said when the copy couldn't be made. */
    const val FAILED = "Oops, the flip book didn't work. Try again."

    /**
     * Whether the Flip book button shows on the drawing screen: on drawings, coloring pictures and
     * flip books; not in a comic or a character (they have their own layers and bars).
     */
    fun buttonOffered(comic: Boolean, character: Boolean): Boolean = !comic && !character

    /** Whether the button shows as chosen: a flip book with its strip showing. */
    fun buttonSelected(s: FlipButtonState): Boolean = s.flipBook && s.stripShown

    /** What a tap on the Flip book button does (see [FlipButtonTap]). */
    fun tap(s: FlipButtonState): FlipButtonTap = when {
        s.flipBook && s.pages <= 1 && s.stripShown -> FlipButtonTap.TURN_OFF
        s.flipBook && s.stripShown -> FlipButtonTap.HIDE_STRIP
        s.flipBook -> FlipButtonTap.SHOW_STRIP
        s.convertible -> FlipButtonTap.TURN_ON
        else -> FlipButtonTap.ASK_COPY
    }

    /**
     * Whether a drawing of [layers] (the engine's list) becomes a flip book where it is: exactly
     * one layer, a plain one (no group, no mask, at the top level), showing, and not a coloring
     * picture's reference layer. Each top-level layer would be a page, so a drawing of more is
     * copied instead (its picture flattened into page 1).
     */
    fun convertible(layers: List<LayerFacts>, coloringPicture: Boolean): Boolean {
        if (coloringPicture) return false
        val only = layers.singleOrNull() ?: return false
        return only.plain && only.visible && !only.reference
    }

    /** Whether a card's menu at Home offers "Make a flip book": not on a flip book (Make a copy copies that). */
    fun menuOffered(isFlipBook: Boolean): Boolean = !isFlipBook
}
