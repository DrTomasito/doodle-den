package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.ThumbnailImage
import io.github.artcraftandroid.procraft.ui.CanvasSpace
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Milestone 6, the history strip, on the engine: small pictures of the last steps of the open
 * drawing, and going back (or forward) to one of them. KidEngine holds one ([KidEngine.history]).
 *
 * How it keeps in step: while the drawing screen shows ([watch]), the engine's undo history is
 * read a few times a second off the main thread (a handful of numbers and names), and the places
 * worked out from it ([UndoHistory.states]). Whatever changed it (a stroke, a fill, Undo, Redo,
 * two fingers tapped, a layer button) the strip shows where the drawing really is.
 *
 * How pictures are taken: once the history has stood still for one read with nothing under way
 * (no stroke open, no work queued), and the place now has no picture yet, the canvas is read at
 * [SIDE] pixels off the main thread, as ProCraft's Reference window reads it after each stroke.
 * If the history moved while it was read (the next stroke), that picture is let go and the next
 * place's is taken instead. Pictures stay in memory only, for this visit to the drawing.
 */
class KidHistory internal constructor(private val vm: CanvasViewModel, private val engine: KidEngine) {
    private val pictures = HistoryPictures<ImageBitmap>()
    private var states = HistoryStates.EMPTY

    /** The strip's pictures, oldest first (the one now marked). */
    var cards by mutableStateOf<List<HistoryCard<ImageBitmap>>>(emptyList())
        private set

    /** The strip has somewhere else to go: at least two pictures. */
    val canOpen: Boolean get() = cards.size >= 2

    /** The History button shows: not in a flip book (its undo also takes back frames). */
    val offered: Boolean get() = !engine.flip.isFlipBook

    /** A coloring picture's layer buttons' steps go with the place before them, as its Undo takes them. */
    private val grouped: Boolean get() = engine.coloring.picture != null

    private val woken = Channel<Unit>(Channel.CONFLATED)

    /** The history is read again soon (an undo or redo was just asked for). */
    fun poke() {
        woken.trySend(Unit)
    }

    /** The open drawing's history followed, and its pictures taken, until the drawing screen goes. */
    suspend fun watch() = coroutineScope {
        forget()
        var capture: Job? = null
        var last: HistoryTrail? = null
        try {
            while (isActive) {
                val s = vm.session
                if (s != null && offered) {
                    val trail = withContext(Dispatchers.Default) { read(s) }
                    if (trail != null && vm.session === s) {
                        // (standing still: read the same twice running)
                        val still = trail == last
                        last = trail
                        follow(trail)
                        val key = pictures.wanted(states)
                        if (key != null && still && trail.settled && capture?.isActive != true) {
                            capture = launch { capture(s, key) }
                        }
                    }
                }
                withTimeoutOrNull(READ_EVERY_MS) { woken.receive() }
            }
        } finally {
            forget()
        }
    }

    /** The places as [trail] has them; pictures of places gone let go. */
    private fun follow(trail: HistoryTrail) {
        states = UndoHistory.states(trail, grouped)
        pictures.prune(states)
        cards = pictures.cards(states)
    }

    private fun forget() {
        pictures.clear()
        states = HistoryStates.EMPTY
        cards = emptyList()
    }

    /** The engine's history now; null before its canvas is there (or if it can't be read). */
    private fun read(s: CanvasSession): HistoryTrail? = runCatching { s.undoTrail(UndoHistory.MOST_STEPS.toUInt()) }
        .onFailure { AppLog.e(TAG, "the undo history couldn't be read", it) }
        .getOrNull()
        ?.let { t ->
            HistoryTrail(
                undo = t.undo.map { HistoryStep(it.made.toLong(), it.name) },
                redo = t.redo.map { HistoryStep(it.made.toLong(), it.name) },
                settled = t.settled,
            )
        }

    private var timed = 0

    /** Place [key]'s picture taken, kept if the history still stands there with nothing under way. */
    private suspend fun capture(s: CanvasSession, key: Long) {
        val started = SystemClock.elapsedRealtime()
        val picture = withContext(Dispatchers.Default) {
            runCatching { s.referenceCanvas(SIDE.toUInt()) }.getOrNull()?.let(::image)
        } ?: return
        val took = SystemClock.elapsedRealtime() - started
        val after = withContext(Dispatchers.Default) { read(s) } ?: return
        if (vm.session !== s) return
        follow(after)
        if (!after.settled || states.currentKey != key) {
            AppLog.i(TAG, "a picture of step $key let go: the drawing moved on while it was taken")
            return
        }
        pictures.keep(key, picture, states)
        cards = pictures.cards(states)
        // (how long a picture takes, for the first few of each visit: in the log, for the tablet's check)
        if (timed++ < TIMED) AppLog.i(TAG, "a picture of step $key took $took ms (${picture.width}×${picture.height})")
    }

    private fun image(t: ThumbnailImage): ImageBitmap {
        val bitmap = CanvasSpace.tag(Bitmap.createBitmap(t.width.toInt(), t.height.toInt(), Bitmap.Config.ARGB_8888))
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(t.rgba))
        return bitmap.asImageBitmap()
    }

    /**
     * The drawing taken to place [index] of the strip: as many taps of Undo (or Redo) as reach it,
     * each as the Undo button takes it (a coloring picture's layer button steps with its stroke).
     */
    fun goTo(index: Int) {
        val s = vm.session ?: return
        // (the history read again here: the strip may be a read behind)
        read(s)?.let(::follow)
        val steps = states.stepsTo(index)
        repeat(abs(steps)) {
            if (steps < 0) engine.undo() else engine.redo()
        }
        poke()
    }

    companion object {
        private const val TAG = "kid-history"

        /** The pictures' longer side, in pixels (about 200 × 130: some 100 KB each). */
        const val SIDE = 200

        /** How often the history is read while nothing wakes it, milliseconds. */
        private const val READ_EVERY_MS = 200L

        private const val TIMED = 5
    }
}
