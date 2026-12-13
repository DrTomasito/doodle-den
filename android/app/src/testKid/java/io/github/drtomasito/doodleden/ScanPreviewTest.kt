package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.centerLeft
import androidx.compose.ui.test.centerRight
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 4: the scan's preview, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class ScanPreviewTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private var uses = 0
    private var tries = 0
    private var backs = 0
    private val darkers = mutableListOf<Float>()
    private val speckses = mutableListOf<Float>()

    private fun show(lines: Painter?) {
        compose.setContent {
            ScanPreview(
                lines = lines,
                ratio = 1.41f,
                darker = 0.5f,
                specks = 0.3f,
                onDarker = { darkers += it },
                onSpecks = { speckses += it },
                onUse = { uses++ },
                onTryAgain = { tries++ },
                onBack = { backs++ },
            )
        }
    }

    @Test
    fun itShowsHisLinesTheSlidersAndTheTwoButtons() {
        show(ColorPainter(Color.Black))
        compose.onNodeWithContentDescription("Your lines").assertIsDisplayed()
        compose.onNodeWithText("Lighter / darker lines").assertIsDisplayed()
        compose.onNodeWithText("Clean up specks").assertIsDisplayed()
        compose.onNodeWithText("Use it").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed()
    }

    @Test
    fun useItAndTryAgainDoWhatTheySay() {
        show(ColorPainter(Color.Black))
        compose.onNodeWithText("Use it").performClick()
        assertEquals(1, uses)
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, tries)
        assertEquals(1, uses)
    }

    @Test
    fun whileTheLinesAreWorkedOutTheButtonsAreThere() {
        show(null)
        compose.onNodeWithContentDescription("Your lines").assertDoesNotExist()
        compose.onNodeWithText("Use it").assertIsDisplayed()
    }

    @Test
    fun eachSliderMovesItsOwnSetting() {
        show(ColorPainter(Color.Black))
        val sliders = compose.onAllNodesWithContentDescription("Size")
        // the first: lighter or darker lines, tapped at its dark end
        sliders[0].performTouchInput { click(centerRight) }
        assertTrue(darkers.isNotEmpty() && darkers.last() > 0.9f)
        assertTrue(speckses.isEmpty())
        // the second: specks, tapped at its start
        sliders[1].performTouchInput { click(centerLeft) }
        assertTrue(speckses.isNotEmpty() && speckses.last() < 0.1f)
    }
}
