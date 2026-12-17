package io.github.drtomasito.doodleden

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.CanvasSession
import io.github.artcraftandroid.procraft.gallery.Artwork
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Milestone 15, the flip book everywhere, on the engine: a new flip book made from a copy of a
// picture (a drawing's card at Home, or the Flip book button in a coloring picture), and the Flip
// book button itself. The rules are in FlipEverywhere.kt; KidFlipEngine turns a drawing into a
// flip book where it is.

/**
 * A new flip book whose page 1 is a copy of a picture: the picture as it shows (without the
 * Sketch's guide lines) written to the cache, opened as a new drawing ([CanvasViewModel.newFromPicture],
 * as a scan opens), and made a flip book before the drawing screen shows ([KidFlipEngine.startFromPicture]),
 * so it starts with nothing to undo. The picture it came from is never changed.
 */
class KidFlipFrom internal constructor(private val vm: CanvasViewModel, private val flip: KidFlipEngine, context: Context) {
    private val app: Context = context.applicationContext
    private val scope get() = vm.viewModelScope

    /** A copy is being made: "Making your flip book…" shows over everything, and nothing else starts. */
    var making by mutableStateOf(false)
        private set

    /** "Make a flip book from this picture?" is asked (the Flip book button in a coloring picture). */
    var asking by mutableStateOf(false)
        private set

    fun ask() {
        if (!making) asking = true
    }

    fun notNow() {
        asking = false
    }

    /** "Make a flip book" on [a]'s card at Home: a new flip book of its picture, opened; [a] stays as it is. */
    fun fromArtwork(a: Artwork) {
        if (making || vm.opening || vm.session != null) return
        making = true
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                try {
                    CanvasSession.open(a.dir.path).use { s ->
                        if (s.prepareOffscreen()) writePicture(s) else null
                    }
                } catch (e: Exception) {
                    AppLog.e(TAG, "the saved drawing couldn't be read for a flip book", e)
                    null
                }
            }
            if (file == null) return@launch failed()
            open(file)
        }
    }

    /**
     * "Yes" to the question in the open drawing: its picture written, the drawing left as Home
     * leaves it ([leave]: saved, and copied to Photos as ever), then the new flip book opened.
     */
    fun fromOpen(leave: () -> Unit) {
        asking = false
        if (making) return
        val s = vm.session ?: return
        making = true
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { writePicture(s) }.onFailure { AppLog.e(TAG, "the picture couldn't be written for a flip book", it) }.getOrNull()
            }
            if (file == null) return@launch failed()
            leave()
            // the drawing saved and closed (Home under "Making your flip book…")
            val home = withTimeoutOrNull(WAIT_MS) { snapshotFlow { vm.session == null && !vm.opening }.first { it } }
            if (home == null) {
                AppLog.i(TAG, "the drawing wasn't left for its flip book")
                withContext(Dispatchers.IO) { file.delete() }
                return@launch failed()
            }
            open(file)
        }
    }

    /** The picture in [file] opened as a new flip book (the file deleted after). */
    private suspend fun open(file: File) {
        if (!flip.startFromPicture(Uri.fromFile(file))) {
            withContext(Dispatchers.IO) { file.delete() }
            return failed()
        }
        val opened = withTimeoutOrNull(WAIT_MS) { snapshotFlow { vm.screen }.first { it == Screen.CANVAS } }
        withContext(Dispatchers.IO) { file.delete() }
        making = false
        if (opened == null) {
            // (ProCraft said why, if it could)
            AppLog.i(TAG, "the flip book from a picture didn't open")
            flip.cancelSetup()
            return
        }
        vm.message = FlipEverywhere.MADE
    }

    private fun failed() {
        making = false
        vm.message = FlipEverywhere.FAILED
    }

    /** [s]'s picture as it shows, without its private layers (the Sketch), as a PNG in the cache; null if it couldn't be made. Off the main thread. */
    private fun writePicture(s: CanvasSession): File? {
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "page-${System.nanoTime()}.png")
        val written = SketchPhoto.write(s, file) || runCatching {
            s.exportPng(file.path)
            true
        }.getOrDefault(false)
        if (written && file.isFile && file.length() > 0) return file
        file.delete()
        return null
    }

    companion object {
        private const val TAG = "kid-flip-from"
        private const val DIR = "kid-flip-from"
        private const val WAIT_MS = 20_000L
    }
}

// ---- on the drawing screen ----

/**
 * M15: the Flip book button, for the drawing screen's top bar (nothing in a comic or a character).
 * It opens and closes the flip book's strip; on a drawing, it makes it a flip book (or asks to
 * make one from a copy: see [FlipEverywhere]).
 */
@Composable
internal fun KidFlipBookButton(engine: KidEngine, width: Dp = 104.dp) {
    if (!FlipEverywhere.buttonOffered(engine.comic.isComic, engine.character.picture != null)) return
    val flip = engine.flip
    val state = flip.buttonState(coloringPicture = engine.coloring.picture != null)
    KidPanel {
        FlipBookButton(
            selected = FlipEverywhere.buttonSelected(state),
            width = width,
            onClick = {
                if (engine.savingPhoto || flip.savingMovie || flip.from.making) return@FlipBookButton
                when (FlipEverywhere.tap(state)) {
                    FlipButtonTap.TURN_ON -> flip.turnOnHere()
                    FlipButtonTap.TURN_OFF -> flip.turnOffHere()
                    FlipButtonTap.SHOW_STRIP -> flip.showStrip(true)
                    FlipButtonTap.HIDE_STRIP -> flip.showStrip(false)
                    FlipButtonTap.ASK_COPY -> flip.from.ask()
                }
            },
        )
    }
}

/** The button itself: a strip of film over "Flip book", filled when the strip shows. */
@Composable
internal fun FlipBookButton(selected: Boolean, width: Dp = 104.dp, onClick: () -> Unit) {
    ColoringButton(FlipEverywhere.LABEL, selected = selected, width = width, height = 76.dp, onClick = onClick) { ink -> FilmIcon(ink) }
}

/** "Make a flip book from this picture?" with Yes and Not now; the picture is said to be safe. */
@Composable
internal fun MakeFlipBookQuestion(onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        Canvas(Modifier.size(64.dp)) { FilmIcon(FlipFill) }
        Text(FlipEverywhere.QUESTION, color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(FlipEverywhere.QUESTION_NOTE, color = Kid.Ink.copy(alpha = 0.75f), fontSize = 20.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Yes", null, FlipFill, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onYes)
            KidWideButton("Not now", null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

// ---- at Home ----

/** The card menu's "Make a flip book": a strip of film and its label, in the flip book's purple, as wide as the menu's other buttons. */
@Composable
internal fun MakeFlipBookItem(onClick: () -> Unit) {
    Row(
        Modifier.width(300.dp).height(72.dp).clip(RoundedCornerShape(22.dp)).background(FlipFill)
            .clickable(role = Role.Button, onClickLabel = FlipEverywhere.MENU_LABEL, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(40.dp)) { FilmIcon(Color.White) }
        Spacer(Modifier.width(10.dp))
        Text(FlipEverywhere.MENU_LABEL, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
