package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Polish 2: the credits screen for grown-ups. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class CreditsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun theScreenShowsTheNameTheVersionProCraftAndTheLicences() {
        var back = 0
        val paragraphs = listOf("What the kid edition adds", "To scan a drawing on paper, Google's scanner.", "ProCraft is made with the following third-party software")
        compose.setContent { CreditsScreen("Test Pad", "0.1.99", paragraphs) { back++ } }
        compose.onNodeWithText("Credits and licences").assertExists()
        compose.onNodeWithText("Test Pad").assertExists()
        compose.onNodeWithText("Version 0.1.99").assertExists()
        compose.onNodeWithText(Credits.intro("Test Pad")).assertExists()
        compose.onNodeWithText("What the kid edition adds").assertExists()
        compose.onNodeWithText("ProCraft is made with the following third-party software").assertExists()
        compose.onNodeWithText("Back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun whileTheLicencesLoadItSaysSo() {
        compose.setContent { CreditsScreen("Test Pad", "1", null) {} }
        compose.onNodeWithText("Loading…").assertExists()
    }

    @Test
    fun theIntroNamesProCraftItsLicenceAndTheSource() {
        val intro = Credits.intro("Test Pad")
        assertTrue(intro.startsWith("Test Pad is built on ProCraft"))
        assertTrue(Credits.PROCRAFT_URL in intro)
        assertTrue("MIT OR Apache-2.0" in intro)
        assertTrue("not made by, or affiliated with" in intro)
        assertTrue(Credits.SOURCE_URL in intro)
    }

    @Test
    fun theTextSplitsIntoParagraphsAtBlankLines() {
        assertEquals(listOf("one\nline two", "three"), Credits.paragraphs("one\nline two\n\n\n\nthree\n"))
        assertEquals(listOf("a", "b"), Credits.paragraphs("a\r\n\r\nb"))
    }

    @Test
    fun theKidAdditionsComeFirstThenProCraftsOwn() {
        val text = Credits.licenceText { name -> "<$name>" }
        assertTrue(text.startsWith("<kid-licenses.txt>"))
        val order = listOf("<kid-licenses.txt>", "Inter", "<fonts/Inter-OFL.txt>", "Lucide", "<icons/LICENSE-lucide.txt>", "<licenses.txt>").map { text.indexOf(it) }
        assertFalse(-1 in order)
        assertEquals(order.sorted(), order)
    }

    /** The real assets, as the app has them: the kid edition's first, ProCraft's whole list after. */
    @Test
    fun theAppsOwnAssetsLoad() {
        val paragraphs = Credits.load(RuntimeEnvironment.getApplication())
        assertEquals("What the kid edition adds", paragraphs.first())
        assertTrue(paragraphs.any { "ML Kit Terms of Service" in it })
        assertTrue(paragraphs.any { it.startsWith("ProCraft is made with the following third-party software") })
        assertTrue(paragraphs.size > 100)
    }
}
