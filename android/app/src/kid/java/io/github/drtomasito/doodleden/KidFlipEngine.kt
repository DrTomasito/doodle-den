package io.github.drtomasito.doodleden

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.VideoWriter
import io.github.artcraftandroid.procraft.core.AnimationPlayback
import io.github.artcraftandroid.procraft.core.AnimationSettings
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.LayerType
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which of the flip book's panels is open over the drawing screen. */
enum class FlipSheet { SETTINGS, FRAME, DELETE_FRAME, SAVE }

/**
 * The flip book's doorway to the full app's model: its frames, playing, the settings, and saving
 * it as a movie, all through ProCraft's Animation Assist (each frame a layer of the drawing). A
 * drawing is a flip book while Animation Assist is on, which is saved with it. Its own state (the
 * panel open, a movie being saved) is Compose state, read by the screens.
 */
class KidFlipEngine(private val vm: CanvasViewModel, context: Context) {
    private val app: Context = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope get() = vm.viewModelScope

    /** M10: Smooth, a cross-fade while playing (KidSmooth.kt). */
    val smooth = KidSmooth(vm, context)

    /** M15: a new flip book made from a copy of a picture (KidFlipFrom.kt). */
    val from = KidFlipFrom(vm, this, context)

    /** The open drawing is a flip book (Animation Assist on; Page Assist is something else). */
    val isFlipBook: Boolean get() = vm.animation?.pages == false

    // ---- which drawings are flip books (for the gallery's badge) ----

    private var flipFolders by mutableStateOf(prefs.getStringSet(FLIP_FOLDERS, null)?.toSet() ?: emptySet())

    /** Whether the drawing in [folder] was a flip book when last open. */
    fun isFlipBookFolder(folder: String): Boolean = folder in flipFolders

    private fun keepFolder(folder: String, flip: Boolean) {
        if ((folder in flipFolders) == flip) return
        flipFolders = if (flip) flipFolders + folder else flipFolders - folder
        prefs.edit().putStringSet(FLIP_FOLDERS, flipFolders).apply()
    }

    /** The drawing in [folder] is gone. */
    fun forget(folder: String) {
        keepFolder(folder, false)
        smooth.forget(folder) // M10: its Smooth setting goes too
    }

    // ---- starting, opening and leaving ----

    /** Seen to be a flip book since it opened: an undo that would turn it back into a drawing is put back. */
    private var guarding = false

    /** The panel open, if any. */
    var sheet by mutableStateOf<FlipSheet?>(null)

    /**
     * A new flip book asked for: Animation Assist is turned on once its drawing is open, before the
     * drawing screen shows ([FlipGate] waits for [finishSetup]). Its canvas isn't made yet then, so
     * that is no undo step, and Undo starts greyed (polish round 1).
     */
    var setupPending by mutableStateOf(false)
        private set

    /** A new flip book: [make] makes the new drawing (as New drawing does); it opens with the flip book on. */
    fun startNew(make: () -> Unit) {
        if (vm.opening || vm.session != null) return
        setupPending = true
        make()
        if (!vm.opening && vm.session == null) {
            setupPending = false
            return
        }
        // a drawing that didn't open leaves nothing waiting (for the next one opened)
        scope.launch {
            snapshotFlow { vm.opening }.first { !it }
            if (vm.session == null) setupPending = false
        }
    }

    /** The new flip book's drawing wasn't there yet at [finishSetup]: its frames are made as the drawing screen opens instead. */
    private var setupLate = false

    /** The new flip book's frames and settings (before its canvas is made: see [setupPending]). */
    fun finishSetup() {
        if (!setupPending) return
        setupPending = false
        if (vm.session == null) setupLate = true else turnOn()
    }

    private fun turnOn() {
        if (vm.animation != null) return
        vm.changeAnimationAssist(true)
        vm.changeAnimation { kidStart(it) }
    }

    /** A drawing just opened on the drawing screen (a new flip book's frames made already, see [finishSetup]). */
    fun opened() {
        sheet = null
        guarding = false
        byButton = false // M15
        stripShown = true // M15
        if (setupLate) {
            setupLate = false
            turnOn()
        }
        noticeFlipBook()
    }

