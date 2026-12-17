package io.github.drtomasito.doodleden

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Polish round 5: the grown-ups' settings (behind the gear and the passcode): Toddler Setting,
// drawing with a finger, Landscape only, and which optional buttons the drawing screen shows.
// The rules are plain functions (SettingsRules, PasscodePad) so the tests can check them; the
// settings themselves are kept in the app's own preferences ("kid", as the recent colours are).

/** An optional control of the drawing screen a grown-up can turn off. Home, Undo, Redo, the brushes, the eraser and the colours always stay. */
internal enum class DrawingControl(val label: String, val explain: String) {
    HISTORY("History", "The strip of earlier steps to go back to"),
    STAY_INSIDE("Stay inside", "Keeps strokes between the lines of a drawing"),
    SIZE("Size slider", "How thick the brush paints"),
    MORE_BRUSHES("More brushes", "The tray of special brushes"),
    MORE_COLORS("More colors", "The box with every colour"),
    RECENT_COLORS("Recent colors", "The colours used last"),
    SAVE_PHOTOS("Save to Photos", "A copy still goes to Photos on leaving"),
    HIDE("Hide", "Puts the buttons away to show the whole page"),
    FLIP_BOOK("Flip book", "Turns a drawing into a flip book's frames"), // M15's button
}

/** The settings as they are now (plain values, for the rules and the panel). */
internal data class KidSettingsValues(
    val toddler: Boolean = false,
    val fingerDraws: Boolean = false,
    val landscapeOnly: Boolean = false,
    val hidden: Set<DrawingControl> = emptySet(),
)

internal object SettingsRules {
    /** The home screen's button Toddler Setting keeps (the gallery of drawings stays too). */
    const val NEW_DRAWING = "New drawing"

    /** The drawing screen's controls Toddler Setting puts away, on top of those switched off: all but the size slider. */
    val TODDLER_HIDES: Set<DrawingControl> = setOf(
        DrawingControl.HISTORY,
        DrawingControl.STAY_INSIDE,
        DrawingControl.MORE_BRUSHES,
        DrawingControl.MORE_COLORS,
        DrawingControl.RECENT_COLORS,
        DrawingControl.SAVE_PHOTOS,
        DrawingControl.HIDE,
        DrawingControl.FLIP_BOOK,
    )

    /** Whether the home screen shows its button [label]: all of them, or with Toddler Setting only New drawing. */
    fun homeShows(label: String, toddler: Boolean): Boolean = !toddler || label == NEW_DRAWING

    /** Whether a drawing's card has its "⋯" menu (copy, delete): not with Toddler Setting. */
    fun cardMenu(toddler: Boolean): Boolean = !toddler

    /** Whether the drawing screen shows [control]. */
    fun shows(control: DrawingControl, s: KidSettingsValues): Boolean =
        control !in s.hidden && !(s.toddler && control in TODDLER_HIDES)

    /**
     * A new canvas's size in pixels for a screen [screenWidth] × [screenHeight]: the screen's
     * longer side by its shorter, lying down (wide) when the screen is at least as wide as tall
     * or [landscapeOnly], else standing up (tall). The same pixels either way.
     */
    fun canvasSize(screenWidth: Int, screenHeight: Int, landscapeOnly: Boolean): Pair<Int, Int> {
        val long = maxOf(screenWidth, screenHeight).coerceAtLeast(1)
        val short = minOf(screenWidth, screenHeight).coerceAtLeast(1)
        val wide = landscapeOnly || screenWidth >= screenHeight
        return if (wide) long to short else short to long
    }
}

/**
 * The passcode pad's state: up to [LENGTH] digits typed; the [LENGTH]th one checks them. Right,
 * [right] is true; wrong, the digits clear and [wrong] says "Try again" until the next digit.
 * No lock-out.
 */
internal class PasscodePad(private val code: String = CODE) {
    var typed: String = ""
        private set
    var wrong: Boolean = false
        private set
    var right: Boolean = false
        private set

    fun type(digit: Int) {
        if (right || digit !in 0..9) return
        wrong = false
        typed += digit.toString()
        if (typed.length < LENGTH) return
        if (typed == code) right = true else wrong = true
        if (!right) typed = ""
    }

    fun delete() {
        if (right) return
        wrong = false
        typed = typed.dropLast(1)
    }

    companion object {
        const val CODE = "1111"
        const val LENGTH = 4
    }
}

/**
 * The settings, kept in the app's preferences and Compose state (read by the screens, so a change
 * shows at once). [fingerPaint] turns ProCraft's own "Painting with a finger" switch on or off.
 */
internal class KidSettings(context: Context, private val fingerPaint: (Boolean) -> Unit = {}) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var values by mutableStateOf(read())
        private set

    val toddler: Boolean get() = values.toddler
    val landscapeOnly: Boolean get() = values.landscapeOnly

    /** Whether the drawing screen shows [control] (see [SettingsRules.shows]). */
    fun shows(control: DrawingControl): Boolean = SettingsRules.shows(control, values)

    /** A new canvas's size for a screen [width] × [height] pixels (see [SettingsRules.canvasSize]). */
    fun newCanvas(width: Int, height: Int): Pair<Int, Int> = SettingsRules.canvasSize(width, height, values.landscapeOnly)

    fun setToddler(on: Boolean) = save(values.copy(toddler = on))

    fun setFingerDraws(on: Boolean) {
        save(values.copy(fingerDraws = on))
        applyFinger()
    }

    fun setLandscapeOnly(on: Boolean) = save(values.copy(landscapeOnly = on))

    fun setShown(control: DrawingControl, shown: Boolean) =
        save(values.copy(hidden = if (shown) values.hidden - control else values.hidden + control))

    /** ProCraft's finger switch set as [KidSettingsValues.fingerDraws] says (each start, after the kid defaults). */
    fun applyFinger() {
        runCatching { fingerPaint(values.fingerDraws) }
    }

    private fun read(): KidSettingsValues = KidSettingsValues(
        toddler = prefs.getBoolean(TODDLER, false),
        fingerDraws = prefs.getBoolean(FINGER, false),
        landscapeOnly = prefs.getBoolean(LANDSCAPE, false),
        hidden = prefs.getStringSet(HIDDEN, null).orEmpty().mapNotNull { n -> DrawingControl.entries.firstOrNull { it.name == n } }.toSet(),
    )

    private fun save(v: KidSettingsValues) {
        values = v
        prefs.edit()
            .putBoolean(TODDLER, v.toddler)
            .putBoolean(FINGER, v.fingerDraws)
            .putBoolean(LANDSCAPE, v.landscapeOnly)
            .putStringSet(HIDDEN, v.hidden.map { it.name }.toSet())
            .apply()
    }

    companion object {
        private const val PREFS = "kid"
        private const val TODDLER = "settings_toddler"
        private const val FINGER = "settings_finger_draws"
        private const val LANDSCAPE = "settings_landscape_only"
        private const val HIDDEN = "settings_hidden_controls"
    }
}
