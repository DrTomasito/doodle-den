package io.github.drtomasito.doodleden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaFormat
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.VideoWriter
import io.github.artcraftandroid.procraft.core.AnimationPlayback
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.GifMix
import java.io.File
import java.nio.ByteBuffer
import java.util.TimeZone
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// M10: Smooth, a cross-fade while the flip book plays (and in its saved video). ProCraft plays the
// flip book as always (its frame on the canvas on the beat, the strip following it); with Smooth
// on, each drawing's picture is read once before playing starts, and while it plays the picture
// shown is drawn over the canvas, the drawing blended into the next one for the last part of its
// time (the rules: Smooth.kt). The drawings are never changed: no frame, no layer, no undo step.

/** The pictures read for playing smoothly: each played drawing's (as `animationFrame` numbers them), [side] pixels at most. */
private class SmoothPictures(
    val session: CanvasSession,
    val key: Any,
    val side: Int,
    val pictures: List<Bitmap>,
)

/** What plays smoothly: [pictures], the drawing at each place that plays ([order]), those places on the timeline ([places]), the canvas's size. */
internal class SmoothMovie(
    val pictures: List<Bitmap>,
    val order: List<Int>,
    val places: List<Int>,
    val width: Int,
    val height: Int,
)

/**
 * The flip book's Smooth setting, kept for each flip book (by its folder, in the app's own
 * settings: ProCraft's animation settings have no room for it), and playing with it.
 */
class KidSmooth(private val vm: CanvasViewModel, context: Context) {
    private val app: Context = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope get() = vm.viewModelScope

    /** Counted up as a setting is changed, so [level] is read again. */
    private var changes by mutableIntStateOf(0)

    /** The open flip book's Smooth (Off for one never set). */
    val level: Smooth
        get() {
            changes
            val folder = vm.artworkFolder()?.name ?: return Smooth.START
            return Smooth.of(prefs.getString(folder, null))
        }

    /** Smooth changed to [to]; playing (or about to) starts again with it. */
    fun change(to: Smooth) {
        val folder = vm.artworkFolder()?.name ?: return
        if (to == level) return
        val was = vm.playingFrame != null || preparing
        stop()
        prefs.edit().putString(folder, to.name).apply()
        changes++
        if (was) play { true }
    }

    /** The drawing in [folder] is gone: its setting goes too. */
    fun forget(folder: String) {
        if (prefs.contains(folder)) prefs.edit().remove(folder).apply()
    }

    // ---- playing ----

    /** The pictures are being read before playing starts. */
    var preparing by mutableStateOf(false)
        private set

    private var job: Job? = null
    private var pictures: SmoothPictures? = null
    private var movie by mutableStateOf<SmoothMovie?>(null)

    /** Play or Pause: with Smooth on, playing starts once the pictures are read, if [canStart] then. */
    fun toggle(canStart: () -> Boolean) {
        if (vm.playingFrame != null || preparing) stop() else play(canStart)
    }

    /** Playing stops, and so does reading the pictures for it. */
    fun stop() {
        job?.cancel()
        job = null
        preparing = false
        vm.stopPlaying()
    }

    /** The drawing screen closed: the pictures are let go. */
    fun release() {
        job?.cancel()
        job = null
        preparing = false
        movie = null
        pictures = null
    }

