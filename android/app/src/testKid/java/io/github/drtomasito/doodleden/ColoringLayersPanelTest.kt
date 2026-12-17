package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 16: the coloring bar with a layer he added, New layer, a button dragged, and a layer's menu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp")
class ColoringLayersPanelTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<ULong>()
    private val eyes = mutableListOf<ULong>()
    private val moves = mutableListOf<Pair<ULong, Int>>()
    private val menus = mutableListOf<ULong>()
    private var adds = 0

    /** Outline, Sketch, Layer 1 (he added it, id 10), Color, Background: top first. */
    private val slots = listOf(
        ColoringSlot(3uL, ColoringLayer.OUTLINE, "Outline"),
        ColoringSlot(4uL, ColoringLayer.SKETCH, "Sketch"),
        ColoringSlot(10uL, null, "Layer 1"),
        ColoringSlot(2uL, ColoringLayer.COLOR, "Color"),
        ColoringSlot(1uL, ColoringLayer.BACKGROUND, "Background", shown = false),
    )

    /** Whether New layer has room (changed while shown: content is set once a test). */
    private var room by mutableStateOf(true)

    private fun show(current: ULong? = 10uL, horizontal: Boolean = false) {
        compose.setContent {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                ColoringLayersPanel(
                    slots = slots,
                    currentId = current,
                    role = current?.let { id -> slots.first { it.id == id }.kind ?: ColoringLayer.COLOR },
                    filling = false,
                    stayInside = true,
                    paint = Color.Red,
                    onPick = { picked += it },
                    onEye = { eyes += it },
                    onFill = {},
                    onStayInside = {},
                    horizontal = horizontal,
                    onMagic = {},
                    onMove = { id, to -> moves += id to to },
                    onMenu = { menus += it },
                    onAdd = { adds++ },
                    canAdd = room,
                )
            }
        }
    }

    /** The middle of [text]'s button less [from]'s top left corner: where to drag [from] to land on it. */
    private fun toward(from: String, text: String): Offset {
        val a = compose.onNodeWithText(from).fetchSemanticsNode().boundsInRoot
        val b = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        return b.center - a.topLeft
    }

    /** [text]'s button held a moment (as a pen would: still), then dragged to [to] (its own pixels) and let go. */
    private fun holdAndDrag(text: String, to: Offset?) {
        compose.onNodeWithText(text).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset.Zero, delayMillis = 100) }
            if (to != null) {
                val step = (to - center) / 12f
                repeat(12) { moveBy(step, delayMillis = 16) }
            }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun aLayerHeAddedHasItsOwnButtonAndEyeAndActsAsAColourLayer() {
        show()
        compose.onNodeWithText("Layer 1").assertIsSelected()
        // a colour layer: Fill, Stay inside and Magic! on it
        compose.onNodeWithText("Fill").assertExists()
        compose.onNodeWithText("Stay inside").assertExists()
        compose.onNodeWithText("Magic!").assertExists()
        compose.onNodeWithText("Color").performClick()
        compose.onNodeWithContentDescription("Hide Layer 1").performClick()
        compose.onNodeWithContentDescription("Show Background").performClick()
        assertEquals(listOf(2uL), picked)
        assertEquals(listOf(10uL, 1uL), eyes)
    }

    @Test
    fun newLayerAddsAndIsGreyedWhenFull() {
        show()
        compose.onNodeWithText(ADD_LABEL).performClick()
        assertEquals(1, adds)
        room = false
        compose.waitForIdle()
        compose.onNodeWithText(ADD_LABEL).assertDoesNotExist()
        // still tapped, to say why
        compose.onNodeWithText(ADD_FULL_LABEL).performClick()
        assertEquals(2, adds)
    }

    @Test
    fun aTapThatDriftsStillOnlyChoosesTheLayer() {
        show(current = 2uL)
        compose.onNodeWithText("Layer 1").performTouchInput {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(2f, -4f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(10uL), picked)
        assertTrue(moves.isEmpty())
        assertTrue(menus.isEmpty())
    }

    @Test
    fun aButtonHeldAndDraggedDownMovesItsLayer() {
        show()
        holdAndDrag("Layer 1", toward("Layer 1", "Background"))
        assertEquals(listOf(10uL to 4), moves)
        assertTrue(picked.isEmpty())
        assertTrue(menus.isEmpty())
    }

    @Test
    fun aButtonHeldAndDraggedUpMovesItsLayerToTheTop() {
        show()
        holdAndDrag("Background", toward("Background", "Outline"))
        assertEquals(listOf(1uL to 0), moves)
    }

    @Test
    fun aButtonDraggedAlongTheStripMovesItsLayer() {
        show(horizontal = true)
        holdAndDrag("Outline", toward("Outline", "Color"))
        assertEquals(listOf(3uL to 3), moves)
    }

    @Test
    fun aButtonHeldAndLetGoOpensItsMenu() {
        show()
        holdAndDrag("Layer 1", null)
        assertEquals(listOf(10uL), menus)
        assertTrue(moves.isEmpty())
        assertTrue(picked.isEmpty())
    }

    @Test
    fun theMenuOffersRemoveOnlyForALayerHeAdded() {
        var removes = 0
        var ups = 0
        var which by mutableStateOf(slots[2])
        compose.setContent {
            LayerMenu(which, canUp = true, canDown = true, onUp = { ups++ }, onDown = {}, onRemove = { removes++ }, onClose = {})
        }
        compose.onNodeWithText(MOVE_UP).performClick()
        compose.onNodeWithText(REMOVE).performClick()
        assertEquals(1 to 1, ups to removes)
        // Color: one of the picture's own layers
        which = slots[3]
        compose.waitForIdle()
        compose.onNodeWithText(REMOVE).assertDoesNotExist()
        compose.onNodeWithText(MOVE_DOWN).assertExists()
    }

    @Test
    fun removingAsksFirst() {
        val said = mutableListOf<Boolean>()
        compose.setContent {
            RemoveLayerQuestion("Layer 1", onYes = { said += true }, onNo = { said += false })
        }
        compose.onNodeWithText(ColoringRules.REMOVE_ASKED).assertExists()
        compose.onNodeWithText("No").performClick()
        compose.onNodeWithText("Yes").performClick()
        assertEquals(listOf(false, true), said)
    }
}
