package io.github.drtomasito.doodleden

import androidx.compose.ui.graphics.ImageBitmap
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.BrushInfo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// Polish round 3 (bug B11): the "More" tray's brushes shown as real strokes. They are ProCraft's
// own brush library's sample strokes (CanvasViewModel.loadPreview: CanvasSession.brushPreview, a
// stroke drawn by the brush, white on clear, drawn off the main thread a few at a time and kept by
// the engine, on disk too, and by the view model while the drawing is open), so the tray and the
// full app's library show the same and none is drawn twice.

/** The tray's brushes' stroke pictures, for the brushes [placed] in the library. */
internal class KidBrushLooks(private val vm: CanvasViewModel, private val placed: () -> List<Pair<KidBrush, BrushInfo?>>) {
    /** [brush]'s stroke picture (white on clear), or none until it is made. */
    fun picture(brush: KidBrush): ImageBitmap? {
        val info = placed().firstOrNull { it.first.id == brush.id }?.second ?: return null
        return vm.previews[key(info)]
    }

    /** Makes the strokes of [brushes] not made yet, off the main thread (the view model draws a few at a time). */
    suspend fun load(brushes: List<KidBrush>) = coroutineScope {
        val wanted = brushes.map { it.id }.toSet()
        for ((_, info) in placed().filter { it.first.id in wanted }) {
            if (info != null) launch { runCatching { vm.loadPreview(info) } }
        }
    }

    // (as the view model keys them)
    private fun key(b: BrushInfo) = "${b.set}-${b.index}"
}
