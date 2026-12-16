package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 8: the Sketch layer's button on the coloring bar, the bar on a short screen, and the colours while sketching. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp")
class SketchLayerTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<ColoringLayer>()
    private val eyes = mutableListOf<ColoringLayer>()

    private fun show(current: ColoringLayer?, layers: List<ColoringLayer> = ColoringLayer.entries, height: Int? = null) {
        compose.setContent {
            val box = if (height != null) Modifier.fillMaxWidth().height(height.dp) else Modifier.fillMaxWidth()
            Box(box, contentAlignment = Alignment.CenterEnd) {
                ColoringPanel(
                    current = current,
                    hidden = emptySet(),
                    filling = false,
                    stayInside = true,
                    paint = Color.Red,
                    onPick = { picked += it },
                    onEye = { eyes += it },
                    onFill = {},
                    onStayInside = {},
                    layers = layers,
                )
            }
        }
    }

    @Test
    fun theSketchButtonIsBetweenOutlineAndColorAndPicksItsLayer() {
        show(ColoringLayer.SKETCH)
        compose.onNodeWithText("Sketch").assertIsSelected()
        compose.onNodeWithText("Outline").assertIsNotSelected()
        // drawn on only: no Fill, no Stay inside
        compose.onNodeWithText("Fill").assertDoesNotExist()
        compose.onNodeWithText("Stay inside").assertDoesNotExist()
        compose.onNodeWithText("Outline").performClick()
        compose.onNodeWithText("Sketch").performClick()
        compose.onNodeWithContentDescription("Hide Sketch").performClick()
        assertEquals(listOf(ColoringLayer.OUTLINE, ColoringLayer.SKETCH), picked)
        assertEquals(listOf(ColoringLayer.SKETCH), eyes)
        val top = { text: String -> compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(true, top("Outline") < top("Sketch") && top("Sketch") < top("Color") && top("Color") < top("Background"))
    }

    @Test
    fun aPictureWithoutItsSketchShowsThreeButtons() {
        show(ColoringLayer.COLOR, layers = listOf(ColoringLayer.OUTLINE, ColoringLayer.COLOR, ColoringLayer.BACKGROUND))
        compose.onNodeWithText("Sketch").assertDoesNotExist()
        compose.onNodeWithContentDescription("Hide Sketch").assertDoesNotExist()
        compose.onNodeWithText("Color").assertIsSelected()
    }

    private fun SemanticsNodeInteraction.shownAndBigEnough() {
        assertIsDisplayed()
        assertHeightIsAtLeast(56.dp)
    }

    @Test
    fun onAShortScreenEveryButtonStillShowsAndIsBigEnough() {
        // a small tablet lying down, with the size slider on its own row: about 440dp beside the canvas
        show(ColoringLayer.COLOR, height = 440)
        for (layer in ColoringLayer.entries) {
            compose.onNodeWithText(layer.label).shownAndBigEnough()
            compose.onNodeWithContentDescription("Hide ${layer.label}").shownAndBigEnough()
        }
        compose.onNodeWithText("Fill").shownAndBigEnough()
        compose.onNodeWithText("Stay inside").shownAndBigEnough()
    }

    @Test
    fun whileSketchingTheColoursDimWithTheBlueShownOverThem() {
        var notes = 0
        compose.setContent {
            SketchColors(sketching = true, onNote = { notes++ }) { Text("the colours") }
        }
        compose.onNodeWithText("the colours").assertExists()
        compose.onNodeWithContentDescription("Sketch lines are light blue").assertIsDisplayed().performClick()
        assertEquals(1, notes)
    }

    @Test
    fun otherwiseTheColoursShowAsEver() {
        compose.setContent {
            SketchColors(sketching = false, onNote = {}) { Text("the colours") }
        }
        compose.onNodeWithText("the colours").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sketch lines are light blue").assertDoesNotExist()
    }
}
