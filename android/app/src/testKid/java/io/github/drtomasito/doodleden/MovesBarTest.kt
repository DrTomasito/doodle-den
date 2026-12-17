package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Animation A3: the Moves row, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class MovesBarTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val moved = mutableListOf<String>()
    private var loops = 0
    private var saves = 0
    private var stops = 0

    private fun show(moves: List<MoveChoice>, playing: String? = null, loop: Boolean = false, saving: Float? = null, canSave: Boolean = true) {
        compose.setContent {
            MovesBar(
                moves = moves,
                playing = playing,
                loop = loop,
                saving = saving,
                onMove = { moved += it },
                onLoop = { loops++ },
                onSave = { saves++ },
                onStopSaving = { stops++ },
                canSave = canSave,
            )
        }
    }

    /** A pen's tap on [text], drifting a few pixels; a move's button is scrolled to first ([inRow]). */
    private fun tapDrifting(text: String, inRow: Boolean = false) {
        val node = compose.onNodeWithText(text)
        if (inRow) node.performScrollTo()
        node.performTouchInput {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(2f, -1f))
            up()
        }
    }

    @Test
    fun itShowsTheMovesGivenMarksTheOnePlayingAndTapsReachThem() {
        val doll = PuppetMoves.doll(MoveRig.TWO_LEGS)
        val choices = moveChoices(doll)
        assertEquals(PuppetMoves.kindsFor(doll).map { it.label }, choices.map { it.label })
        show(choices, playing = "walk")
        compose.onNodeWithText("Walk").assertIsSelected()
        for (c in choices) {
            val node = compose.onNodeWithText(c.label).performScrollTo()
            node.assertIsDisplayed()
            node.assertWidthIsAtLeast(64.dp)
            node.assertHeightIsAtLeast(64.dp)
            if (c.id != "walk") node.assertIsNotSelected()
            node.performClick()
        }
        assertEquals(choices.map { it.id }, moved)
        // a pen's tap drifts a few pixels: still a tap
        moved.clear()
        tapDrifting("Jump", inRow = true)
        tapDrifting("Kick", inRow = true)
        assertEquals(listOf("jump", "karate_kick"), moved)
        compose.onNodeWithText("Loop").assertIsNotSelected()
        tapDrifting("Loop")
        tapDrifting("Save movie")
        assertEquals(1, loops)
        assertEquals(1, saves)
    }

    @Test
    fun loopShowsOnAndSavingShowsHowFarWithStop() {
        show(moveChoices(PuppetMoves.doll(MoveRig.ONE_PIECE)), loop = true, saving = 0.4f)
        compose.onNodeWithText("Loop").assertIsSelected()
        compose.onNodeWithText("Saving… 40%").assertIsDisplayed()
        tapDrifting("Stop")
        assertEquals(1, stops)
        assertEquals(0, saves)
    }

    @Test
    fun saveMovieDoesNothingWhenThereIsNothingToSave() {
        show(moveChoices(PuppetMoves.doll(MoveRig.FOUR_LEGS)), canSave = false)
        compose.onNodeWithText("Save movie").performClick()
        assertEquals(0, saves)
        compose.onNodeWithText("Wag").performScrollTo().performClick()
        assertEquals(listOf("wag"), moved)
    }
}

/** The same row on a tablet held upright (800dp wide): the moves scroll sideways, each still reached by a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp")
class MovesBarPortraitTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun everyMoveIsReachedByScrollingSideways() {
        val moved = mutableListOf<String>()
        var loops = 0
        val choices = moveChoices(PuppetMoves.doll(MoveRig.WINGS))
        compose.setContent {
            MovesBar(choices, playing = "flap", loop = false, saving = null, onMove = { moved += it }, onLoop = { loops++ }, onSave = {}, onStopSaving = {})
        }
        compose.onNodeWithText("Loop").assertIsDisplayed()
        compose.onNodeWithText("Save movie").assertIsDisplayed()
        for (c in choices) compose.onNodeWithText(c.label).performScrollTo().performClick()
        assertEquals(choices.map { it.id }, moved)
        compose.onNodeWithText("Flap").assertIsSelected()
        compose.onNodeWithText("Loop").performClick()
        assertEquals(1, loops)
    }
}
