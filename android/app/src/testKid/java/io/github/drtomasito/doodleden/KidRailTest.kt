package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Polish round 1: the brush rail fits the height there is, the Eraser always whole and in view. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1428dp-h857dp")
class KidRailTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private var erased = 0

    private fun showRail(height: Dp) {
        val names = listOf("Marker", "Pencil", "Crayon", "Paint", "Pen", "More")
        compose.setContent {
            Box(Modifier.fillMaxWidth().height(height).testTag("room"), contentAlignment = Alignment.CenterStart) {
                KidRail(names.map { RailButton(it, KidGlyph.MARKER) {} }, RailButton("Eraser", KidGlyph.ERASER) { erased++ })
            }
        }
    }

    private fun eraserWholeInTheRoom() {
        val room = compose.onNodeWithTag("room").fetchSemanticsNode().boundsInRoot
        val eraser = compose.onNodeWithText("Eraser")
        eraser.assertIsDisplayed()
        eraser.assertHeightIsAtLeast(56.dp)
        val box = eraser.fetchSemanticsNode().boundsInRoot
        assertTrue("Eraser $box inside $room", box.top >= room.top - 0.5f && box.bottom <= room.bottom + 0.5f)
        eraser.performClick()
        assertEquals(1, erased)
    }

    @Test
    fun aFlipBookLyingDownShowsTheWholeRail() {
        // what a flip book's strip of frames leaves the rail, the tablet lying down
        showRail(520.dp)
        eraserWholeInTheRoom()
        compose.onNodeWithText("Marker").assertIsDisplayed()
        compose.onNodeWithText("More").assertIsDisplayed()
    }

    @Test
    fun anOrdinaryDrawingShowsTheWholeRail() {
        showRail(800.dp)
        eraserWholeInTheRoom()
    }

    @Test
    fun tooShortTheBrushesScrollButTheEraserStays() {
        showRail(360.dp)
        eraserWholeInTheRoom()
    }

    @Test
    fun theButtonsShrinkBeforeScrollingAndNeverBelow56dp() {
        assertEquals(RailFit(66.dp, 6.dp, scrolls = false), RailLayout.fit(800.dp, 7))
        val flip = RailLayout.fit(520.dp, 7)
        assertFalse(flip.scrolls)
        assertTrue(flip.button >= 56.dp)
        // the buttons, gaps, line and padding fit the height
        assertTrue(flip.button * 7 + flip.gap * 7 + RailLayout.DIVIDER + RailLayout.PADDING <= 520.dp)
        val tight = RailLayout.fit(445.dp, 7)
        assertFalse(tight.scrolls)
        assertTrue(tight.button >= 56.dp && tight.gap < 6.dp)
        assertEquals(RailFit(56.dp, 2.dp, scrolls = true), RailLayout.fit(360.dp, 7))
    }
}
