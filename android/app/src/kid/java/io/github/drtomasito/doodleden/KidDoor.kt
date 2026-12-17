package io.github.drtomasito.doodleden

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.ui.AppRoot

// Polish round 3: a door from the grown-ups' panel into ProCraft's own full interface, which is
// inside this app (the kid edition's EditionRoot shows the kid screens instead of it). For this
// run of the app only: restarting it brings the kid screens back, and so does "Back to the kid
// screens", shown over the full app's gallery (so a drawing open there is closed the full app's
// own way, saved, before the kid screens take over again).

/** Whether the full interface shows instead of the kid screens (this run only). */
internal object KidDoor {
    var full by mutableStateOf(false)
}

/** What the kid edition shows: the kid screens ([KidRoot]), or the full interface while [KidDoor.full]. */
@Composable
fun KidEditionRoot(vm: CanvasViewModel) {
    if (!KidDoor.full) {
        KidRoot(vm)
        return
    }
    Box(Modifier.fillMaxSize()) {
        AppRoot(vm)
        if (vm.screen != Screen.CANVAS) {
            KidWideButton(
                "Back to the kid screens",
                KidGlyph.HOME,
                Kid.Accent,
                Color.White,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 24.dp),
                height = 64.dp,
            ) { KidDoor.full = false }
        }
    }
}
