package io.github.artcraftandroid.procraft

import androidx.compose.runtime.Composable
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.drtomasito.doodleden.KidEditionRoot

/** What this edition of the app shows: the kid screens, on the same engine and the same model. */
@Composable
fun EditionRoot(vm: CanvasViewModel) = KidEditionRoot(vm) // P3: the kid screens, or the full interface for a grown-up (KidDoor.kt)