    private fun play(canStart: () -> Boolean) {
        // (pictures of the drawings as they were are never shown)
        movie = null
        val smooth = level
        val s = vm.session
        if (smooth == Smooth.OFF || s == null) {
            vm.togglePlaying()
            return
        }
        val count = s.animationFrameCount().toInt()
        val order = s.animationPlayOrder().map { it.toInt() }
        val places = s.animationPlayedPlaces().map { it.toInt() }
        val (w, h) = vm.canvasSize()
        if (count < 2 || order.size != places.size || w <= 0 || h <= 0) {
            // nothing to blend
            vm.togglePlaying()
            return
        }
        val m = s.viewMatrix()
        val scale = if (m.size >= 6) hypot(m[2], m[3]) else 1f
        val side = SmoothPlay.pictureSide(maxOf(w, h), maxOf(w, h) * scale, count)
        // the drawings as they are now: any stroke, undo, layer or setting changes it (the revision alone misses strokes)
        val key = listOf(runCatching { s.edits() }.getOrNull(), runCatching { s.info().revision }.getOrNull(), count, vm.background)
        val kept = pictures?.takeIf { it.session === s && it.key == key && it.pictures.size == count && (it.side >= side || it.side >= maxOf(w, h)) }
        if (kept != null) {
            movie = SmoothMovie(kept.pictures, order, places, w, h)
            vm.togglePlaying()
            return
        }
        pictures = null
        preparing = true
        job = scope.launch {
            val read = withContext(Dispatchers.Default) {
                runCatching { readPictures(s, count, side) }.onFailure { Log.w(TAG, "reading the pictures", it) }.getOrNull()
            }
            job = null
            preparing = false
            if (vm.session !== s) return@launch
            if (read != null) {
                pictures = SmoothPictures(s, key, side, read)
                movie = SmoothMovie(read, order, places, w, h)
            }
            // (pictures that couldn't be read: it plays as without Smooth)
            if (vm.playingFrame == null && canStart()) vm.togglePlaying()
        }
    }

