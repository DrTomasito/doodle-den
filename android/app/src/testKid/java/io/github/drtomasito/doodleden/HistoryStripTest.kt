package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 6: the History button and its strip, with plain pictures, on a narrow and a wide screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp")
class HistoryStripTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<Int>()
    private var closed = 0

    /** A plain picture (made as Robolectric can: ImageBitmap's own maker asks for a colour space it lacks). */
    private fun picture(): ImageBitmap = Bitmap.createBitmap(200, 130, Bitmap.Config.ARGB_8888).asImageBitmap()

    /** [count] pictures, the last one now (its picture still being taken if [lastTaken] is false). */
    private fun show(count: Int, lastTaken: Boolean = true) {
        val cards = (0 until count).map { i ->
            val now = i == count - 1
            HistoryCard<ImageBitmap>(index = i, key = i.toLong(), picture = if (now && !lastTaken) null else picture(), current = now)
        }
        compose.setContent {
            HistoryOverlay(cards, top = 100.dp, onPick = { picked += it.index }, onClose = { closed++ })
        }
        compose.waitForIdle()
    }

    private val isPicture = SemanticsMatcher("a picture of the strip") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Picture") } == true
    }

    /** Every picture shown is at least 56dp each way, and on the screen. */
    private fun everyPictureIsBigAndOnScreen() {
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        // (those in sight: one partly scrolled out at an end shows only its part)
        val shown = compose.onAllNodes(isPicture).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0f }
        assertTrue("some pictures shown", shown.size >= 3)
        for (node in shown) {
            val box = node.boundsInRoot
            assertTrue("a picture ${node.size.width / density}dp wide", node.size.width / density >= 56f)
            assertTrue("a picture ${node.size.height / density}dp high", node.size.height / density >= 56f)
            assertTrue("a picture on the screen: $box in $screen", box.top >= screen.top && box.bottom <= screen.bottom)
            assertTrue("a picture within the screen's width: $box in $screen", box.left >= screen.left - 0.5f && box.right <= screen.right + 0.5f)
        }
    }

    private fun theOneNowIsMarked() {
        compose.onNodeWithContentDescription("Picture now").assertIsDisplayed().assertIsSelected()
            .assertWidthIsAtLeast(56.dp).assertHeightIsAtLeast(56.dp)
        compose.onNodeWithText("Now").assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("Now").fetchSemanticsNodes().size)
    }

    @Test
    fun onA800dpScreenThePicturesAreBigTheOneNowMarkedAndInSight() {
        show(12)
        theOneNowIsMarked()
        everyPictureIsBigAndOnScreen()
        // the one now is in sight on the right (scrolled to it), so the oldest is out of sight
        assertEquals(0, compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Picture 1"))).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Picture 10").assertIsNotSelected().performClick()
        assertEquals(listOf(9), picked)
    }

    @Test
    @Config(qualifiers = "w1600dp-h1000dp")
    fun onA1600dpScreenThePicturesAreBigAndTheOneNowMarked() {
        show(6)
        theOneNowIsMarked()
        everyPictureIsBigAndOnScreen()
        // all six fit: the oldest shows too, and can be tapped
        compose.onNodeWithContentDescription("Picture 1").assertIsDisplayed().performClick()
        assertEquals(listOf(0), picked)
    }

    @Test
    fun tappingTheOneNowGivesItBack() {
        show(3)
        compose.onNodeWithContentDescription("Picture now").performClick()
        assertEquals(listOf(2), picked)
    }

    @Test
    fun aTouchOutsideTheStripClosesIt() {
        show(4)
        compose.onNodeWithContentDescription("Close history").performTouchInput { click(Offset(centerX, bottom - 40f)) }
        assertEquals(1, closed)
        assertEquals(emptyList<Int>(), picked)
    }

    @Test
    fun aPictureStillBeingTakenShowsAsWaiting() {
        show(3, lastTaken = false)
        theOneNowIsMarked()
        compose.onNodeWithText("…").assertIsDisplayed()
    }

    @Test
    fun theHistoryButtonIsGreyedWithNowhereToGo() {
        var taps = 0
        compose.setContent { HistoryButton(enabled = false, open = false, onClick = { taps++ }) }
        compose.onNodeWithText("History").assertIsNotEnabled()
        compose.onNodeWithText("History").performClick()
        assertEquals(0, taps)
    }

    @Test
    fun theHistoryButtonOpensTheStripWithSomewhereToGo() {
        var taps = 0
        compose.setContent { HistoryButton(enabled = true, open = false, onClick = { taps++ }) }
        compose.onNodeWithText("History").assertIsEnabled().assertWidthIsAtLeast(56.dp).assertHeightIsAtLeast(56.dp).performClick()
        assertEquals(1, taps)
    }
}
