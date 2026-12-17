package io.github.drtomasito.doodleden

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState // P5
import androidx.compose.foundation.verticalScroll // P5
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.gallery.Artwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A big way to start something on the home screen. Later milestones add more (a coloring picture, a flip book, a scan). */
internal data class HomeAction(val label: String, val glyph: KidGlyph, val fill: Color, val onClick: () -> Unit)

/** The home screen: the app's name, the ways to start, and every drawing so far. */
@Composable
internal fun KidHome(engine: KidEngine) {
    val root = LocalView.current.rootView
    var menuFor by remember { mutableStateOf<Artwork?>(null) }
    var deleting by remember { mutableStateOf<Artwork?>(null) }
    var grownUps by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) } // polish 2: the credits screen (KidCredits.kt)
    var tidying by remember { mutableStateOf(false) } // P3: Tidy up blank drawings (TidyBlank.kt)
    var asking by remember { mutableStateOf(false) } // P5: the passcode pad before the grown-ups' panel
    val settings = engine.settings // P5
    LaunchedEffect(Unit) { engine.refreshGallery() }
    val actions = listOf(
        HomeAction(SettingsRules.NEW_DRAWING, KidGlyph.DRAWING, Kid.Accent) {
            // a canvas the size of the screen, lying down or standing up as the tablet is held (P5)
            val (w, h) = settings.newCanvas(root.width, root.height)
            engine.newDrawing(w, h)
        },
        // M2: a coloring picture (Outline, Color and Background layers), the same size
        HomeAction("New coloring picture", KidGlyph.CRAYON, ColoringGreen) {
            val (w, h) = settings.newCanvas(root.width, root.height) // P5
            engine.coloring.newColoringPicture(w, h)
        },
        // flip book: a new drawing the same size, with Animation Assist on
        HomeAction("New flip book", KidGlyph.FLIP_BOOK, FlipFill) {
            val (w, h) = settings.newCanvas(root.width, root.height) // P5
            engine.flip.startNew { engine.newDrawing(w, h) }
        },
        // M4: scan a paper drawing into a coloring picture (KidScan.kt, ScanScreens.kt)
        HomeAction("Scan a drawing", KidGlyph.SCAN, ScanFill) { engine.scan.start(root.width, root.height) },
        HomeAction("New comic", KidGlyph.COMIC, ComicFill) { engine.comic.choose() }, // M11: comic pages (ComicScreens.kt)
        HomeAction("New character", KidGlyph.CHARACTER, CharacterFill) { engine.character.askSkeleton() }, // M12: a character drawn in parts (CharacterScreens.kt)
    ).filter { SettingsRules.homeShows(it.label, settings.toddler) } // P5: Toddler Setting keeps only New drawing
    BoxWithConstraints(Modifier.fillMaxSize().background(Kid.Paper)) {
        engine.windowSize(constraints.maxWidth, constraints.maxHeight)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 32.dp, vertical = 24.dp)) {
            // polish: the title on its own line, the big buttons below it in as many rows as fit (HomeActions.kt)
            // P5: the gear in the top corner, by the name; both ask for the passcode first
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { HomeTitle(engine.appLabel) { asking = true } }
                GearButton(onClick = { asking = true })
            }
            Spacer(Modifier.height(16.dp))
            HomeActions(actions)
            Spacer(Modifier.height(24.dp))
            val drawings = engine.drawings
            if (drawings.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Tap New drawing to start!", color = Kid.Ink.copy(alpha = 0.6f), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(260.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(drawings, key = { it.dir.path }) { a ->
                        Box { // flip book: a badge on a flip book's card
                            DrawingCard(a, engine.galleryVersion, open = { engine.open(a) }, more = if (SettingsRules.cardMenu(settings.toddler)) ({ menuFor = a }) else null) // P5: no menu with Toddler Setting
                            if (engine.flip.isFlipBookFolder(a.dir.name)) FlipBookBadge(Modifier.align(Alignment.BottomStart))
                            if (engine.comic.isComicFolder(a.dir.name)) ComicBadge(Modifier.align(Alignment.BottomStart)) // M11
                            if (engine.character.isCharacterFolder(a.dir.name)) CharacterBadge(Modifier.align(Alignment.BottomStart)) // M12
                        }
                    }
                }
            }
        }
    }
    menuFor?.let { a ->
        DrawingMenu(
            onCopy = {
                menuFor = null
                engine.duplicate(a)
            },
            onDelete = {
                menuFor = null
                deleting = a
            },
            onClose = { menuFor = null },
            // M15: a new flip book from a copy of its picture (KidFlipFrom.kt); not on a flip book
            onFlipBook = if (FlipEverywhere.menuOffered(engine.flip.isFlipBookFolder(a.dir.name))) {
                {
                    menuFor = null
                    engine.flip.from.fromArtwork(a)
                }
            } else {
                null
            },
        )
    }
    deleting?.let { a ->
        DeleteQuestion(
            onYes = {
                deleting = null
                engine.delete(a)
            },
            onNo = { deleting = null },
        )
    }
    // P3: Tidy up blank drawings, and the door to the full editor (KidDoor.kt)
    if (asking) PasscodeSheet(onRight = { asking = false; grownUps = true }, onCancel = { asking = false }) // P5
    if (grownUps) GrownUpsPanel(settings, onCredits = { grownUps = false; credits = true }, onTidy = { grownUps = false; tidying = true }, onFullEditor = { grownUps = false; KidDoor.full = true }) { grownUps = false }
    if (tidying) TidyBlankFlow(engine) { tidying = false; grownUps = true } // P3
    // polish 2: Back goes back to the grown-ups' panel
    if (credits) KidCredits(engine.appLabel) { credits = false; grownUps = true }
}