    /** What the drawing is now, noted (called as it opens and as Animation Assist changes). */
    fun noticeFlipBook() {
        val folder = vm.artworkFolder()?.name ?: return
        if (isFlipBook) {
            guarding = true
            keepFolder(folder, true)
            // M15: made one by the Flip book button and brought back by Redo, which brings
            // ProCraft's own starting settings: the kid ones again
            if (byButton && vm.animation?.let { engineStart(it) } == true) vm.changeAnimation { kidStart(it) }
        }
    }

    /**
     * Undo took Animation Assist away (the very first step of a new flip book): put back at once,
     * so the flip book stays one. Only for a drawing seen as a flip book since it opened, and
     * (M15) only where that was the very first step: a drawing the Flip book button made a flip
     * book is a drawing again (its gallery badge goes).
     */
    fun keepFlipBook() {
        if (guarding && !byButton && vm.animation == null && vm.canRedo && !vm.canUndo && vm.session != null) {
            vm.redo()
            return
        }
        // M15: a drawing (again): no flip book badge
        if (vm.session != null && vm.animation == null) vm.artworkFolder()?.name?.let { keepFolder(it, false) }
    }

    // ---- M15: the Flip book button ----

    /** The flip book's strip shows (the Flip book button puts it away and shows it again; shown as each drawing opens). */
    var stripShown by mutableStateOf(true)
        private set

    /** Made a flip book, or a drawing again, by the Flip book button since the drawing opened: Undo may take that back. */
    private var byButton = false

    /** The open drawing as the Flip book button sees it. */
    fun buttonState(coloringPicture: Boolean): FlipButtonState = FlipButtonState(
        flipBook = isFlipBook,
        pages = frameCount,
        stripShown = stripShown,
        convertible = FlipEverywhere.convertible(vm.layers.map(::facts), coloringPicture),
    )

    private fun facts(l: LayerInfo) = LayerFacts(
        id = l.id,
        name = l.name,
        visible = l.visible,
        locked = l.locked,
        current = l.current,
        reference = l.reference,
        plain = l.kind == LayerType.PAINT && l.parent == null,
    )

    fun showStrip(on: Boolean) {
        if (!on) {
            sheet = null
            stopPlaying()
        }
        stripShown = on
    }

    /**
     * The drawing (one plain layer) made a flip book where it is: its picture page 1, with a new
     * flip book's settings, the strip showing. One undo step (Animation Assist shown): Undo, or
     * the button again while there is one page, makes it a drawing again.
     */
    fun turnOnHere() {
        if (vm.session == null || vm.animation != null) return
        byButton = true
        stripShown = true
        vm.changeAnimationAssist(true)
        vm.changeAnimation { kidStart(it) }
        noticeFlipBook()
    }

    /** A flip book of one page made a drawing again (one undo step; its picture stays). */
    fun turnOffHere() {
        if (vm.session == null || vm.animation == null || frameCount > 1) return
        byButton = true
        guarding = false
        sheet = null
        vm.changeAnimationAssist(false)
        keepFlipBook()
    }

    /**
     * A new flip book of the picture at [uri] (its one layer page 1), made a flip book before the
     * drawing screen shows ([finishSetup], as a new flip book): whether it is being opened.
     */
    fun startFromPicture(uri: android.net.Uri): Boolean {
        if (vm.opening || vm.session != null) return false
        setupPending = true
        vm.newFromPicture(uri)
        return true
    }

    /** The flip book from a picture didn't open: nothing is left waiting for the next drawing opened. */
    fun cancelSetup() {
        if (vm.session != null) return
        setupPending = false
        setupLate = false
    }

    /** Home was tapped: playing stops; false while a movie is being saved (it can't be left then). */
    fun readyToLeave(): Boolean {
        if (savingMovie) return false
        sheet = null
        vm.stopPlaying()
        return true
    }

    // ---- the frames ----

    /** How many frames (each a layer). */
    val frameCount: Int get() = vm.animationFrames.size

