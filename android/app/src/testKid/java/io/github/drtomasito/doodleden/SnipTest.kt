package io.github.drtomasito.doodleden

import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 14: Snip's rules, its swipe caught from the canvas view's touches, and its button in the coloring bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class SnipTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    // ---- the rules ----

    @Test
    fun snipIsOfferedOnTheOutlineOnlyAndWorksOnlyThere() {
        assertTrue(ColoringRules.snipOffered(ColoringLayer.OUTLINE))
        for (layer in listOf(ColoringLayer.SKETCH, ColoringLayer.COLOR, ColoringLayer.BACKGROUND, null)) {
            assertFalse(ColoringRules.snipOffered(layer))
            assertFalse(ColoringRules.snipOn(true, layer))
        }
        assertTrue(ColoringRules.snipOn(true, ColoringLayer.OUTLINE))
        assertFalse(ColoringRules.snipOn(false, ColoringLayer.OUTLINE))
    }

    @Test
    fun onlyAFailedSnipSaysAnything() {
        assertNull(ColoringRules.snipSaid(0))
        assertNull(ColoringRules.snipSaid(2))
        assertEquals(ColoringRules.SNIP_FAILED, ColoringRules.snipSaid(-1))
    }

    // ---- the swipe ----

    @Test
    fun aPenSwipeIsTakenPointByPoint() {
        val g = SnipGesture()
        assertTrue(g.down(pen = true, on = true, 10f, 10f))
        g.move(30f, 10f)
        g.move(30.5f, 10.5f) // (too near the one before)
        g.move(50f, 12f)
        assertEquals(listOf(10f, 10f, 30f, 10f, 50f, 12f, 60f, 12f), g.up(60f, 12f))
        assertFalse(g.active)
        assertNull(g.up(70f, 12f))
    }

    @Test
    fun aTapThatDriftsIsOnePoint() {
        val g = SnipGesture()
        g.down(pen = true, on = true, 100f, 100f)
        g.move(100.6f, 100.4f)
        assertEquals(listOf(100f, 100f), g.up(101f, 100.5f))
    }

    @Test
    fun aFingerOrSnipNotChosenIsLeftToTheCanvas() {
        val g = SnipGesture()
        assertFalse(g.down(pen = false, on = true, 1f, 1f))
        g.move(5f, 5f)
        assertNull(g.up(9f, 9f))
        assertFalse(g.down(pen = true, on = false, 1f, 1f))
        assertNull(g.up(9f, 9f))
        assertTrue(SnipGesture.isPen(MotionEvent.TOOL_TYPE_STYLUS))
        assertTrue(SnipGesture.isPen(MotionEvent.TOOL_TYPE_ERASER))
        assertFalse(SnipGesture.isPen(MotionEvent.TOOL_TYPE_FINGER))
    }

    @Test
    fun aCalledOffTouchSnipsNothing() {
        val g = SnipGesture()
        g.down(pen = true, on = true, 1f, 1f)
        g.move(20f, 20f)
        g.cancel()
        assertFalse(g.active)
        assertNull(g.up(30f, 30f))
    }

    private fun event(action: Int, tool: Int, x: Float, y: Float): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f })
        return MotionEvent.obtain(0L, 0L, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test
    fun theCanvasViewsPenTouchesAreSnippedAndFingersGoOn() {
        var on = true
        val snipped = ArrayList<List<Float>>()
        val trails = ArrayList<List<Float>>()
        val touch = SnipTouch(on = { on }, trail = { trails += it }, done = { snipped += it })
        val view = View(compose.activity)
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        assertTrue(touch.onTouch(view, event(MotionEvent.ACTION_DOWN, pen, 10f, 20f)))
        assertTrue(touch.onTouch(view, event(MotionEvent.ACTION_MOVE, pen, 40f, 20f)))
        assertTrue(touch.onTouch(view, event(MotionEvent.ACTION_UP, pen, 80f, 25f)))
        assertEquals(listOf(listOf(10f, 20f, 40f, 20f, 80f, 25f)), snipped)
        assertTrue("the trail is shown, then gone", trails.isNotEmpty() && trails.last().isEmpty())
        // a finger moves the canvas as ever
        val finger = MotionEvent.TOOL_TYPE_FINGER
        assertFalse(touch.onTouch(view, event(MotionEvent.ACTION_DOWN, finger, 10f, 20f)))
        assertFalse(touch.onTouch(view, event(MotionEvent.ACTION_MOVE, finger, 40f, 20f)))
        assertFalse(touch.onTouch(view, event(MotionEvent.ACTION_UP, finger, 80f, 25f)))
        // Snip not at work: the pen draws
        on = false
        assertFalse(touch.onTouch(view, event(MotionEvent.ACTION_DOWN, pen, 10f, 20f)))
        assertFalse(touch.onTouch(view, event(MotionEvent.ACTION_UP, pen, 80f, 25f)))
        assertEquals(1, snipped.size)
    }

    // ---- the button ----

    private var snips = 0
    private var current by mutableStateOf<ColoringLayer?>(null)
    private var chosen by mutableStateOf(false)

    private fun show(layer: ColoringLayer?, horizontal: Boolean = false) {
        current = layer
        compose.setContent {
            ColoringPanel(
                current = current,
                hidden = emptySet(),
                filling = false,
                stayInside = true,
                paint = Color.Red,
                onPick = {},
                onEye = {},
                onFill = {},
                onStayInside = {},
                horizontal = horizontal,
                onMagic = {},
                snipping = chosen,
                onSnip = {
                    snips++
                    chosen = !chosen
                },
            )
        }
    }

    private fun bigAndTapped() {
        val button = compose.onNodeWithText("Snip")
        button.assertIsDisplayed()
        button.assertWidthIsAtLeast(56.dp)
        button.assertHeightIsAtLeast(56.dp)
        button.assertIsNotSelected()
        button.performClick()
        button.assertIsSelected()
        // a pen's tap drifts a few pixels: still a tap
        button.performTouchInput {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(2f, -1f))
            up()
        }
        button.assertIsNotSelected()
        assertEquals(2, snips)
    }

    @Test
    fun onTheOutlineSnipShowsBigAndTurnsOnAndOff() {
        show(ColoringLayer.OUTLINE)
        bigAndTapped()
    }

    @Test
    fun onTheUprightStripSnipShowsToo() {
        show(ColoringLayer.OUTLINE, horizontal = true)
        bigAndTapped()
    }

    @Test
    fun onTheOtherLayersThereIsNoSnip() {
        show(ColoringLayer.COLOR)
        compose.onNodeWithText("Snip").assertDoesNotExist()
        for (layer in listOf(ColoringLayer.BACKGROUND, ColoringLayer.SKETCH, null, ColoringLayer.OUTLINE)) {
            current = layer
            compose.waitForIdle()
            if (layer == ColoringLayer.OUTLINE) compose.onNodeWithText("Snip").assertExists() else compose.onNodeWithText("Snip").assertDoesNotExist()
        }
    }
}
