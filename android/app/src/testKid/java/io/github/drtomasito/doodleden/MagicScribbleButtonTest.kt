package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 7: the Magic! button in the coloring picture's bar, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class MagicScribbleButtonTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private var magics = 0

    /** The layer shown: changed by a test as it goes (the content is set once a test). */
    private var current by mutableStateOf<ColoringLayer?>(null)

    private fun show(layer: ColoringLayer?, horizontal: Boolean = false, magic: Boolean = true) {
        current = layer
        compose.setContent {
            ColoringPanel(
                current = current,
                hidden = emptySet(),
                filling = false,
                stayInside = true,
                paint = Color.Red,
                onPick = {},
                onEye = {},
                onFill = {},
                onStayInside = {},
                horizontal = horizontal,
                onMagic = if (magic) ({ magics++ }) else null,
            )
        }
    }

    private fun bigAndTapped() {
        val button = compose.onNodeWithText("Magic!")
        button.assertIsDisplayed()
        button.assertWidthIsAtLeast(56.dp)
        button.assertHeightIsAtLeast(56.dp)
        button.performClick()
        // a pen's tap drifts a few pixels: still a tap
        button.performTouchInput {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(2f, -1f))
            up()
        }
        assertEquals(2, magics)
    }

    @Test
    fun onColorMagicShowsBigAndEachTapAsksForIt() {
        show(ColoringLayer.COLOR)
        bigAndTapped()
    }

    @Test
    fun onTheUprightStripMagicShowsToo() {
        show(ColoringLayer.COLOR, horizontal = true)
        bigAndTapped()
    }

    @Test
    fun onOutlineAndBackgroundThereIsNoMagic() {
        show(ColoringLayer.OUTLINE)
        compose.onNodeWithText("Magic!").assertDoesNotExist()
        for (layer in listOf(ColoringLayer.BACKGROUND, null, ColoringLayer.COLOR, ColoringLayer.OUTLINE)) {
            current = layer
            compose.waitForIdle()
            if (layer == ColoringLayer.COLOR) compose.onNodeWithText("Magic!").assertExists() else compose.onNodeWithText("Magic!").assertDoesNotExist()
        }
    }

    @Test
    fun withoutACallThereIsNoMagic() {
        show(ColoringLayer.COLOR, magic = false)
        compose.onNodeWithText("Magic!").assertDoesNotExist()
        compose.onNodeWithText("Stay inside").assertExists()
    }
}
