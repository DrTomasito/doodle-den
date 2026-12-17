package io.github.drtomasito.doodleden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaFormat
import android.util.Log
import io.github.artcraftandroid.procraft.canvas.VideoWriter
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Animation A3: saving a movie of a move to Photos, made as the flip book's Save movie makes its
// video (KidFlipEngine.saveVideo, KidSmooth.saveVideo): VideoWriter.fit picks a size this tablet's
// encoder takes, VideoWriter.write encodes the pictures, and KidPhotos.insertMedia puts the MP4 in
// Movies, in the app's folder. Off the main thread, with progress and a way to stop.

/** Tapping Stop while a movie is being saved: [stop] it, and the movie being made is thrown away. */
class FilmStop {
    @Volatile
    var stopped: Boolean = false
        private set

    fun stop() {
        stopped = true
    }
}

object PuppetFilm {
    private const val TAG = "KidFilm"

    /**
     * Makes [plan]'s movie and saves it to Photos as "[title] (date).mp4", in Movies in a folder
     * named [appLabel]. [draw] draws the picture at a moment (ms) onto a canvas of the plan's stage
     * size (it is scaled into the video's own size, whole and centred); white shows where it draws nothing. [progress] is
     * told 0..1 as pictures are made (on the worker thread). Runs off the main thread; [stop] (or
     * cancelling the coroutine) stops it, and nothing is saved.
     */
    suspend fun save(
        context: Context,
        plan: FilmPlan,
        title: String,
        appLabel: String,
        stop: FilmStop = FilmStop(),
        progress: (Float) -> Unit = {},
        draw: (Canvas, Float) -> Unit,
    ): FilmResult = withContext(Dispatchers.Default) {
        if (!KidPhotos.supported) return@withContext FilmResult.NOT_SUPPORTED
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val (w, h) = VideoWriter.fit(plan.width, plan.height, FilmPlans.MOST_SIDE, mime) ?: return@withContext FilmResult.FAILED
        val dir = File(context.cacheDir, "kid-movies").apply { mkdirs() }
        val file = File(dir, "moves-${System.nanoTime()}.mp4")
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fit = plan.fitTo(w, h)
        try {
            val made = VideoWriter.write(file, w, h, plan.fps.toFloat(), plan.count, mime) { i, pixels ->
                if (stop.stopped || !isActive) return@write false
                bitmap.eraseColor(android.graphics.Color.WHITE)
                canvas.save()
                canvas.translate(fit.dx, fit.dy)
                canvas.scale(fit.scale, fit.scale)
                draw(canvas, plan.timeOf(i))
                canvas.restore()
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                progress((i + 1f) / plan.count)
                true
            }
            if (stop.stopped || !isActive) return@withContext FilmResult.STOPPED
            if (!made || !file.isFile || file.length() == 0L) return@withContext FilmResult.FAILED
            val now = System.currentTimeMillis()
            val saved = KidPhotos.insertMedia(context, file, FilmPlans.fileName(now, title), "video/mp4", MovieNames.videoPath(appLabel), now, video = true)
            if (saved != null) FilmResult.SAVED else FilmResult.FAILED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "saving the movie", e)
            FilmResult.FAILED
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }

    /**
     * Saves [move] on [puppet] as a movie (a looping move a few rounds, one played once to its end
     * and held), on a [width] × [height] stage; [drawPose] draws the puppet in a pose onto it.
     */
    suspend fun saveMove(
        context: Context,
        puppet: Puppet,
        move: Move,
        width: Int,
        height: Int,
        appLabel: String,
        stop: FilmStop = FilmStop(),
        progress: (Float) -> Unit = {},
        drawPose: (Canvas, Pose) -> Unit,
    ): FilmResult {
        val plan = FilmPlans.forMove(move, width, height)
        val times = if (move.end == SmoothEnd.ONCE) 1 else PuppetPlay.FOREVER
        return save(context, plan, move.name, appLabel, stop, progress) { canvas, t -> drawPose(canvas, PuppetPlay.poseAt(puppet, move, t, times)) }
    }
}
