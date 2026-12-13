package io.github.drtomasito.doodleden

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** The test's activity made known to Robolectric's package manager (the app's manifest doesn't list it). */
class TestActivityKnown : TestWatcher() {
    override fun starting(description: Description) {
        val app = RuntimeEnvironment.getApplication()
        val info = ActivityInfo().apply {
            name = ComponentActivity::class.java.name
            packageName = app.packageName
            applicationInfo = app.applicationInfo
        }
        Shadows.shadowOf(app.packageManager).addOrUpdateActivity(info)
    }
}

/** The kid screens' pieces that need no engine: shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class KidScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun tappingASwatchPicksItsColour() {
        val picked = mutableListOf<Int>()
        compose.setContent {
            ColorBar(KidPalette, recent = listOf(0x123456), current = 0xEF4444, onPick = { picked += it }, onMore = {})
        }
        compose.onNodeWithContentDescription("Color red").assertIsSelected()
        compose.onNodeWithContentDescription("Color green").assertIsNotSelected()
        compose.onNodeWithContentDescription("Color green").performClick()
        compose.onNodeWithContentDescription("Color recent 1").performClick()
        assertEquals(listOf(0x37B24D, 0x123456), picked)
    }

    @Test
    fun moreOpensMoreColors() {
        var more = 0
        compose.setContent {
            ColorBar(KidPalette, recent = emptyList(), current = 0, onPick = {}, onMore = { more++ }, oneRow = false)
        }
        compose.onNodeWithText("More").performClick()
        assertEquals(1, more)
    }

    @Test
    fun deletingAsksFirst() {
        var yes = 0
        var no = 0
        compose.setContent { DeleteQuestion(onYes = { yes++ }, onNo = { no++ }) }
        compose.onNodeWithText("Delete this drawing?").assertExists()
        compose.onNodeWithText("No").performClick()
        assertEquals(0 to 1, yes to no)
        compose.onNodeWithText("Yes").performClick()
        assertEquals(1 to 1, yes to no)
    }

    @Test
    fun theDrawingMenuOffersCopyAndDelete() {
        val did = mutableListOf<String>()
        compose.setContent { DrawingMenu(onCopy = { did += "copy" }, onDelete = { did += "delete" }, onClose = { did += "close" }) }
        compose.onNodeWithText("Make a copy").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("copy", "delete", "close"), did)
    }

    @Test
    fun whileErasingWhiteIsNotChosen() {
        compose.setContent {
            ColorBar(KidPalette, recent = listOf(0xFFFFFF), current = chosenSwatch(erasing = true, color = 0xFFFFFF), onPick = {}, onMore = {})
        }
        compose.onNodeWithContentDescription("Color white").assertIsNotSelected()
        compose.onNodeWithContentDescription("Color recent 1").assertIsNotSelected()
    }

    /** A pen's tap (and most fingers') moves a few pixels between down and up: the button on a panel still takes it. */
    @Test
    fun aTapThatDriftsALittleStillPressesAButtonOnAPanel() {
        var taps = 0
        compose.setContent {
            KidPanel { KidToolButton("Marker", KidGlyph.MARKER) { taps++ } }
        }
        compose.onNodeWithText("Marker").performTouchInput {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(2f, -4f))
            up()
        }
        compose.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun theMoreTrayPicksABrushAndShowsTheOnePainting() {
        val picked = mutableListOf<String>()
        compose.setContent {
            MoreBrushes(
                brushes = KidBrushes.MORE,
                available = { it.id != "flowers" },
                current = "chalk",
                paint = Color.Red,
                onPick = { picked += it.id },
                onClose = { picked += "close" },
            )
        }
        compose.onNodeWithText("Chalk").assertIsSelected()
        compose.onNodeWithText("Watercolor").assertIsNotSelected()
        compose.onNodeWithText("Watercolor").performClick()
        // one the library lacks does nothing
        compose.onNodeWithText("Flowers").performClick()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("watercolor", "close"), picked)
    }

    @Test
    fun theEyeHidesThenShows() {
        var trays by mutableStateOf(true)
        compose.setContent { TraysButton(trays) { trays = !trays } }
        compose.onNodeWithText("Hide").performClick()
        compose.onNodeWithText("Show").assertExists()
        compose.onNodeWithText("Show").performClick()
        compose.onNodeWithText("Hide").assertExists()
        assertEquals(true, trays)
    }

    @Test
    fun aFadedButtonDoesNothing() {
        var taps = 0
        compose.setContent { KidToolButton("Undo", KidGlyph.UNDO, enabled = false) { taps++ } }
        compose.onNodeWithText("Undo").performClick()
        assertEquals(0, taps)
    }
}
