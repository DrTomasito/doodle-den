package io.github.drtomasito.doodleden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.AppLog
import io.github.artcraftandroid.procraft.gallery.Artwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Polish round 3: "Tidy up blank drawings" in the grown-ups' panel: the drawings that are truly
// blank (BlankDrawings.kt) counted, then removed if the grown-up says Yes.

/** What the question says for [count] blank drawings: none found, or how many and whether to remove them. */
internal fun tidyQuestion(count: Int): String = when (count) {
    0 -> "No blank drawings."
    1 -> "1 blank drawing. Remove it?"
    else -> "$count blank drawings. Remove them?"
}

/** The drawings looked through ([engine]'s gallery) and the blank ones offered for removal; [onDone] when closed. */
@Composable
internal fun TidyBlankFlow(engine: KidEngine, onDone: () -> Unit) {
    var blank by remember { mutableStateOf<List<Artwork>?>(null) }
    LaunchedEffect(Unit) {
        val drawings = engine.drawings
        blank = withContext(Dispatchers.IO) {
            drawings.filter { a ->
                val plays = engine.flip.isFlipBookFolder(a.dir.name) ||
                    runCatching { io.github.artcraftandroid.procraft.core.artworkPlays(a.dir.path) }.getOrDefault(true)
                BlankDrawings.isBlank(a.dir, plays)
            }
        }
        AppLog.i("kid-tidy", "${blank?.size} blank of ${drawings.size} drawings")
    }
    TidyBlankSheet(blank?.size, onYes = {
        blank?.forEach(engine::delete)
        onDone()
    }, onDone = onDone)
}

/** The question: [count] blank drawings (none yet: still looking); Yes removes them, No (or OK with none) closes. */
@Composable
internal fun TidyBlankSheet(count: Int?, onYes: () -> Unit, onDone: () -> Unit) {
    KidSheet(onDismiss = onDone) {
        Text("Tidy up blank drawings", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        when (count) {
            null -> Text("Looking…", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 22.sp, textAlign = TextAlign.Center)
            0 -> {
                Text(tidyQuestion(0), color = Kid.Ink, fontSize = 22.sp, textAlign = TextAlign.Center)
                KidWideButton("OK", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 72.dp, onClick = onDone)
            }
            else -> {
                Text(tidyQuestion(count), color = Kid.Ink, fontSize = 22.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    KidWideButton("Yes", null, Kid.Danger, Color.White, Modifier.width(160.dp), height = 72.dp, onClick = onYes)
                    KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 72.dp, onClick = onDone)
                }
            }
        }
        if (count == null) KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(200.dp), height = 64.dp, onClick = onDone)
    }
}
