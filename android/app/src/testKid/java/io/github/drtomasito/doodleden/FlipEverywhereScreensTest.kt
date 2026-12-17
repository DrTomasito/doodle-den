package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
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

/** M15: the Flip book button, the question before a copy, and "Make a flip book" on a card's menu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class FlipEverywhereScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun theFlipBookButtonShowsChosenWhileTheStripShowsAndTakesATap() {
        var taps = 0
        compose.setContent { KidPanel { FlipBookButton(selected = true) { taps++ } } }
        compose.onNodeWithText("Flip book").assertIsSelected()
        compose.onNodeWithText("Flip book").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun theFlipBookButtonIsNotChosenOnADrawing() {
        compose.setContent { FlipBookButton(selected = false) {} }
        compose.onNodeWithText("Flip book").assertIsNotSelected()
    }

    @Test
    fun theQuestionSaysThePictureIsSafeAndAsksYesOrNotNow() {
        val did = mutableListOf<String>()
        compose.setContent { MakeFlipBookQuestion(onYes = { did += "yes" }, onNo = { did += "no" }) }
        compose.onNodeWithText(FlipEverywhere.QUESTION).assertExists()
        compose.onNodeWithText(FlipEverywhere.QUESTION_NOTE).assertExists()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(listOf("no", "yes"), did)
    }

    @Test
    fun theDrawingMenuOffersMakeAFlipBook() {
        val did = mutableListOf<String>()
        compose.setContent { DrawingMenu(onCopy = { did += "copy" }, onDelete = { did += "delete" }, onClose = { did += "close" }, onFlipBook = { did += "flip" }) }
        compose.onNodeWithText("Make a flip book").performClick()
        compose.onNodeWithText("Make a copy").performClick()
        assertEquals(listOf("flip", "copy"), did)
    }

    @Test
    fun aFlipBooksMenuHasNoMakeAFlipBook() {
        compose.setContent { DrawingMenu(onCopy = {}, onDelete = {}, onClose = {}, onFlipBook = null) }
        compose.onNodeWithText("Make a flip book").assertDoesNotExist()
        compose.onNodeWithText("Make a copy").assertExists()
    }
}
