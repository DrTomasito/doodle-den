package io.github.drtomasito.doodleden

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// Polish round 5: the gear on the home screen, the passcode pad it asks with, the settings in the
// grown-ups' panel, and keeping the app lying down with Landscape only. The composables take plain
// values and lambdas, so the tests can show them.

/** The gear: opens the passcode pad, then the grown-ups' panel. */
@Composable
internal fun GearButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.width(84.dp).height(76.dp).clip(RoundedCornerShape(20.dp)).background(Kid.Button)
            .clickable(role = Role.Button, onClickLabel = "Settings", onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Gear(Kid.Ink, Modifier.size(36.dp))
        Spacer(Modifier.height(2.dp))
        Text("Settings", color = Kid.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A gear drawn in [ink]: eight teeth round a ring. */
@Composable
private fun Gear(ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f
        for (i in 0 until 8) {
            rotate(i * 45f, c) {
                drawRect(ink, Offset(c.x - r * 0.16f, c.y - r), androidx.compose.ui.geometry.Size(r * 0.32f, r * 0.4f))
            }
        }
        drawCircle(ink, r * 0.72f, c)
        drawCircle(Kid.Button, r * 0.30f, c)
    }
}

/**
 * The passcode pad: four dots for the digits typed, 1 to 9 and 0, Delete and Cancel. The right
 * code calls [onRight]; a wrong one shakes the dots, clears them and says "Try again".
 */
@Composable
internal fun PasscodeSheet(onRight: () -> Unit, onCancel: () -> Unit, code: String = PasscodePad.CODE) {
    val pad = remember { PasscodePad(code) }
    // (the pad is plain; this is read so the sheet shows each change)
    var changes by remember { mutableIntStateOf(0) }
    var wrongs by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(wrongs) {
        if (wrongs == 0) return@LaunchedEffect
        shake.animateTo(0f, keyframes {
            durationMillis = 400
            -24f at 50
            24f at 120
            -16f at 200
            16f at 280
            -6f at 340
        })
    }
    fun after(act: () -> Unit) {
        act()
        changes++
        if (pad.wrong) wrongs++
        if (pad.right) onRight()
    }
    KidSheet(onDismiss = onCancel, maxWidth = 520.dp) {
        // (read through [changes], so the sheet shows each change)
        val typed = changes.let { pad.typed.length }
        val wrong = changes.let { pad.wrong }
        Text("For grown-ups", color = Kid.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            if (wrong) "Try again" else "Type the code",
            color = if (wrong) Kid.Danger else Kid.Ink.copy(alpha = 0.7f),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }
                .semantics { contentDescription = "$typed of ${PasscodePad.LENGTH} typed" },
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            for (i in 0 until PasscodePad.LENGTH) {
                val filled = i < typed
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(if (filled) Kid.Ink else Color.Transparent)
                        .border(3.dp, Kid.Ink, CircleShape),
                )
            }
        }
        val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            for (row in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (d in row) PadKey(d.toString()) { after { pad.type(d) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PadKey("Delete", small = true) { after { pad.delete() } }
                PadKey("0") { after { pad.type(0) } }
                PadKey("Cancel", small = true, onClick = onCancel)
            }
        }
    }
}

/** One key of the pad: big, round-cornered, its digit (or a word) in the middle. */
@Composable
private fun PadKey(text: String, small: Boolean = false, size: Dp = 88.dp, onClick: () -> Unit) {
    Box(
        Modifier.width(size * 1.2f).height(size).clip(RoundedCornerShape(22.dp)).background(if (small) Kid.Bar else Kid.Button)
            .border(1.5.dp, Kid.Line, RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Kid.Ink, fontSize = if (small) 18.sp else 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * The settings in the grown-ups' panel: Toddler Setting, Draw with a finger and Landscape only,
 * then a switch for each optional button of the drawing screen (one put away by Toddler Setting
 * shows so, faded).
 */
@Composable
internal fun GrownUpsSettings(
    values: KidSettingsValues,
    onToddler: (Boolean) -> Unit,
    onFinger: (Boolean) -> Unit,
    onLandscape: (Boolean) -> Unit,
    onShown: (DrawingControl, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Pairs(3) { i, m ->
            when (i) {
                0 -> SettingSwitch("Toddler Setting", "Home shows only New drawing and the drawings; fewer buttons", values.toddler, m, onChange = onToddler)
                1 -> SettingSwitch("Draw with a finger", "One finger draws too; two fingers still move and zoom", values.fingerDraws, m, onChange = onFinger)
                else -> SettingSwitch("Landscape only", "The app stays lying down, and new pages are wide", values.landscapeOnly, m, onChange = onLandscape)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Buttons in New drawing", color = Kid.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        val controls = DrawingControl.entries
        Pairs(controls.size) { i, m ->
            val c = controls[i]
            val toddlerHides = values.toddler && c in SettingsRules.TODDLER_HIDES
            SettingSwitch(
                c.label,
                if (toddlerHides) "Put away by Toddler Setting" else c.explain,
                on = c !in values.hidden && !toddlerHides,
                modifier = m,
                enabled = !toddlerHides,
            ) { onShown(c, it) }
        }
    }
}

/** [count] items two to a row, each half the width ([item] given its index and its modifier). */
@Composable
private fun Pairs(count: Int, item: @Composable (Int, Modifier) -> Unit) {
    for (first in 0 until count step 2) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item(first, Modifier.weight(1f))
            if (first + 1 < count) item(first + 1, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        }
    }
}

/** One setting: its name and a line saying what it does, and a switch; the whole row toggles it. */
@Composable
internal fun SettingSwitch(title: String, explain: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(20.dp)).background(Color.White)
            .border(1.5.dp, Kid.Line, RoundedCornerShape(20.dp))
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Kid.Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(explain, color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = on,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Kid.Accent),
        )
    }
}

/** With [on], the app is kept lying down (either way up, by the tablet's sensor); else it turns with the tablet. */
@Composable
internal fun KeepLandscape(on: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    LaunchedEffect(on) {
        activity.requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