    /** The frame drawn on now (index, bottom first). */
    val currentFrame: Int? get() = vm.currentFrame

    /** Playing: the frame shown. */
    val playingFrame: Int? get() = vm.playingFrame

    val playing: Boolean get() = vm.playingFrame != null

    /** Each frame's hold: how many extra times it shows. */
    val holds: List<Int> get() = FlipBook.holdsOf(vm.animationFrames.size, vm.frameSlots)

    /** Frame [i]'s picture for the strip, once the engine has made it. */
    fun thumbnail(i: Int): ImageBitmap? = vm.animationFrames.getOrNull(i)?.let { vm.frameThumbnails[it] }

    /** The canvas's width to height, for the frames' cards. */
    val aspect: Float get() = vm.canvasSize().let { (w, h) -> FlipBook.aspect(w, h) }

    /** Frame [i] tapped: it becomes the one drawn on; the current one tapped again opens its options. Playing stops. */
    fun tapFrame(i: Int) {
        if (i !in vm.animationFrames.indices) return
        if (playing) {
            vm.stopPlaying()
            goTo(i)
            return
        }
        if (i == vm.currentFrame) {
            openFrameOptions()
            return
        }
        goTo(i)
    }

    private fun goTo(i: Int) {
        if (i == vm.currentFrame && vm.heldPlace == 0) return
        val slot = vm.frameSlots.indexOf(i)
        // (the timeline's tap on another place goes there; on the current place it would open the pro options)
        if (slot >= 0 && slot != vm.currentSlot) vm.tapFrame(slot) else vm.animationFrames.getOrNull(i)?.let { vm.selectLayer(it) }
    }

    fun togglePlaying() {
        sheet = null
        smooth.toggle { sheet == null } // M10: with Smooth on, its pictures are read first
    }

    fun stopPlaying() = smooth.stop() // M10: reading Smooth's pictures stops too

    fun addFrame() {
        sheet = null
        vm.addFrame()
    }

    // ---- the current frame's options ----

    fun openFrameOptions() {
        vm.stopPlaying()
        prepareInbetween()
        sheet = FlipSheet.FRAME
    }

    /** The current frame's hold (extra times shown), read again as it changes. */
    val hold: Int get() = vm.holdVersion.let { vm.frameHold() }

    fun changeHold(hold: Int) {
        vm.changeFrameHold(hold.coerceIn(0, CanvasViewModel.MAX_HOLD))
        // one undo step
        vm.endFrameHold()
    }

    fun duplicateFrame() {
        sheet = null
        vm.duplicateFrame()
    }

    /** The last frame can't go. */
    val canDelete: Boolean get() = vm.animationFrames.size > 1

    fun askDelete() {
        sheet = if (canDelete) FlipSheet.DELETE_FRAME else null
    }

    fun deleteFrame() {
        sheet = null
        if (canDelete) vm.deleteFrame()
    }

    /**
     * In-between can be offered: ProCraft's Tweening plugin (it comes with the app) is on, and the
     * current frame has a next one.
     */
    val canInbetween: Boolean
        get() {
            val f = vm.currentFrame ?: return false
            return vm.tweensOn && vm.heldPlace == 0 && f < vm.animationFrames.size - 1
        }

    fun inbetween() {
        sheet = null
        vm.addInbetween()
    }

    /** ProCraft's own Tweening plugin switched on (it asks nothing), so the frame options can offer In-between. */
    private fun prepareInbetween() {
        if (vm.tweensOn) return
        runCatching {
            val plugin = vm.pluginList.firstOrNull { it.id == TWEENING } ?: return
            if (!plugin.on) vm.setPluginOn(plugin, true)
        }.onFailure { Log.w(TAG, "switching on In-between", it) }
    }

    // ---- the settings ----

    /** The settings as the panel opened (polish: changed, the flip book is saved as the panel closes). */
    private var settingsAtOpen: AnimationSettings? = null

    fun openSettings() {
        settingsAtOpen = vm.animation
        sheet = FlipSheet.SETTINGS
    }