/** The app's name; held down for two seconds, it opens the grown-ups' panel. */
@Composable
private fun HomeTitle(title: String, onHeld: () -> Unit) {
    val held by rememberUpdatedState(onHeld)
    Text(
        title,
        color = Kid.Ink,
        fontSize = 40.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        modifier = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val lifted = withTimeoutOrNull(GROWN_UPS_HOLD_MS) {
                    waitForUpOrCancellation()
                    true
                }
                if (lifted == null) held()
            }
        },
    )
}

private const val GROWN_UPS_HOLD_MS = 2000L

/** One drawing: its picture (tap to open, hold for more) and a ⋯ button for more. */
@Composable
private fun DrawingCard(a: Artwork, version: Int, open: () -> Unit, more: (() -> Unit)?) { // P5: no [more] with Toddler Setting
    val picture by produceState<ImageBitmap?>(null, a.dir.path, a.modified, version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                // polish 2 (B14): none yet (never saved with a picture): a plain card, nothing logged
                if (!a.thumbnail.isFile) return@runCatching null
                BitmapFactory.decodeFile(a.thumbnail.path)?.let { b ->
                    // kept turned as the drawing shows (as the full app's gallery has it); one that
                    // isn't (lying the other way from how the drawing shows) turned here
                    val turns = thumbnailTurns(b.width, b.height, a.ratio, a.turns)
                    if (turns == 0) b else android.graphics.Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(90f * turns) }, true)
                }?.asImageBitmap()
            }.getOrNull()
        }
    }
    val tap by rememberUpdatedState(open)
    val hold by rememberUpdatedState(more)
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(24.dp)).background(Color.White)
            .border(2.dp, Kid.Line, RoundedCornerShape(24.dp))
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }, onLongPress = { hold?.invoke() }) },
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { Image(it, contentDescription = "Drawing", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        if (more != null) Box( // P5
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(56.dp).clip(CircleShape).background(Kid.Bar)
                .border(1.5.dp, Kid.Line, CircleShape).clickable(onClickLabel = "More", role = Role.Button, onClick = more),
            contentAlignment = Alignment.Center,
        ) {
            KidIcon(KidGlyph.DOTS, Kid.Ink, Modifier.size(32.dp))
        }
    }
}

/**
 * The quarter turns clockwise a drawing's thumbnail ([width] × [height]) is turned by to show as
 * the drawing does ([ratio], width over height, turned [turns] quarter turns): none when it lies
 * as the drawing shows (the thumbnail is kept turned so), else [turns]. A square one stays.
 */
internal fun thumbnailTurns(width: Int, height: Int, ratio: Float, turns: Int): Int {
    if (width <= 0 || height <= 0 || width == height || ratio == 1f) return 0
    val q = ((turns % 4) + 4) % 4
    if (q % 2 == 0) return 0
    val lying = width > height
    return if (lying == (ratio > 1f)) 0 else q
}

/** What can be done with a drawing: copy it, make a flip book of it (M15, if [onFlipBook]), or delete it (asked first). */
@Composable
internal fun DrawingMenu(onCopy: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit, onFlipBook: (() -> Unit)? = null) {
    KidSheet(onDismiss = onClose) {
        Text("This drawing", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        KidWideButton("Make a copy", KidGlyph.COPY, Kid.Button, Kid.Ink, Modifier.width(300.dp), height = 72.dp, onClick = onCopy)
        if (onFlipBook != null) MakeFlipBookItem(onFlipBook) // M15
        KidWideButton("Delete", KidGlyph.TRASH, Kid.Danger, Color.White, Modifier.width(300.dp), height = 72.dp, onClick = onDelete)
        KidWideButton("Close", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(300.dp), height = 72.dp, onClick = onClose)
    }
}

/** For grown-ups: the pen test, which build this is, and the credits. */
@Composable
private fun GrownUpsPanel(settings: KidSettings, onCredits: () -> Unit, onTidy: () -> Unit, onFullEditor: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    KidSheet(onDismiss = onClose, maxWidth = 960.dp) { // P3: wider, for the row of two more buttons; P5: wider still, settings two to a row
        Text("For grown-ups", color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Version $version", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 15.sp, textAlign = TextAlign.Center)
        // P5: the settings first, then what was here; this part scrolls, Credits and Done stay below it
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            GrownUpsSettings(settings.values, settings::setToddler, settings::setFingerDraws, settings::setLandscapeOnly, settings::setShown) // P5 (SettingsScreens.kt)
            PenTestPanel()
            // P3: tidying and the full editor, a row (so the panel is only a row taller)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KidWideButton("Tidy up blank drawings", null, Kid.Button, Kid.Ink, onClick = onTidy)
                KidWideButton("Open the full editor", null, Kid.Button, Kid.Ink, onClick = onFullEditor)
            }
        }
        // polish 2: Credits and licences beside Done (a row, so the panel is no taller)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KidWideButton("Credits and licences", null, Kid.Button, Kid.Ink, onClick = onCredits)
            KidWideButton("Done", KidGlyph.CLOSE, Kid.Button, Kid.Ink, Modifier.width(160.dp), onClick = onClose)
        }
    }
}
