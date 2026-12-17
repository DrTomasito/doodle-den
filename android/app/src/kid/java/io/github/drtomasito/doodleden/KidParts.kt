package io.github.drtomasito.doodleden

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// The kid screens' shared pieces: colours, big buttons, panels, the colour bar, the size slider
// and the questions asked over everything. Each takes plain values and callbacks, so it can be
// shown and tested without the engine.

internal object Kid {
    val Paper = Color(0xFFFFF8E7)
    val Ink = Color(0xFF2B2B2B)
    val Accent = Color(0xFF2F6FDE)
    val Danger = Color(0xFFE5484D)
    val Button = Color(0xFFF1ECE2)
    val Bar = Color(0xF0FFFBF2)
    val Line = Color(0x1F000000)
    val Surround = Color(0xFF5A5650)
}

/** The swatches on the drawing screen, as sRGB 0xRRGGBB: friendly, bright, with skin tones. */
internal val KidPalette: List<Pair<Int, String>> = listOf(
    0x1E1E1E to "black",
    0xFFFFFF to "white",
    0xFCD9B8 to "light skin",
    0xD9A066 to "tan",
    0x7A4A2A to "brown",
    0xEF4444 to "red",
    0xFF8A1F to "orange",
    0xFFD43B to "yellow",
    0x37B24D to "green",
    0x4DABF7 to "sky blue",
    0x2F5FD0 to "blue",
    0x8E5CE6 to "purple",
    0xF06595 to "pink",
)

internal fun rgbColor(rgb: Int): Color = Color(0xFF000000 or (rgb.toLong() and 0xFFFFFF))

/** Whether two colours are the same to the eye (a colour sent through the canvas's space comes back a step or two off). */
internal fun sameColor(a: Int, b: Int): Boolean {
    fun near(shift: Int) = kotlin.math.abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF)) <= 3
    return near(16) && near(8) && near(0)
}

/** The colour the swatches show as chosen: none while [erasing] (no swatch is), else [color]. */
internal fun chosenSwatch(erasing: Boolean, color: Int): Int? = if (erasing) null else color

/** Whether the swatch of [rgb] shows as chosen when [current] is (none: no swatch does). */
internal fun swatchChosen(rgb: Int, current: Int?): Boolean = current != null && sameColor(rgb, current)

/**
 * Takes every touch on it, so none goes through to the canvas under it. Being touched is enough for
 * that: nothing is consumed here, since a button inside gives its tap up when a move it is
 * following is consumed (a pen's tap, and most fingers', moves a little between down and up).
 */
internal fun Modifier.takesTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/** A rounded, nearly solid panel over the canvas. */
@Composable
internal fun KidPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(26.dp)).background(Kid.Bar).border(1.5.dp, Kid.Line, RoundedCornerShape(26.dp))
            .takesTouches().padding(8.dp),
    ) { content() }
}

/** A big button: a picture over a short label, [selected] filled with the accent, [enabled] or faded. */
@Composable
internal fun KidToolButton(
    label: String,
    glyph: KidGlyph,
    modifier: Modifier = Modifier,
    paint: Color = Kid.Ink,
    selected: Boolean = false,
    enabled: Boolean = true,
    width: Dp = 84.dp,
    height: Dp = 76.dp,
    onClick: () -> Unit,
) {
    // a longer label a little smaller, to fit the button
    val labelSize = if (label.length > 8) 13.sp else 15.sp
    val fill = if (selected) Kid.Accent else Kid.Button
    val ink = if (selected) Color.White else Kid.Ink
    val isOn = selected
    Column(
        modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).background(fill)
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KidIcon(glyph, if (selected) Kid.Ink else ink, Modifier.size(height * 0.5f), paint)
        Spacer(Modifier.height(2.dp))
        Text(label, color = ink, fontSize = labelSize, fontWeight = FontWeight.SemiBold, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A wide button with a picture and a label beside it. */
@Composable
internal fun KidWideButton(
    label: String,
    glyph: KidGlyph?,
    fill: Color,
    text: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 64.dp,
    paint: Color = text,
    onClick: () -> Unit,
) {
    Row(
        modifier.height(height).clip(RoundedCornerShape(22.dp)).background(fill)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            KidIcon(glyph, text, Modifier.size(height * 0.55f), paint)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, color = text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A colour to tap: a circle, ringed when it is the one painting. */
@Composable
internal fun Swatch(rgb: Int, name: String, chosen: Boolean, size: Dp, onPick: (Int) -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(rgbColor(rgb))
            .border(if (chosen) 5.dp else 2.dp, if (chosen) Kid.Accent else Kid.Ink.copy(alpha = 0.25f), CircleShape)
            .clickable(role = Role.Button) { onPick(rgb) }
            .semantics {
                contentDescription = "Color $name"
                selected = chosen
            },
    )
}

/**
 * The colour bar: the swatches of [palette], then the [recent] colours (up to [recentSlots], the
 * empty places shown faint) and More colors. On one row if [oneRow], else the recent colours and
 * More colors on a second.
 */
@Composable
internal fun ColorBar(
    palette: List<Pair<Int, String>>,
    recent: List<Int>,
    current: Int?,
    onPick: (Int) -> Unit,
    onMore: () -> Unit,
    swatch: Dp = 52.dp,
    oneRow: Boolean = true,
    recentSlots: Int = RecentColors.DEFAULT_MAX,
    showRecent: Boolean = true, // P5: a grown-up's settings may put the recent colours away
    showMore: Boolean = true, // P5: and More colors
) {
    val gap = 8.dp
    val swatches = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            for ((rgb, name) in palette) Swatch(rgb, name, swatchChosen(rgb, current), swatch, onPick)
        }
    }
    val rest = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            if (showRecent) Text("Recent", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) // P5
            val small = swatch * 0.85f
            for (i in 0 until if (showRecent) recentSlots else 0) { // P5
                val rgb = recent.getOrNull(i)
                if (rgb != null) {
                    Swatch(rgb, "recent ${i + 1}", swatchChosen(rgb, current), small, onPick)
                } else {
                    Box(Modifier.size(small).border(2.dp, Kid.Ink.copy(alpha = 0.12f), CircleShape))
                }
            }
            if (showMore) KidToolButton("More", KidGlyph.MORE_COLORS, width = 76.dp, height = swatch + 12.dp, onClick = onMore) // P5
        }
    }
    val anyRest = showRecent || showMore // P5: neither, the swatches alone
    if (oneRow) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            swatches()
            if (anyRest) Box(Modifier.width(2.dp).height(swatch).background(Kid.Line))
            if (anyRest) rest()
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            swatches()
            if (anyRest) rest()
        }
    }
}