    /**
     * The settings panel closed: changed settings saved with the drawing now (they are no undo
     * step, so the drawing's autosave doesn't see them; leaving would save them, but not the app
     * being closed some other way).
     */
    fun closeSettings() {
        if (sheet == FlipSheet.SETTINGS) sheet = null
        val was = settingsAtOpen ?: return
        settingsAtOpen = null
        if (vm.animation != null && vm.animation != was) vm.saveNow()
    }

    val playback: AnimationPlayback? get() = vm.animation?.playback

    fun changePlayback(p: AnimationPlayback) {
        // playing goes on the new way at once
        val was = playing
        if (was) vm.stopPlaying()
        vm.changeAnimation { it.copy(playback = p) }
        if (was) vm.togglePlaying()
    }

    val speed: FlipSpeed get() = FlipSpeed.of(vm.animation?.fps?.toInt() ?: FlipSpeed.START.fps)

    fun changeSpeed(s: FlipSpeed) = vm.changeAnimation { it.copy(fps = s.fps.toUInt()) }

    val onion: OnionSkin get() = OnionSkin.of(vm.animation?.onionFrames?.toInt() ?: 0)

    fun changeOnion(o: OnionSkin) = vm.changeAnimation { it.copy(onionFrames = o.frames.toUInt(), onionOpacity = OnionSkin.OPACITY) }

    // ---- saving ----

    /** Save was tapped on a flip book: it asks, a picture or a movie. */
    fun askSave() {
        vm.stopPlaying()
        sheet = FlipSheet.SAVE
    }

    /** A movie is being saved. */
    var savingMovie by mutableStateOf(false)
        private set

    /**
     * The flip book saved to Photos as a movie, twice: an animated GIF with the pictures and an
     * MP4 video in Movies, both in a folder named [appLabel], at the flip book's speed. Said when done.
     */
    fun saveMovie(appLabel: String) {
        sheet = null
        if (savingMovie) return
        if (!KidPhotos.supported) {
            vm.message = "Saving to Photos doesn't work on this tablet."
            return
        }
        val s = vm.session ?: return
        val a = vm.animation ?: return
        vm.stopPlaying()
        val fps = a.fps.toInt().coerceAtLeast(1)
        val pingPong = a.playback == AnimationPlayback.PING_PONG
        val (w, h) = vm.canvasSize()
        savingMovie = true
        scope.launch {
            val now = System.currentTimeMillis()
            val saved = withContext(Dispatchers.IO) {
                val dir = File(app.cacheDir, "kid-movies").apply { mkdirs() }
                val gif = runCatching { saveGif(s, dir, w, h, fps, pingPong, now, appLabel) }.onFailure { Log.w(TAG, "saving the GIF", it) }.getOrDefault(false)
                val mp4 = runCatching { saveVideo(dir, w, h, fps, pingPong, now, appLabel) }.onFailure { Log.w(TAG, "saving the video", it) }.getOrDefault(false)
                gif || mp4
            }
            savingMovie = false
            vm.message = if (saved) "Saved to Photos!" else "Oops, that didn't save. Try again."
        }
    }

    /**
     * The animated GIF, made by ProCraft's GIF export, into the pictures: its frames in the
     * video's order (there and back once with Ping-Pong, a held frame shown again; polish 2, B17).
     */
    private fun saveGif(s: CanvasSession, dir: File, w: Int, h: Int, fps: Int, pingPong: Boolean, now: Long, label: String): Boolean {
        if (smooth.level != Smooth.OFF) return smooth.saveGif(dir, w, h, fps, pingPong, now, label) // P4: with the in-betweens (B36)
        val order = FlipBook.movieOrder(s.animationPlayOrder().map { it.toInt() }, pingPong)
        if (order.isEmpty()) return false
        val file = File(dir, "flip-${System.nanoTime()}.gif")
        try {
            s.exportGifInOrder(file.path, FlipBook.movieSide(w, h).toUInt(), fps.toFloat(), true, false, false, order.map { it.toUInt() })
            if (!file.isFile || file.length() == 0L) return false
            return KidPhotos.insertMedia(app, file, MovieNames.fileName(now, "gif", TimeZone.getDefault()), "image/gif", MovieNames.gifPath(label), now, video = false) != null
        } finally {
            file.delete()
        }
    }