    /** Each played drawing's picture over the paper, [side] pixels at most, made ready to draw. Slow: off the main thread. */
    private suspend fun readPictures(s: CanvasSession, count: Int, side: Int): List<Bitmap>? {
        val out = ArrayList<Bitmap>(count)
        for (i in 0 until count) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val t = s.animationFrame(i.toUInt(), false, side.toUInt()) ?: return null
            val bitmap = io.github.artcraftandroid.procraft.ui.CanvasSpace.tag(Bitmap.createBitmap(t.width.toInt(), t.height.toInt(), Bitmap.Config.ARGB_8888))
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(t.rgba))
            bitmap.prepareToDraw()
            out += bitmap
        }
        return out
    }

    /** What plays smoothly now: only while playing with Smooth on and its pictures read for this drawing. */
    internal val shown: SmoothMovie?
        get() = movie?.takeIf { vm.playingFrame != null && level != Smooth.OFF && pictures?.session === vm.session }

    /** Playing: the timeline's place shown. */
    internal val playingSlot: Int? get() = vm.playingSlot

    internal val fps: Int get() = (vm.animation?.fps?.toInt() ?: FlipSpeed.START.fps).coerceAtLeast(1)

    internal val end: SmoothEnd
        get() = when (vm.animation?.playback) {
            AnimationPlayback.LOOP -> SmoothEnd.LOOP
            AnimationPlayback.PING_PONG -> SmoothEnd.PING_PONG
            else -> SmoothEnd.ONCE
        }

    /** The view (canvas pixels to the screen's) as [a, b, c, d, e, f], or none. */
    internal fun view(): List<Float>? = runCatching { vm.session?.viewMatrix() }.getOrNull()?.takeIf { it.size >= 6 }

    // ---- the saved video ----

    /**
     * The flip book's MP4 video with the in-betweens, into Movies (as KidFlipEngine saves it
     * without them): more pictures a second, so its speed stays the same.
     */
    internal fun saveVideo(dir: File, cw: Int, ch: Int, fps: Int, pingPong: Boolean, now: Long, label: String): Boolean {
        val s = vm.session ?: return false
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val (w, h) = VideoWriter.fit(cw, ch, FlipBook.movieSide(cw, ch), mime) ?: return false
        val order = FlipBook.movieOrder(s.animationPlayOrder().map { it.toInt() }, pingPong)
        if (order.isEmpty()) return false
        val inbetweens = SmoothPlay.videoInbetweens(fps, level)
        val mixes = SmoothPlay.movie(order, inbetweens, wraps = end != SmoothEnd.ONCE)
        val file = File(dir, "flip-${System.nanoTime()}.mp4")
        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(frame)
        val box = Rect(0, 0, w, h)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val blend = Paint(Paint.FILTER_BITMAP_FLAG)
        // the last few drawings read, kept (each blends into the next, which then shows alone)
        val read = LinkedHashMap<Int, Bitmap>()
        fun picture(i: Int): Bitmap? {
            read[i]?.let { return it }
            val p = vm.animationFrame(i, maxOf(w, h), false) ?: return null
            read[i] = p
            if (read.size > KEPT_FOR_VIDEO) read.remove(read.keys.first())?.recycle()
            return p
        }
        var last: SmoothMix? = null
        val pixels = IntArray(w * h)
        try {
            val ok = VideoWriter.write(file, w, h, fps.toFloat() * (inbetweens + 1), mixes.size, mime) { i, out ->
                val mix = mixes[i]
                if (mix != last) {
                    val a = picture(mix.from) ?: return@write false
                    frame.eraseColor(android.graphics.Color.WHITE)
                    canvas.drawBitmap(a, null, box, paint)
                    if (!mix.plain) {
                        val b = picture(mix.to) ?: return@write false
                        blend.alpha = (mix.amount * 255f).roundToInt().coerceIn(0, 255)
                        canvas.drawBitmap(b, null, box, blend)
                    }
                    frame.getPixels(pixels, 0, w, 0, 0, w, h)
                    last = mix
                }
                System.arraycopy(pixels, 0, out, 0, w * h)
                true
            }
            if (!ok || !file.isFile || file.length() == 0L) return false
            return KidPhotos.insertMedia(app, file, MovieNames.fileName(now, "mp4", TimeZone.getDefault()), "video/mp4", MovieNames.videoPath(label), now, video = true) != null
        } finally {
            read.values.forEach { it.recycle() }
            frame.recycle()
            file.delete()
        }
    }

    /**
     * P4 (bug B36): the flip book's animated GIF with the in-betweens, into the pictures (as
     * KidFlipEngine saves it without them): the engine draws each drawing and blends the pictures
     * between them as [saveVideo] does, at most [SmoothPlay.GIF_MOST_FPS] pictures a second and
     * [SmoothPlay.GIF_SIDE] pixels a side, so the file stays a sensible size.
     */
    internal fun saveGif(dir: File, cw: Int, ch: Int, fps: Int, pingPong: Boolean, now: Long, label: String): Boolean {
        val s = vm.session ?: return false
        val order = FlipBook.movieOrder(s.animationPlayOrder().map { it.toInt() }, pingPong)
        if (order.isEmpty()) return false
        val inbetweens = SmoothPlay.gifInbetweens(fps, level)
        val mixes = SmoothPlay.movie(order, inbetweens, wraps = end != SmoothEnd.ONCE)
        val side = minOf(FlipBook.movieSide(cw, ch), SmoothPlay.GIF_SIDE)
        val file = File(dir, "flip-${System.nanoTime()}.gif")
        try {
            s.exportGifMixed(file.path, side.toUInt(), fps.toFloat() * (inbetweens + 1), true, mixes.map { GifMix(it.from.toUInt(), it.to.toUInt(), it.amount) })
            if (!file.isFile || file.length() == 0L) return false
            return KidPhotos.insertMedia(app, file, MovieNames.fileName(now, "gif", TimeZone.getDefault()), "image/gif", MovieNames.gifPath(label), now, video = false) != null
        } finally {
            file.delete()
        }
    }

    companion object {
        private const val TAG = "KidSmooth"
        private const val PREFS = "kid-smooth"
        private const val KEPT_FOR_VIDEO = 3
    }
}

/** Where the drawing playing smoothly is: its place, going which way, since when. */
private class Beat {
    var at = -1
    var step = 1
    var since = 0L
}

/**
 * Over the canvas (under the bars), from the drawing screen's opening to its closing: while the
 * pictures are read, a touch stops it (and paints nothing) and "Getting ready…" shows if it takes
 * a moment; while playing smoothly, the picture shown.
 */
@Composable
internal fun KidSmoothLayer(smooth: KidSmooth) {
    DisposableEffect(smooth) { onDispose { smooth.release() } }
    if (smooth.preparing) {
        GettingReady(onTouch = smooth::stop)
        return
    }
    val movie = smooth.shown ?: return
    SmoothPlayer(movie, smooth)
}

