package io.github.drtomasito.doodleden

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Animation A2, on the engine: Make it move! (the open character's layers written by the engine,
 * rigged into a puppet and kept: PuppetStore), the Stage shown once the drawing is saved and closed
 * (as going Home does), Draw (the drawing opened again), and a deleted drawing's puppet forgotten.
 * KidEngine holds one ([KidEngine.puppets]); the Stage itself is PuppetStage.
 */
class KidPuppet internal constructor(private val vm: CanvasViewModel, private val engine: KidEngine, context: Context) {
    private val app: Context = context.applicationContext
    private val scope get() = vm.viewModelScope

    /** Where puppets are kept: the app's files, `kid-puppets/<drawing's folder>/`. */
    val store = PuppetStore(File(app.filesDir, FOLDER))

    /** A puppet is being made ("Getting ready…" shows). */
    var making by mutableStateOf(false)
        private set

    /** The Stage's state while it is open (shown once no drawing is open). */
    var stage by mutableStateOf<StageState?>(null)
        private set

    /** The Stage shows (instead of the home screen). */
    val onStage: Boolean get() = stage != null && !engine.onCanvas

    private var waiting: Job? = null

    /**
     * Make it move!: the open character's layers made into a puppet (off the main thread), kept,
     * then the drawing saved and closed and the Stage shown. Nothing on the Body: "Draw the body
     * first".
     */
    fun makeItMove() {
        if (making || engine.leaving || engine.opening) return
        val s = vm.session ?: return
        val skeleton = engine.character.picture?.skeleton ?: return
        val folder = vm.artworkFolder()?.name ?: return
        val (w, h) = runCatching { vm.canvasSize() }.getOrDefault(0 to 0)
        if (w <= 0 || h <= 0) return
        making = true
        scope.launch {
            val start = SystemClock.elapsedRealtime()
            val made = withContext<Result<PuppetMade>>(Dispatchers.IO) {
                val dir = File(app.cacheDir, "kid-puppet-layers")
                try {
                    dir.deleteRecursively()
                    dir.mkdirs()
                    val files = s.exportLayerPngs(dir.path).map(::File)
                    val exported = SystemClock.elapsedRealtime() - start
                    val before = (store.read(folder) as? PuppetRead.Ok)?.value
                    val m = PuppetStore.make(files, skeleton, w, h, id = folder, drawing = folder, before = before)
                    if (m is PuppetMade.Ok) store.save(m.loaded)
                    Log.i(TAG, "layers written by the engine in $exported ms")
                    Result.success(m)
                } catch (e: Exception) {
                    Result.failure(e)
                } catch (e: OutOfMemoryError) {
                    Result.failure(e)
                } finally {
                    dir.deleteRecursively()
                }
            }
            making = false
            val m = made.getOrElse {
                Log.e(TAG, "making a puppet failed", it)
                vm.message = "Oops, that didn't work. Try again."
                return@launch
            }
            if (m !is PuppetMade.Ok) {
                vm.message = "Draw the body first!"
                return@launch
            }
            Log.i(TAG, "made in ${SystemClock.elapsedRealtime() - start} ms: ${m.loaded.puppet.bones.size} bones, ${m.loaded.puppet.parts.size} parts, joints ${m.rules}")
            show(m.loaded)
        }
    }

    /** [loaded] on the Stage, once the drawing is saved and closed (if it can't be, the drawing stays and its question shows). */
    private suspend fun show(loaded: LoadedPuppet) {
        stage = StageState(loaded, onFixed = ::keepFixed)
        if (!engine.onCanvas) return
        engine.goHome()
        if (engine.onCanvas && !engine.leaving) {
            // (it couldn't leave just now)
            stage = null
            return
        }
        snapshotFlow { engine.onCanvas to engine.cantSaveToLeave }.first { !it.first || it.second }
        if (engine.onCanvas) stage = null
    }

    /** Joints fixed on the Stage: the puppet's file written again. */
    private fun keepFixed(p: Puppet) {
        scope.launch(Dispatchers.IO) {
            runCatching { store.saveJson(p) }.onFailure { Log.e(TAG, "keeping fixed joints failed", it) }
        }
    }

    /** Draw: the character's drawing opened again (the Stage shows until it is open). */
    fun draw() {
        val st = stage ?: return
        if (engine.opening) return
        val a = engine.drawings.firstOrNull { it.dir.name == st.puppet.drawing }
        if (a == null) {
            vm.message = "That drawing isn't there any more."
            return
        }
        engine.open(a)
        waiting?.cancel()
        waiting = scope.launch {
            snapshotFlow { engine.onCanvas }.first { it }
            stage = null
        }
    }

    /** Home: the Stage closed. */
    fun home() {
        waiting?.cancel()
        stage = null
    }

    /** The drawing in [folder] was deleted: its puppet goes too. */
    fun forget(folder: String) {
        if (stage?.puppet?.drawing == folder) stage = null
        scope.launch(Dispatchers.IO) { runCatching { store.forget(folder) } }
    }

    companion object {
        private const val TAG = "kid-puppet"
        const val FOLDER = "kid-puppets"
    }
}
