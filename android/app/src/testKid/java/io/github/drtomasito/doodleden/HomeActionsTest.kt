package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Polish round 1: the home screen's big buttons fit, with three or four of them, at 800dp and 1600dp wide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1600dp-h1000dp")
class HomeActionsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val tapped = mutableListOf<String>()

    // P3: up to eight (the last four stand-ins for ways to start still to come)
    private val labels = listOf("New drawing", "New coloring picture", "New flip book", "Scan a drawing", "New comic", "New character", "Draw together", "Make a movie")
    private val glyphs = listOf(KidGlyph.DRAWING, KidGlyph.CRAYON, KidGlyph.FLIP_BOOK, KidGlyph.SCAN, KidGlyph.COMIC, KidGlyph.PENCIL, KidGlyph.SPARKLE, KidGlyph.FLIP_BOOK)

    private fun showAndCheck(count: Int) {
        val actions = (0 until count).map { i -> HomeAction(labels[i], glyphs[i], Color.Blue) { tapped += labels[i] } }
        compose.setContent {
            // (the home screen's own padding)
            Box(Modifier.fillMaxSize().padding(horizontal = 32.dp)) { HomeActions(actions) }
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        for (label in labels.take(count)) {
            val button = compose.onNodeWithText(label)
            button.assertIsDisplayed()
            val box = button.fetchSemanticsNode().boundsInRoot
            assertTrue("$label inside the screen: $box in $screen", box.left >= screen.left - 0.5f && box.right <= screen.right + 0.5f)
            // its label inside its button (Robolectric's text measuring is too rough to ask for overflow)
            val text = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$label's text inside its button: $text in $box", text.left >= box.left - 0.5f && text.right <= box.right + 0.5f)
            button.performClick()
        }
        assertEquals(labels.take(count), tapped)
    }

    @Test
    fun fourFitOneRowWide() = showAndCheck(4)

    @Test
    fun threeFitOneRowWide() = showAndCheck(3)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun fourFitUpright() = showAndCheck(4)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun threeFitUpright() = showAndCheck(3)

    // P3: five to eight show as tiles

    @Test
    fun fiveFitWide() = showAndCheck(5)

    @Test
    fun eightFitWide() = showAndCheck(8)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun fiveFitUpright() = showAndCheck(5)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun eightFitUpright() = showAndCheck(8)

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun sevenFitLyingDown() = showAndCheck(7)
}
