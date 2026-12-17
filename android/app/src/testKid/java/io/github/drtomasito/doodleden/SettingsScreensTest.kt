package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** P5: the passcode pad, the settings in the grown-ups' panel, and keeping them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class SettingsScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun typing1111OnThePadOpens() {
        var right = 0
        var cancelled = 0
        compose.setContent { PasscodeSheet(onRight = { right++ }, onCancel = { cancelled++ }) }
        compose.onNodeWithText("Type the code").assertExists()
        repeat(4) { compose.onNodeWithText("1").performClick() }
        compose.waitForIdle()
        assertEquals(1, right)
        assertEquals(0, cancelled)
    }

    @Test
    fun aWrongCodeSaysTryAgainAndCancelCloses() {
        var right = 0
        var cancelled = 0
        compose.setContent { PasscodeSheet(onRight = { right++ }, onCancel = { cancelled++ }) }
        for (d in listOf("2", "5", "8", "0")) compose.onNodeWithText(d).performClick()
        compose.onNodeWithText("Try again").assertExists()
        compose.onNodeWithText("Delete").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, right)
        assertEquals(1, cancelled)
    }

    @Test
    fun theSwitchesShowAndTurn() {
        var values by mutableStateOf(KidSettingsValues())
        compose.setContent {
            GrownUpsSettings(
                values,
                onToddler = { values = values.copy(toddler = it) },
                onFinger = { values = values.copy(fingerDraws = it) },
                onLandscape = { values = values.copy(landscapeOnly = it) },
                onShown = { c, on -> values = values.copy(hidden = if (on) values.hidden - c else values.hidden + c) },
            )
        }
        compose.onNodeWithText("Toddler Setting").assertIsOff()
        compose.onNodeWithText("Draw with a finger").assertIsOff()
        compose.onNodeWithText("Landscape only").assertIsOff()
        compose.onNodeWithText("Buttons in New drawing").assertExists()
        for (c in DrawingControl.entries) compose.onNodeWithText(c.label).assertIsOn()

        compose.onNodeWithText("Draw with a finger").performClick()
        assertTrue(values.fingerDraws)
        compose.onNodeWithText("History").performClick()
        assertEquals(setOf(DrawingControl.HISTORY), values.hidden)
        compose.onNodeWithText("History").assertIsOff()

        // Toddler Setting: the controls it puts away show so, and can't be turned
        compose.onNodeWithText("Toddler Setting").performClick()
        assertTrue(values.toddler)
        compose.onNodeWithText("More colors").assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText("Size slider").assertIsOn()
    }

    @Test
    fun theSettingsAreKeptAndTheFingerSwitchIsTold() {
        val app = RuntimeEnvironment.getApplication()
        val told = mutableListOf<Boolean>()
        val first = KidSettings(app) { told += it }
        assertFalse(first.values.toddler)
        first.setToddler(true)
        first.setLandscapeOnly(true)
        first.setFingerDraws(true)
        first.setShown(DrawingControl.SAVE_PHOTOS, false)
        assertEquals(listOf(true), told)
        assertEquals(2400 to 1600, first.newCanvas(1600, 2400))

        val again = KidSettings(app) { told += it }
        assertEquals(KidSettingsValues(toddler = true, fingerDraws = true, landscapeOnly = true, hidden = setOf(DrawingControl.SAVE_PHOTOS)), again.values)
        again.applyFinger()
        assertEquals(listOf(true, true), told)
        assertFalse(again.shows(DrawingControl.SAVE_PHOTOS))
    }
}
