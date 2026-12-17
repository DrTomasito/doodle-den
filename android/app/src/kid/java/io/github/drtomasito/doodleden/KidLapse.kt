package io.github.drtomasito.doodleden

import androidx.compose.runtime.snapshotFlow
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.TimeLapse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File

// Polish round 3 (bug B38): ProCraft records a time-lapse of every drawing on its own, a picture
// of the canvas after each stroke. The kid screens never show it. In a drawing with a private
// layer (a coloring picture's Sketch is one), each such picture costs the engine two whole
// composites of the canvas on the GPU (its cached pictures of the layers thrown away and made again
// both times: crates/gpu canvas.rs start_composite_thumbnail_without), once for every stroke. On
// the emulator's software graphics that held the canvas for seconds after each stroke and froze
// the app; on a weak tablet it is time taken from the strokes. So recording is turned off for a
// drawing with a private layer (kept with the drawing, as ProCraft's own switch keeps it).

/** When the open drawing's time-lapse recording is turned off. */
internal object LapseRule {
    /** Recording is turned off: the drawing has a private layer (its [privateLayers] true) and it still records. */
    fun turnOff(privateLayers: List<Boolean>, recording: Boolean): Boolean = recording && privateLayers.any { it }
}

/** Turns the open drawing's time-lapse off when [LapseRule] says so ([watch] while a drawing shows). */
internal class KidLapse(private val vm: CanvasViewModel) {
    /** Follows the open drawing's layers, until cancelled (the drawing screen left). */
    suspend fun watch() {
        snapshotFlow { vm.artworkFolder() to vm.layers.any { it.private } }
            .distinctUntilChanged()
            .collect { (dir, hasPrivate) -> if (dir != null && hasPrivate) withContext(Dispatchers.IO) { offFor(dir) } }
    }

    private fun offFor(dir: File) {
        runCatching {
            val lapse = TimeLapse(dir)
            if (LapseRule.turnOff(listOf(true), lapse.recording)) {
                lapse.recording = false
                AppLog.i(TAG, "time-lapse recording off for a drawing with a private layer (each frame would composite the canvas twice)")
            }
        }.onFailure { AppLog.w(TAG, "the time-lapse couldn't be turned off", it) }
    }

    private companion object {
        const val TAG = "kid-lapse"
    }
}
