package io.github.drtomasito.doodleden

import android.content.Context
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel

// Polish round 2 (B18): ProCraft's safe mode. When the app last ended while in front with plugins
// running (a crash, or the system closing it), ProCraft holds every plugin back on the next start
// until someone answers "Start with plugins off?". The full app asks that in its own panels; the
// kid screens never show it, so the plugins the kid app relies on (Tweening for In-between, and
// Colour tools for the fill's gap closing) stayed off for that whole run. Here the question is
// answered "keep them on" by itself, unless it has been asked on several starts in a row (a
// plugin may then be what closes the app): it is left unanswered then, as before, so the plugins
// stay off for that run only. Nothing is ever switched off for good.

internal object SafeStart {
    /** The starts in a row the question may be answered "keep them on" by itself. */
    const val MOST_IN_A_ROW = 2

    /** Whether the [inARow]th start in a row that asks (1 for the first) keeps the plugins on. */
    fun keepOn(inARow: Int): Boolean = inARow in 1..MOST_IN_A_ROW

    /** On each start: the safe mode question, if ProCraft asks it, answered (see above). */
    fun answer(context: Context, vm: CanvasViewModel) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (vm.safeModeOffer == null) {
            if (prefs.getInt(IN_A_ROW, 0) != 0) prefs.edit().putInt(IN_A_ROW, 0).apply()
            return
        }
        val n = prefs.getInt(IN_A_ROW, 0) + 1
        // (written at once: this start may end the same way)
        prefs.edit().putInt(IN_A_ROW, n).commit()
        if (keepOn(n)) {
            AppLog.i(TAG, "the last run ended in front: plugins kept on ($n in a row)")
            vm.answerSafeMode(false)
        } else {
            AppLog.i(TAG, "the last $n runs ended in front: plugins left off for this run")
        }
    }

    private const val TAG = "KidSafeStart"
    private const val PREFS = "kid"
    private const val IN_A_ROW = "safe_mode_in_a_row"
}