@Composable
private fun GettingReady(onTouch: () -> Unit) {
    val touched by rememberUpdatedState(onTouch)
    var said by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(READY_SAID_AFTER_MS)
        said = true
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                touched()
            }
        },
    ) {
        if (said) KidBusy("Getting ready…")
    }
}

/** A short read isn't worth saying. */
private const val READY_SAID_AFTER_MS = 300L

/** The picture shown while playing smoothly, drawn where the canvas is, on every frame of the screen. */
@Composable
private fun SmoothPlayer(movie: SmoothMovie, smooth: KidSmooth) {
    // (the frame clock counts on System.nanoTime's clock: started on it, the first beat starts on time)
    var clock by remember { mutableLongStateOf(System.nanoTime()) }
    var view by remember { mutableStateOf(smooth.view()) }
    LaunchedEffect(movie) {
        while (true) {
            withFrameNanos { now ->
                clock = now
                // (the view only moves if the bars come or go; a touch stops playing)
                smooth.view()?.let { if (it != view) view = it }
            }
        }
    }
    val beat = remember(movie) { Beat() }
    val matrix = remember { android.graphics.Matrix() }
    val values = remember { FloatArray(9) }
    val dst = remember(movie) { RectF(0f, 0f, movie.width.toFloat(), movie.height.toFloat()) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val blend = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.fillMaxSize()) {
        val now = clock
        val slot = smooth.playingSlot ?: return@Canvas
        val at = movie.places.indexOf(slot)
        if (at < 0) return@Canvas
        val end = smooth.end
        if (at != beat.at) {
            beat.step = SmoothPlay.step(end, beat.at.takeIf { it >= 0 }, at)
            beat.at = at
            beat.since = now
        }
        val fraction = (now - beat.since) / 1e9f * smooth.fps
        val mix = SmoothPlay.mix(movie.order, end, at, beat.step, smooth.level, fraction) ?: return@Canvas
        val a = movie.pictures.getOrNull(mix.from) ?: return@Canvas
        val m = view ?: return@Canvas
        values[0] = m[0]; values[1] = m[2]; values[2] = m[4]
        values[3] = m[1]; values[4] = m[3]; values[5] = m[5]
        values[6] = 0f; values[7] = 0f; values[8] = 1f
        matrix.setValues(values)
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.concat(matrix)
            nc.drawBitmap(a, null, dst, paint)
            if (!mix.plain) {
                movie.pictures.getOrNull(mix.to)?.let { b ->
                    blend.alpha = (mix.amount * 255f).roundToInt().coerceIn(0, 255)
                    nc.drawBitmap(b, null, dst, blend)
                }
            }
            nc.restore()
        }
    }
}

/** Smooth's picture: two drawings with [n] faint ones blended between them. */
internal fun smoothIcon(n: Int): DrawScope.(Color) -> Unit = { ink ->
    val stroke = size.width * 0.075f
    val tall = 0.56f * size.height
    val top = 0.22f * size.height
    val wide = 0.22f * size.width
    fun page(x: Float, alpha: Float, w: Float) {
        drawRoundRect(Color.White.copy(alpha = alpha), Offset(x * size.width, top), Size(w, tall), CornerRadius(0.04f * size.width))
        drawRoundRect(ink.copy(alpha = alpha), Offset(x * size.width, top), Size(w, tall), CornerRadius(0.04f * size.width), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
    }
    page(0.04f, 1f, wide)
    page(0.74f, 1f, wide)
    // the in-betweens: thin, faint pages in the gap
    val gapLeft = 0.04f + 0.22f
    val gap = 0.74f - gapLeft
    for (k in 1..n) {
        val x = gapLeft + gap * k / (n + 1) - 0.035f
        drawRoundRect(ink.copy(alpha = 0.25f + 0.5f * k / (n + 1)), Offset(x * size.width, top + 0.08f * size.height), Size(0.07f * size.width, tall - 0.16f * size.height), CornerRadius(0.03f * size.width))
    }
}