/**
 * A big slider, 0..1: a thick track and a round handle to drag, or tap anywhere on it. [onChange]
 * hears each value as it moves.
 */
@Composable
internal fun KidSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, tint: Color = Kid.Accent) {
    val change by rememberUpdatedState(onChange)
    val handle = 34.dp
    val handlePx = with(LocalDensity.current) { handle.toPx() }
    Canvas(
        modifier.height(56.dp).semantics { contentDescription = "Size" }.pointerInput(Unit) {
            fun at(x: Float): Float {
                val span = (size.width - handlePx).coerceAtLeast(1f)
                return ((x - handlePx / 2f) / span).coerceIn(0f, 1f)
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                change(at(down.position.x))
                drag(down.id) { c ->
                    c.consume()
                    change(at(c.position.x))
                }
            }
        },
    ) {
        val r = handlePx / 2f
        val y = size.height / 2f
        val track = 12.dp.toPx()
        val x = r + value.coerceIn(0f, 1f) * (size.width - handlePx)
        drawRoundRect(Kid.Ink.copy(alpha = 0.15f), Offset(r, y - track / 2f), Size(size.width - handlePx, track), CornerRadius(track / 2f))
        drawRoundRect(tint, Offset(r, y - track / 2f), Size(x - r, track), CornerRadius(track / 2f))
        drawCircle(Color.White, r, Offset(x, y))
        drawCircle(tint, r, Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
    }
}

/** The size control: a live dot as wide as the brush paints ([dotWidth]), in [color], beside the slider. */
@Composable
internal fun SizeControl(value: Float, dotWidth: Dp, color: Color, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(dotWidth.coerceIn(4.dp, 48.dp)).clip(CircleShape).background(color)
                        .border(1.dp, Kid.Ink.copy(alpha = 0.3f), CircleShape),
                )
            }
            Text("Size", color = Kid.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        KidSlider(value, onChange, Modifier.weight(1f), tint = Kid.Accent)
    }
}

/** A question or a panel over everything: the screen dimmed behind a rounded card; Back or a tap outside closes it. */
@Composable
internal fun KidSheet(onDismiss: () -> Unit, modifier: Modifier = Modifier, maxWidth: Dp = 560.dp, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClickLabel = "Close", role = Role.Button, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier.widthIn(max = maxWidth).padding(24.dp).clip(RoundedCornerShape(32.dp)).background(Kid.Paper)
                .takesTouches().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            content = content,
        )
    }
}

/** "Delete this drawing?" with a big Yes and No. */
@Composable
internal fun DeleteQuestion(onYes: () -> Unit, onNo: () -> Unit) {
    KidSheet(onDismiss = onNo) {
        KidIcon(KidGlyph.TRASH, Kid.Danger, Modifier.size(64.dp))
        Text("Delete this drawing?", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            KidWideButton("Yes", null, Kid.Danger, Color.White, Modifier.width(160.dp), height = 72.dp, onClick = onYes)
            KidWideButton("No", null, Kid.Button, Kid.Ink, Modifier.width(160.dp), height = 72.dp, onClick = onNo)
        }
    }
}

/** A short message at the bottom of the screen, gone after a few seconds. */
@Composable
internal fun KidMessage(text: String?, onGone: () -> Unit, modifier: Modifier = Modifier) {
    if (text == null) return
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(text) {
        delay(2800)
        gone()
    }
    Box(modifier.fillMaxSize().padding(bottom = 140.dp), contentAlignment = Alignment.BottomCenter) {
        Text(
            text,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE62B2B2B)).padding(horizontal = 28.dp, vertical = 16.dp),
        )
    }
}

/** Something under way ([text]): the screen dimmed, and every touch held off meanwhile. */
@Composable
internal fun KidBusy(text: String) {
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).takesTouches(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = Kid.Ink,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(Kid.Paper).padding(horizontal = 32.dp, vertical = 20.dp),
        )
    }
}

/** The width class of a screen [width] wide: whether the colours fit on one row with the brush rail. */
internal fun colorsOnOneRow(width: Dp): Boolean = width >= 1180.dp

/** How big the swatches can be across [width] in a row of [count], between [min] and [max]. */
internal fun swatchSize(width: Dp, count: Int, min: Dp = 40.dp, max: Dp = 56.dp): Dp =
    ((width - 8.dp * (count - 1).coerceAtLeast(0)) / count.coerceAtLeast(1)).coerceIn(min, max)
