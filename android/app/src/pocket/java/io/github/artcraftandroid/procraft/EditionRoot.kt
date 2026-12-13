package io.github.artcraftandroid.procraft

import androidx.compose.runtime.Composable
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.ui.AppRoot

/** What this edition of the app shows: the full interface (the kid edition shows its own screens). */
@Composable
fun EditionRoot(vm: CanvasViewModel) = AppRoot(vm)
