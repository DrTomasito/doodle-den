package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Polish round 1: the coloring bar as a column (tablet lying down) and as a strip (upright): every button there, big enough, on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp")
class ColoringStripTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<ColoringLayer>()
    private var fills = 0
    private var switches = 0

    private fun show(horizontal: Boolean) {
        compose.setContent {
            // (the drawing screen's own padding, 12dp each side)
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = if (horizontal) Alignment.BottomCenter else Alignment.CenterEnd) {
                ColoringPanel(
                    current = ColoringLayer.COLOR,
                    hidden = emptySet(),
                    filling = false,
                    stayInside = true,
                    paint = Color.Red,
                    onPick = { picked += it },
                    onEye = {},
                    onFill = { fills++ },
                    onStayInside = { switches++ },
                    horizontal = horizontal,
                )
            }
        }
    }

    private fun SemanticsNodeInteraction.bigAndOnScreen(name: String) {
        assertIsDisplayed()
        assertWidthIsAtLeast(56.dp)
        assertHeightIsAtLeast(56.dp)
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val box = fetchSemanticsNode().boundsInRoot
        assertTrue("$name on the screen: $box in $screen", box.left >= screen.left - 0.5f && box.right <= screen.right + 0.5f)
    }

    private fun everyButtonIsThere() {
        for (layer in ColoringLayer.entries) {
            compose.onNodeWithText(layer.label).bigAndOnScreen(layer.label)
            compose.onNodeWithContentDescription("Hide ${layer.label}").bigAndOnScreen("eye of ${layer.label}")
        }
        compose.onNodeWithText("Fill").bigAndOnScreen("Fill")
        compose.onNodeWithText("Stay inside").bigAndOnScreen("Stay inside")
        compose.onNodeWithText("Outline").performClick()
        compose.onNodeWithText("Fill").performClick()
        compose.onNodeWithText("Stay inside").performClick()
        assertEquals(listOf(ColoringLayer.OUTLINE), picked)
        assertEquals(1 to 1, fills to switches)
    }

    @Test
    fun theStripFitsAnUpright800dpScreen() {
        show(horizontal = true)
        everyButtonIsThere()
    }

    @Test
    @Config(qualifiers = "w1400dp-h900dp")
    fun theColumnShowsEveryButtonLyingDown() {
        show(horizontal = false)
        everyButtonIsThere()
    }
}
