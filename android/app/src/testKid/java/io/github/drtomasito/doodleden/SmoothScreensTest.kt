package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** M10: the flip book's settings with Smooth (Off, A little, A lot), shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class SmoothScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun theSettingsOfferSmooth() {
        val did = mutableListOf<Any>()
        compose.setContent {
            FlipSettingsPanel(
                pingPong = false, speed = FlipSpeed.NORMAL, onion = OnionSkin.OFF,
                onPingPong = { did += it }, onSpeed = { did += it }, onOnion = { did += it }, onDone = { did += "done" },
                smooth = Smooth.LITTLE, onSmooth = { did += it },
            )
        }
        compose.onNodeWithText("Smooth").performScrollTo().assertExists()
        // the onion skin's choices first, then Smooth's (the same words)
        val offs = compose.onAllNodesWithText("Off")
        val littles = compose.onAllNodesWithText("A little")
        val lots = compose.onAllNodesWithText("A lot")
        offs[0].assertIsSelected()
        offs[1].assertIsNotSelected()
        littles[0].assertIsNotSelected()
        littles[1].assertIsSelected()
        lots[1].assertIsNotSelected()
        lots[1].performScrollTo().performClick()
        offs[1].performScrollTo().performClick()
        compose.onNodeWithText("Done").performScrollTo().performClick()
        assertEquals(listOf(Smooth.LOT, Smooth.OFF, "done"), did)
    }

    @Test
    fun withoutSmoothThereIsNoRow() {
        compose.setContent {
            FlipSettingsPanel(
                pingPong = true, speed = FlipSpeed.SLOW, onion = OnionSkin.LOT,
                onPingPong = {}, onSpeed = {}, onOnion = {}, onDone = {},
            )
        }
        compose.onNodeWithText("Smooth").assertDoesNotExist()
        assertEquals(1, compose.onAllNodesWithText("A lot").fetchSemanticsNodes().size)
    }
}
