package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 11: the comic page's layout chooser, its bar and its bubble tray, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class ComicScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun aLayoutTappedIsMadeOnThePageChosen() {
        var picked: Pair<ComicLayout, Boolean>? = null
        var closed = 0
        compose.setContent { ComicChooser(startWide = true, onPick = { l, w -> picked = l to w }, onClose = { closed++ }) }
        for (l in ComicLayout.entries) compose.onNodeWithText(l.label).assertExists()
        compose.onNodeWithText("Wide page").assertIsSelected()
        compose.onNodeWithText("Tall page").assertIsNotSelected()
        compose.onNodeWithText("4").performClick()
        assertEquals(ComicLayout.FOUR to true, picked)
        compose.onNodeWithText("Tall page").performClick()
        compose.onNodeWithText("Tall page").assertIsSelected()
        compose.onNodeWithText("Big + 2").performClick()
        assertEquals(ComicLayout.BIG_TOP to false, picked)
        compose.onNodeWithText("Close").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun theChooserStartsTallWhenTheTabletIsHeldUpright() {
        var picked: Pair<ComicLayout, Boolean>? = null
        compose.setContent { ComicChooser(startWide = false, onPick = { l, w -> picked = l to w }, onClose = {}) }
        compose.onNodeWithText("Tall page").assertIsSelected()
        compose.onNodeWithText("3 strips").performClick()
        assertEquals(ComicLayout.THREE to false, picked)
    }

    @Test
    fun theBarsButtonsBubbleAndFill() {
        var bubbles = 0
        var fills = 0
        compose.setContent {
            ComicPanel(bubbling = false, filling = true, paint = Color.Red, horizontal = false, onBubble = { bubbles++ }, onFill = { fills++ })
        }
        compose.onNodeWithText("Fill").assertIsSelected()
        compose.onNodeWithText("Bubble").assertIsNotSelected()
        compose.onNodeWithText("Bubble").performClick()
        compose.onNodeWithText("Fill").performClick()
        assertEquals(1, bubbles)
        assertEquals(1, fills)
    }

    @Test
    fun theTrayPicksABubbleAndItsSize() {
        val sizes = mutableListOf<BubbleSize>()
        val kinds = mutableListOf<BubbleKind>()
        compose.setContent { BubbleTray(BubbleSize.MEDIUM, onSize = { sizes += it }, onPick = { kinds += it }, onClose = {}) }
        compose.onNodeWithText("Medium").assertIsSelected()
        compose.onNodeWithText("Big").performClick()
        compose.onNodeWithText("Shout").performClick()
        compose.onNodeWithText("Talk").performClick()
        compose.onNodeWithText("Think").performClick()
        assertEquals(listOf(BubbleSize.BIG), sizes)
        assertEquals(listOf(BubbleKind.SHOUT, BubbleKind.SPEECH, BubbleKind.THOUGHT), kinds)
    }

    @Test
    fun aComicsCardWearsItsBadge() {
        compose.setContent { ComicBadge() }
        compose.onNodeWithText("Comic").assertExists()
    }
}
