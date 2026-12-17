package io.github.drtomasito.doodleden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel

// The kid edition's screens, on the full app's model and canvas (through KidEngine): the home
// screen with the drawings, and the drawing screen; with the messages and questions over both.

/** The kid edition: its home screen, or the open drawing. */
@Composable
fun KidRoot(vm: CanvasViewModel) {
    val context = LocalContext.current
    val engine = remember(vm) { KidEngine(vm, context.applicationContext) }
    // the kid settings of the pen and the fingers, once
    LaunchedEffect(engine) { engine.applyKidDefaults() }
    KeepLandscape(engine.settings.landscapeOnly) // P5: Landscape only (SettingsScreens.kt)
    Box(Modifier.fillMaxSize()) {
        // M2: ColoringGate makes a new coloring picture's layers before the drawing shows
        // polish: FlipGate does the same for a new flip book's frames (so Undo starts greyed)
        // M4: ScanGate makes a scanned picture's layers before the drawing shows
        // M12: CharacterGate makes a new character's layers before the drawing shows
        if (engine.onCanvas) {
            ScanGate(engine.scan) { FlipGate(engine.flip) { ComicGate(engine.comic) { ColoringGate(engine.coloring) { CharacterGate(engine.character) { KidDrawing(engine) } } } } } // M11: ComicGate; M12: CharacterGate
        } else if (engine.puppets.onStage) { // A2: the Stage, after Make it move!
            engine.puppets.stage?.let { PuppetStage(it, onHome = engine.puppets::home, onDraw = engine.puppets::draw) }
        } else {
            KidHome(engine)
        }
        ScanFlow(engine.scan) // M4: the scanner, the camera app and the scan's preview, over the home screen
        ComicChooserFlow(engine.comic, engine.opening) // M11: a new comic's layout chooser, over the home screen
        CharacterPicker(engine.character, engine.settings::newCanvas) // M12: New character's skeleton tiles, over the home screen; P5: the canvas's shape
        if (engine.puppets.making) KidBusy("Getting ready…") // A2
        if (engine.opening) KidBusy("Opening…")
        if (engine.leaving) KidBusy("Saving…")
        if (engine.flip.from.making) KidBusy("Making your flip book…") // M15: a flip book from a copy of a picture (KidFlipFrom.kt)
        engine.crashedDrawing?.let { CrashedQuestion(onYes = engine::openCrashedAnyway, onNo = engine::dontOpenCrashed) }
        if (engine.cantSaveToLeave) CantSaveQuestion(onStay = engine::stayUnsaved, onLeave = engine::leaveWithoutSaving)
        KidMessage(engine.message, onGone = engine::clearMessage)
    }
}

/** A drawing whose opening closed the app last time: opened again only if asked to. */
@Composable
private fun CrashedQuestion(onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        Text("This drawing had trouble opening last time.", color = Kid.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Try opening it again?", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Try again", null, Kid.Accent, Color.White, Modifier.width(180.dp), height = 72.dp, onClick = onYes)
            KidWideButton("Not now", null, Kid.Button, Kid.Ink, Modifier.width(180.dp), height = 72.dp, onClick = onNo)
        }
    }
}

/** The drawing couldn't be saved as it was left (the tablet full, say): stay, or leave without saving. */
@Composable
private fun CantSaveQuestion(onStay: () -> Unit, onLeave: () -> Unit) {
    KidSheet(onDismiss = onStay) {
        Text("This drawing can't be saved right now.", color = Kid.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Ask a grown-up. The tablet may be full.", color = Kid.Ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Stay here", null, Kid.Accent, Color.White, Modifier.width(200.dp), height = 72.dp, onClick = onStay)
            KidWideButton("Leave anyway", null, Kid.Danger, Color.White, Modifier.width(200.dp), height = 72.dp, onClick = onLeave)
        }
    }
}
