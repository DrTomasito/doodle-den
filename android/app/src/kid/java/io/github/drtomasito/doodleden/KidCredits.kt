package io.github.drtomasito.doodleden

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Polish round 2: "Credits and licences", for grown-ups (from the grown-ups' panel on the home
// screen). What the app is built on, then every licence text: the kid edition's own additions
// (assets/kid-licenses.txt, in the kid flavour), then what ProCraft's settings page shows (the
// Inter font, the Lucide icons and assets/licenses.txt, written by ProCraft's tools/licenses.py).

internal object Credits {
    const val PROCRAFT_URL = "https://github.com/bearcraft-studios/procraft"
    const val SOURCE_URL = "https://github.com/DrTomasito/doodle-den"

    /** The kid edition's own additions, shown first. */
    const val KID_ASSET = "kid-licenses.txt"

    /** What the app is built on, in one plain paragraph, with the app's name as the tablet shows it ([appName]). */
    fun intro(appName: String): String =
        "$appName is built on ProCraft ($PROCRAFT_URL), an open-source painting app, under the MIT License " +
            "or the Apache License 2.0 (MIT OR Apache-2.0). It is not made by, or affiliated with, ProCraft's makers. " +
            "The source code of $appName is at $SOURCE_URL."

    /** [text] split into paragraphs (at each blank line), as ProCraft's own Licenses screen shows it. */
    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").split(GAP).map { it.trimEnd() }.filter { it.isNotBlank() }

    /** Every licence text, the kid edition's first, as one text; [asset] reads an asset ("" if it isn't there). */
    fun licenceText(asset: (String) -> String): String =
        asset(KID_ASSET).trim() + GAP +
            // as ProCraft's settings page has them (SettingsActivity's Licences)
            "The interface font is Inter, by The Inter Project Authors, under the SIL Open Font License 1.1." + GAP +
            asset("fonts/Inter-OFL.txt").trim() + GAP +
            "The app keeps Lucide icons (lucide.dev), by Lucide Icons and Contributors, under the ISC License." + GAP +
            asset("icons/LICENSE-lucide.txt").trim() + GAP + asset("licenses.txt")

    /** The licence texts as paragraphs, read from the app's assets. Slow (about 350 KB): off the main thread. */
    fun load(context: Context): List<String> {
        fun asset(name: String) = runCatching { context.assets.open(name).bufferedReader().use { it.readText() } }.getOrDefault("")
        return paragraphs(licenceText(::asset))
    }

    /** The app's version as installed ("?" if it can't be read). */
    fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

    private const val GAP = "\n\n"
}

/** The credits screen, its licence texts read off the main thread. Back (the button or the system's) closes it. */
@Composable
internal fun KidCredits(appName: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { Credits.version(context) }
    val paragraphs by produceState<List<String>?>(null) {
        value = withContext(Dispatchers.IO) { Credits.load(context.applicationContext) }
    }
    CreditsScreen(appName, version, paragraphs, onBack)
}

/**
 * Credits and licences, full screen: [appName] and [version], what it is built on, then the
 * licence texts ([paragraphs], none while they load) in a list that only lays out what shows.
 */
@Composable
internal fun CreditsScreen(appName: String, version: String, paragraphs: List<String>?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Kid.Paper).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            KidWideButton("Back", KidGlyph.CLOSE, Kid.Button, Kid.Ink, height = 64.dp, onClick = onBack)
            Spacer(Modifier.width(20.dp))
            Text("Credits and licences", color = Kid.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "about") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        Text(appName, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text("Version $version", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 16.sp)
                        Text(Credits.intro(appName), color = Kid.Ink, fontSize = 18.sp, lineHeight = 26.sp)
                    }
                }
                if (paragraphs == null) {
                    item(key = "loading") { Text("Loading…", color = Kid.Ink.copy(alpha = 0.6f), fontSize = 16.sp) }
                } else {
                    items(paragraphs) { p -> Text(p, color = Kid.Ink.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 18.sp) }
                }
            }
        }
    }
}
