package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.test.assertIsDisplayed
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

/** Milestone 9: the question before scanning and the flip book's pages screen, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class PaperFlipScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val did = mutableListOf<String>()

    @Test
    fun theQuestionOffersOneDrawingOrAFlipBook() {
        compose.setContent {
            ScanKindQuestion(onOneDrawing = { did += "one" }, onFlipBook = { did += "flip" }, onClose = { did += "close" })
        }
        compose.onNodeWithText("What are you scanning?").assertIsDisplayed()
        compose.onNodeWithText("Up to 12 pages").assertIsDisplayed()
        compose.onNodeWithText("Flip book").performClick()
        compose.onNodeWithText("One drawing").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf("flip", "one", "close"), did)
    }

    private fun pages(count: Int, note: String? = null, canAdd: Boolean = true, byCamera: Boolean = false) {
        compose.setContent {
            PaperPagesScreen(
                pages = List(count) { ColorPainter(Color.Black) },
                ratio = 1.5f,
                note = note,
                canAdd = canAdd,
                byCamera = byCamera,
                onMake = { did += "make" },
                onAdd = { did += "add" },
                onBack = { did += "back" },
                onRemove = { did += "remove $it" }, // P3
            )
        }
    }

    @Test
    fun thePagesShowNumberedWithTheButtons() {
        pages(3)
        compose.onNodeWithText("Your flip book").assertIsDisplayed()
        compose.onNodeWithText("3 pages").assertIsDisplayed()
        compose.onNodeWithContentDescription("Page 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Page 3").assertIsDisplayed()
        compose.onNodeWithText("Make my flip book").performClick()
        compose.onNodeWithText("Add more pages").performClick()
        compose.onNodeWithText("Not now").performClick()
        // P3: asked first, with pages scanned
        compose.onNodeWithText("Throw these pages away?").assertIsDisplayed()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(listOf("make", "add", "back"), did)
    }

    // P3: "No" keeps the pages; a page's × asks, then takes that page out

    @Test
    fun notNowAsksAndNoKeepsThePages() {
        pages(2)
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("No").performClick()
        compose.onNodeWithText("Throw these pages away?").assertDoesNotExist()
        compose.onNodeWithText("Your flip book").assertIsDisplayed()
        assertEquals(emptyList<String>(), did)
    }

    @Test
    fun aPagesCrossTakesThatPageOut() {
        pages(3)
        compose.onNodeWithContentDescription("Take out page 2").performClick()
        compose.onNodeWithText("Take out page 2?").assertIsDisplayed()
        compose.onNodeWithText("No").performClick()
        assertEquals(emptyList<String>(), did)
        compose.onNodeWithContentDescription("Take out page 3").performClick()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(listOf("remove 2"), did)
    }

    @Test
    fun withNoPagesNotNowGoesAtOnce() {
        pages(0)
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf("back"), did)
    }

    @Test
    fun aPageThatDidntWorkIsSaid() {
        pages(2, note = PaperFlipBook.note(1, 0))
        compose.onNodeWithText("1 page didn't work.").assertIsDisplayed()
    }

    @Test
    fun afterAPhotoItOffersAnotherPhoto() {
        pages(1, byCamera = true)
        compose.onNodeWithText("1 page").assertIsDisplayed()
        compose.onNodeWithText("Add another page").performClick()
        assertEquals(listOf("add"), did)
    }

    @Test
    fun twelvePagesTakeNoMore() {
        pages(12, canAdd = false)
        compose.onNodeWithText("12 pages").assertIsDisplayed()
        compose.onNodeWithText("Add more pages").assertDoesNotExist()
        compose.onNodeWithText("A flip book takes 12 pages.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Page 12").assertExists()
    }
}

/** Milestone 9: the pages screen standing up, on a narrower tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp")
class PaperFlipScreensTallTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun thePagesAndTheButtonsBothShow() {
        var made = 0
        compose.setContent {
            PaperPagesScreen(
                pages = List(5) { ColorPainter(Color.Black) },
                ratio = 1.5f,
                note = null,
                canAdd = true,
                byCamera = false,
                onMake = { made++ },
                onAdd = {},
                onBack = {},
            )
        }
        compose.onNodeWithContentDescription("Page 1").assertIsDisplayed()
        compose.onNodeWithText("Make my flip book").assertIsDisplayed().performClick()
        compose.onNodeWithText("Not now").assertIsDisplayed()
        assertEquals(1, made)
    }
}
