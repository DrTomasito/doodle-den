package io.github.drtomasito.doodleden

import android.content.Context
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import androidx.compose.ui.geometry.Offset
import io.github.artcraftandroid.procraft.core.GesturePurpose

/**
 * The kid edition's settings of the pen and the fingers, put in place of the full app's once (a
 * first start): the pen draws and fingers only move the canvas, the pen's button erases while it
 * is held, and the gestures that surprise are off. Two fingers tapped still undo.
 */
object KidDefaults {
    private const val PREFS = "kid"

    /** Raised when the list below changes, so an installed app takes the new settings. */
    private const val APPLIED = "defaults_v1"

    /** Each switch of Gesture controls the kid edition sets, by its page and name, and what to. */
    internal val SWITCHES: List<Triple<GesturePurpose, String, Boolean>> = listOf(
        // fingers never draw: one finger does nothing, two pinch, pan and turn the canvas
        Triple(GesturePurpose.GENERAL, "FINGER_PAINT", false),
        // the pen's side button erases while it is held down
        Triple(GesturePurpose.ERASE, "PEN_DOUBLE_TAP", true),
        // a finger held still picks no colour, and the modify button's ways in are off
        Triple(GesturePurpose.EYEDROPPER, "HOLD", false),
        Triple(GesturePurpose.EYEDROPPER, "TAP_MODIFY", false),
        Triple(GesturePurpose.EYEDROPPER, "MODIFY_TOUCH", false),
        Triple(GesturePurpose.EYEDROPPER, "MODIFY_PEN", false),
        // a stroke paused at its end stays a stroke
        Triple(GesturePurpose.QUICKSHAPE, "DRAW_HOLD", false),
        // four fingers hide nothing, three rubbed clear nothing, three swiped open nothing
        Triple(GesturePurpose.FULL_SCREEN, "FOUR_TAP", false),
        Triple(GesturePurpose.CLEAR_LAYER, "SCRUB", false),
        Triple(GesturePurpose.COPY_PASTE, "THREE_SWIPE", false),
    )

    /**
     * Polish round 1: the pen's pressure as the brushes take it, lifted for a light press (a
     * child presses lightly; watercolour came out pale and splatter faint): a quarter press
     * paints as a half press would. Full press stays full. Points (pressure in, pressure out).
     */
    internal val PRESSURE_CURVE: List<Pair<Float, Float>> = listOf(0f to 0f, 0.25f to 0.5f, 1f to 1f)

    /** Raised when [PRESSURE_CURVE] changes, so an installed app takes the new curve. */
    private const val PRESSURE_APPLIED = "pressure_v1"

    /**
     * The threshold every tap fill uses (ProCraft's own starting one, and the one the Stay inside
     * brush finds its shape with, so a fill and a stroke agree). ProCraft lets a fill's drag slide
     * it and keeps what it was slid to: a child's tap that drags would flood the page with every
     * fill from then on, so here it never changes.
     */
    internal const val FILL_THRESHOLD = 0.5f

    fun applyOnce(context: Context, vm: CanvasViewModel) {
        SafeStart.answer(context, vm) // polish 2 (B18): ProCraft's safe mode question, which the kid screens don't show
        // (each start, not once: it is no saved setting)
        vm.fixedDropThreshold = FILL_THRESHOLD
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(PRESSURE_APPLIED, false)) {
            vm.changeInput(curve = PRESSURE_CURVE.map { (x, y) -> Offset(x, y) })
            prefs.edit().putBoolean(PRESSURE_APPLIED, true).apply()
        }
        if (prefs.getBoolean(APPLIED, false)) return
        for ((purpose, key, on) in SWITCHES) vm.gestures.set(purpose, key, on)
        prefs.edit().putBoolean(APPLIED, true).apply()
    }
}
