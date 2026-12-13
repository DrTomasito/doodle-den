package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 2: the coloring picture's layer bar, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class ColoringPanelTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<ColoringLayer>()
    private val eyes = mutableListOf<ColoringLayer>()
    private var fills = 0
    private var switches = 0

    private fun show(current: ColoringLayer?, hidden: Set<ColoringLayer> = emptySet(), filling: Boolean = false, stayInside: Boolean = true) {
        compose.setContent {
            ColoringPanel(
                current = current,
                hidden = hidden,
                filling = filling,
                stayInside = stayInside,
                paint = Color.Red,
                onPick = { picked += it },
                onEye = { eyes += it },
                onFill = { fills++ },
                onStayInside = { switches++ },
            )
        }
    }

    @Test
    fun theCurrentLayerIsHighlightedAndEachButtonPicksItsLayer() {
        show(ColoringLayer.COLOR)
        compose.onNodeWithText("Color").assertIsSelected()
        compose.onNodeWithText("Outline").assertIsNotSelected()
        compose.onNodeWithText("Background").assertIsNotSelected()
        compose.onNodeWithText("Outline").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithText("Color").performClick()
        assertEquals(listOf(ColoringLayer.OUTLINE, ColoringLayer.BACKGROUND, ColoringLayer.COLOR), picked)
    }

    @Test
    fun eachEyeHidesOrShowsItsLayer() {
        show(ColoringLayer.OUTLINE, hidden = setOf(ColoringLayer.BACKGROUND))
        compose.onNodeWithContentDescription("Hide Outline").performClick()
        compose.onNodeWithContentDescription("Hide Color").performClick()
        compose.onNodeWithContentDescription("Show Background").performClick()
        compose.onNodeWithContentDescription("Hide Background").assertDoesNotExist()
        assertEquals(listOf(ColoringLayer.OUTLINE, ColoringLayer.COLOR, ColoringLayer.BACKGROUND), eyes)
    }

    @Test
    fun onOutlineThereIsNoFillAndNoStayInside() {
        show(ColoringLayer.OUTLINE)
        compose.onNodeWithText("Fill").assertDoesNotExist()
        compose.onNodeWithText("Stay inside").assertDoesNotExist()
    }

    @Test
    fun onColorFillAndStayInsideShowAndWork() {
        show(ColoringLayer.COLOR, filling = true, stayInside = true)
        compose.onNodeWithText("Fill").assertIsSelected()
        // polish: while filling, only Fill shows as the tool in use
        compose.onNodeWithText("Stay inside").assertIsNotSelected()
        compose.onNodeWithText("Fill").performClick()
        compose.onNodeWithText("Stay inside").performClick()
        assertEquals(1 to 1, fills to switches)
    }

    @Test
    fun stayInsideOffShowsUnselected() {
        show(ColoringLayer.COLOR, filling = false, stayInside = false)
        compose.onNodeWithText("Fill").assertIsNotSelected()
        compose.onNodeWithText("Stay inside").assertIsNotSelected()
    }

    @Test
    fun onBackgroundThereIsFillButNoStayInside() {
        show(ColoringLayer.BACKGROUND)
        compose.onNodeWithText("Fill").assertExists()
        compose.onNodeWithText("Stay inside").assertDoesNotExist()
    }

    @Test
    fun theBarFollowsTheLayerAsItChanges() {
        var current by mutableStateOf<ColoringLayer?>(ColoringLayer.OUTLINE)
        compose.setContent {
            ColoringPanel(
                current = current,
                hidden = emptySet(),
                filling = false,
                stayInside = true,
                paint = Color.Red,
                onPick = { current = it },
                onEye = {},
                onFill = {},
                onStayInside = {},
            )
        }
        compose.onNodeWithText("Fill").assertDoesNotExist()
        compose.onNodeWithText("Color").performClick()
        compose.onNodeWithText("Color").assertIsSelected()
        compose.onNodeWithText("Stay inside").assertExists()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithText("Stay inside").assertDoesNotExist()
        compose.onNodeWithText("Fill").assertExists()
    }
}
