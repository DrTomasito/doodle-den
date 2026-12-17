package io.github.drtomasito.doodleden

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView

// P4 (bug B10), turning the tablet: ProCraft keeps the canvas fixed to the glass as the display
// turns, so a drawing could end up sideways to the bars. The drawing screen fits the canvas again
// as the room changes, and then (KidEngine.refit) undoes ProCraft's turn of the view, so the
// picture turns with the screen and stays upright to the child.

/**
 * The display's way up (`Surface.ROTATION_0` to `ROTATION_270`), read again whenever the display
 * changes: a half turn changes no size, so nothing else would notice it.
 */
@Composable
internal fun rememberDisplayRotation(): Int {
    val view = LocalView.current
    var rotation by remember { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view) {
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                view.display?.rotation?.let { rotation = it }
            }
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays?.unregisterDisplayListener(listener) }
    }
    return rotation
}
