package io.github.drtomasito.doodleden

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.artcraftandroid.procraft.canvas.CanvasSurfaceView
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.ToolKind
import io.github.artcraftandroid.procraft.gallery.Artwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The kid edition's screens, on the full app's model and canvas: a home screen with the gallery,
// and a drawing screen with a few big controls. The first milestone's: enough to prove the app
// installs beside the full one and the pen behaves.

private val Paper = Color(0xFFFFF8E7)
private val Ink = Color(0xFF2B2B2B)
private val Accent = Color(0xFF2F6FDE)
private val Bar = Color(0xF2FFFFFF)

/** The colours on the drawing screen's bar, as 0xRRGGBB. */
private val Swatches = listOf(0x1E1E1E, 0xE5383B, 0xFF8C1A, 0xFFD23F, 0x2BB673, 0x2F6FDE, 0x8A5CF6, 0xFFFFFF)

/** The kid edition: its home screen, or the open drawing. */
@Composable
fun KidRoot(vm: CanvasViewModel) {
    val context = LocalContext.current
    // the kid settings of the pen and the fingers, once
    LaunchedEffect(Unit) { KidDefaults.applyOnce(context, vm) }
    if (vm.screen == Screen.GALLERY) KidHome(vm) else KidCanvas(vm)
}

/** The home screen: a new drawing, and everything made so far. */
@Composable
private fun KidHome(vm: CanvasViewModel) {
    val context = LocalContext.current
    val root = LocalView.current.rootView
    val title = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }
    LaunchedEffect(Unit) { vm.refreshGallery() }
    Column(Modifier.fillMaxSize().background(Paper).padding(horizontal = 32.dp, vertical = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Ink, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            BigButton("New drawing", Accent, Color.White) {
                // a canvas the size of the screen, lying down
                val w = maxOf(root.width, root.height).coerceAtLeast(1)
                val h = minOf(root.width, root.height).coerceAtLeast(1)
                vm.newArtwork(w, h)
            }
        }
        Spacer(Modifier.height(24.dp))
        if (vm.artworks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Tap New drawing to start", color = Ink.copy(alpha = 0.6f), fontSize = 24.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(240.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(vm.artworks, key = { it.dir.path }) { a -> ArtworkCard(a) { vm.openArtwork(a) } }
            }
        }
    }
}

/** One drawing in the gallery: its picture, opened with a tap. */
@Composable
private fun ArtworkCard(a: Artwork, open: () -> Unit) {
    val picture by produceState<ImageBitmap?>(null, a.dir.path, a.modified) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(a.thumbnail.path)?.asImageBitmap() }.getOrNull() }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(20.dp)).background(Color.White)
            .border(2.dp, Ink.copy(alpha = 0.12f), RoundedCornerShape(20.dp)).clickable(onClick = open),
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { Image(it, contentDescription = a.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    }
}

/** The drawing screen: the canvas, and one bar of big controls over it. */
@Composable
private fun KidCanvas(vm: CanvasViewModel) {
    var penTest by remember { mutableStateOf(false) }
    BackHandler { if (penTest) penTest = false else vm.closeArtwork() }
    Box(Modifier.fillMaxSize().background(Color(0xFF4A4A4A))) {
        AndroidView(factory = { CanvasSurfaceView(it, vm) }, modifier = Modifier.fillMaxSize())
        Row(
            Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(28.dp)).background(Bar)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BigButton("Home", Color(0xFFEDEDED), Ink) { vm.closeArtwork() }
            BigButton("Undo", Color(0xFFEDEDED), if (vm.canUndo) Ink else Ink.copy(alpha = 0.35f)) { vm.undo() }
            BigButton("Redo", Color(0xFFEDEDED), if (vm.canRedo) Ink else Ink.copy(alpha = 0.35f)) { vm.redo() }
            val erasing = vm.tool == ToolKind.ERASE
            BigButton("Draw", if (!erasing) Accent else Color(0xFFEDEDED), if (!erasing) Color.White else Ink) { vm.select(ToolKind.PAINT) }
            BigButton("Eraser", if (erasing) Accent else Color(0xFFEDEDED), if (erasing) Color.White else Ink) { vm.select(ToolKind.ERASE) }
            for (rgb in Swatches) {
                val chosen = !erasing && (vm.colorRgb() and 0xFFFFFF) == rgb
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF000000 or rgb.toLong()))
                        .border(if (chosen) 4.dp else 2.dp, if (chosen) Accent else Ink.copy(alpha = 0.25f), CircleShape)
                        .clickable {
                            vm.select(ToolKind.PAINT)
                            vm.setRgb(rgb)
                        },
                )
            }
            Column(Modifier.width(180.dp)) {
                Text("Size", color = Ink, fontSize = 14.sp)
                Slider(value = vm.size.coerceIn(0f, 1f), onValueChange = { vm.changeSize(it) })
            }
            BigButton("Pen test", if (penTest) Accent else Color(0xFFEDEDED), if (penTest) Color.White else Ink) { penTest = !penTest }
        }
        if (penTest) PenTestPanel(Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
}

/** A big labelled button: a finger's size and more. */
@Composable
internal fun BigButton(label: String, fill: Color, text: Color, onClick: () -> Unit) {
    Box(
        Modifier.height(56.dp).clip(RoundedCornerShape(18.dp)).background(fill).clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}
