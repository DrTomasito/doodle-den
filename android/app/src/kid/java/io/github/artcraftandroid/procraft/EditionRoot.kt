package io.github.artcraftandroid.procraft

import androidx.compose.runtime.Composable
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.drtomasito.doodleden.KidRoot

/** What this edition of the app shows: the kid screens, on the same engine and the same model. */
@Composable
fun EditionRoot(vm: CanvasViewModel) = KidRoot(vm)
