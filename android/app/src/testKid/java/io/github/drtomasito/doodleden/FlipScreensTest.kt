package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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

/** The flip book's strip and panels, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class FlipScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private fun strip(playing: Int?, did: MutableList<String>, preparing: Boolean = false) {
        compose.setContent {
            FlipStrip(
                FlipStripState(frames = 3, current = 1, playing = playing, holds = listOf(0, 1, 0), aspect = 1.5f, preparing = preparing),
                thumbnail = { null },
                onPlay = { did += "play" },
                onFrame = { did += "frame $it" },
                onAdd = { did += "add" },
                onSettings = { did += "settings" },
            )
        }
    }

    /** P4 (B36): while Smooth's pictures are read ("Getting ready…"), Play already looks pressed, and a tap stops it. */
    @Test
    fun playLooksPressedWhileGettingReady() {
        val did = mutableListOf<String>()
        strip(playing = null, did, preparing = true)
        compose.onNodeWithText("Pause").assertIsSelected()
        compose.onNodeWithText("Pause").performClick()
        assertEquals(listOf("play"), did)
    }

    @Test
    fun theStripShowsTheFramesAndItsButtons() {
        val did = mutableListOf<String>()
        strip(playing = null, did)
        compose.onNodeWithContentDescription("Frame 2").assertIsSelected()
        compose.onNodeWithContentDescription("Frame 1").assertIsNotSelected()
        compose.onNodeWithText("2×").assertExists()
        compose.onNodeWithText("Play").assertIsNotSelected()
        compose.onNodeWithContentDescription("Frame 3").performClick()
        compose.onNodeWithText("Play").performClick()
        compose.onNodeWithText("Add Frame").performClick()
        compose.onNodeWithText("Settings").performClick()
        assertEquals(listOf("frame 2", "play", "add", "settings"), did)
    }

    @Test
    fun playingShowsPauseAndFollowsTheFramePlayed() {
        val did = mutableListOf<String>()
        strip(playing = 0, did)
        compose.onNodeWithText("Pause").assertIsSelected()
        compose.onNodeWithContentDescription("Frame 1").assertIsSelected()
        compose.onNodeWithContentDescription("Frame 2").assertIsNotSelected()
        compose.onNodeWithText("Pause").performClick()
        assertEquals(listOf("play"), did)
    }

    @Test
    fun theSettingsOfferLoopOrPingPongASpeedAndOnionSkin() {
        val did = mutableListOf<Any>()
        compose.setContent {
            FlipSettingsPanel(
                pingPong = false, speed = FlipSpeed.NORMAL, onion = OnionSkin.LITTLE,
                onPingPong = { did += it }, onSpeed = { did += it }, onOnion = { did += it }, onDone = { did += "done" },
            )
        }
        compose.onNodeWithText("Loop").assertIsSelected()
        compose.onNodeWithText("Ping-Pong").assertIsNotSelected()
        compose.onNodeWithText("Normal").assertIsSelected()
        compose.onNodeWithText("A little").assertIsSelected()
        compose.onNodeWithText("One Shot").assertDoesNotExist()
        compose.onNodeWithText("Ping-Pong").performClick()
        compose.onNodeWithText("Fast").performClick()
        compose.onNodeWithText("A lot").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf(true, FlipSpeed.FAST, OnionSkin.LOT, "done"), did)
    }

    @Test
    fun aFramesOptionsHoldDuplicateAndDelete() {
        val did = mutableListOf<Any>()
        compose.setContent {
            FrameOptionsPanel(
                number = 2, hold = 1, canDelete = true, canInbetween = false,
                onHold = { did += it }, onDuplicate = { did += "duplicate" }, onDelete = { did += "delete" },
                onInbetween = { did += "in-between" }, onDone = { did += "done" },
            )
        }
        compose.onNodeWithText("Frame 2").assertExists()
        compose.onNodeWithText("2×").assertIsSelected()
        compose.onNodeWithText("1×").assertIsNotSelected()
        compose.onNodeWithText("In-between").assertDoesNotExist()
        compose.onNodeWithText("3×").performClick()
        compose.onNodeWithText("Duplicate").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf(2, "duplicate", "delete"), did)
    }

    @Test
    fun theLastFrameCantBeDeleted() {
        compose.setContent {
            FrameOptionsPanel(
                number = 1, hold = 0, canDelete = false, canInbetween = true,
                onHold = {}, onDuplicate = {}, onDelete = {}, onInbetween = {}, onDone = {},
            )
        }
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithText("In-between").assertExists()
    }

    @Test
    fun deletingAFrameAsksFirst() {
        var yes = 0
        var no = 0
        compose.setContent { DeleteFrameQuestion(onYes = { yes++ }, onNo = { no++ }) }
        compose.onNodeWithText("Delete this frame?").assertExists()
        compose.onNodeWithText("No").performClick()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(1 to 1, yes to no)
    }

    @Test
    fun saveOffersAPictureOrAMovie() {
        val did = mutableListOf<String>()
        compose.setContent { SaveChoice(onPicture = { did += "picture" }, onMovie = { did += "movie" }, onClose = { did += "close" }) }
        compose.onNodeWithText("Save picture").performClick()
        compose.onNodeWithText("Save movie").performClick()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("picture", "movie", "close"), did)
    }
}