    /** The MP4 video, made as ProCraft makes it, frame by frame (there and back once with Ping-Pong), into Movies. */
    private fun saveVideo(dir: File, cw: Int, ch: Int, fps: Int, pingPong: Boolean, now: Long, label: String): Boolean {
        if (smooth.level != Smooth.OFF) return smooth.saveVideo(dir, cw, ch, fps, pingPong, now, label) // M10: with the in-betweens
        val s = vm.session ?: return false
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val (w, h) = VideoWriter.fit(cw, ch, FlipBook.movieSide(cw, ch), mime) ?: return false
        val order = FlipBook.movieOrder(s.animationPlayOrder().map { it.toInt() }, pingPong)
        if (order.isEmpty()) return false
        val file = File(dir, "flip-${System.nanoTime()}.mp4")
        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // a held frame (the same frame again) isn't drawn again
        var lastIndex = -1
        val last = IntArray(w * h)
        try {
            val ok = VideoWriter.write(file, w, h, fps.toFloat(), order.size, mime) { i, pixels ->
                val index = order[i]
                if (index != lastIndex) {
                    val picture = vm.animationFrame(index, maxOf(w, h), false) ?: return@write false
                    frame.eraseColor(android.graphics.Color.WHITE)
                    android.graphics.Canvas(frame).drawBitmap(picture, null, Rect(0, 0, w, h), paint)
                    picture.recycle()
                    frame.getPixels(last, 0, w, 0, 0, w, h)
                    lastIndex = index
                }
                System.arraycopy(last, 0, pixels, 0, w * h)
                true
            }
            if (!ok || !file.isFile || file.length() == 0L) return false
            return KidPhotos.insertMedia(app, file, MovieNames.fileName(now, "mp4", TimeZone.getDefault()), "video/mp4", MovieNames.videoPath(label), now, video = true) != null
        } finally {
            frame.recycle()
            file.delete()
        }
    }

    companion object {
        /** M15: Animation Assist's own starting settings (as Redo of its step brings back): 15 a second, 12 onion skins. */
        internal fun engineStart(a: AnimationSettings): Boolean = a.fps == 15u && a.onionFrames == 12u

        private const val TAG = "KidFlip"
        private const val PREFS = "kid"
        private const val FLIP_FOLDERS = "flip_book_folders"
        private const val TWEENING = "io.github.artcraftandroid.tweening"

        /** A new flip book's settings: Loop, Normal speed, a little onion skin. */
        fun kidStart(a: AnimationSettings): AnimationSettings = a.copy(
            fps = FlipSpeed.START.fps.toUInt(),
            onionFrames = OnionSkin.START.frames.toUInt(),
            onionOpacity = OnionSkin.OPACITY,
            playback = AnimationPlayback.LOOP,
        )
    }
}

/**
 * [file] copied into the shared storage as [name] ([mime]) under [relativePath]: a video with
 * the videos, else with the pictures; kept hidden until it is whole, taken out again if it can't
 * be written. Its media store link, or null (Android 10 and later, as [KidPhotos.insertPng]).
 */
fun KidPhotos.insertMedia(context: Context, file: File, name: String, mime: String, relativePath: String, takenAt: Long, video: Boolean): Uri? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return insertMediaQ(context, file, name, mime, relativePath, takenAt, video)
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun insertMediaQ(context: Context, file: File, name: String, mime: String, relativePath: String, takenAt: Long, video: Boolean): Uri? {
    val resolver = context.contentResolver
    val collection = if (video) {
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
    val written = runCatching {
        val out = resolver.openOutputStream(uri, "w") ?: error("no stream to write to")
        out.use { o -> file.inputStream().use { it.copyTo(o) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0
    }.getOrDefault(false)
    if (!written) {
        runCatching { resolver.delete(uri, null, null) }
        return null
    }
    return uri
}
