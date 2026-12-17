package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 16: a coloring picture's layers reordered, added to and removed from, as plain rules. */
class ColoringLayersRulesTest {
    private fun layer(id: Int, name: String, current: Boolean = false, reference: Boolean = false, plain: Boolean = true, visible: Boolean = true) =
        LayerFacts(id.toULong(), name, visible, locked = false, current = current, reference = reference, plain = plain)

    /** As the engine lists them, top first: Outline, Sketch, Color, Background. */
    private fun picture(current: String = "Outline") = listOf(
        layer(3, "Outline", current = current == "Outline", reference = true),
        layer(4, "Sketch", current = current == "Sketch"),
        layer(2, "Color", current = current == "Color"),
        layer(1, "Background", current = current == "Background"),
    )

    /** [picture] with "Layer 1" (id 10) added above Color. */
    private fun withAdded(current: String = "Outline") = picture(current).toMutableList().apply {
        add(2, layer(10, "Layer 1", current = current == "Layer 1"))
    }

    @Test
    fun aLayerHeAddedKeepsItAColoringPicture() {
        val p = ColoringRules.detect(withAdded())
        assertNotNull(p)
        assertEquals(listOf(10uL), p!!.added.map { it.id })
        // the buttons, top first, as the layers lie
        assertEquals(listOf("Outline", "Sketch", "Layer 1", "Color", "Background"), p.slots.map { it.label })
        assertEquals(listOf(false, false, true, false, false), p.slots.map { it.added })
        // without the Sketch too (a picture from before it), and with four added
        val old = picture().filter { it.name != "Sketch" } + layer(10, "Layer 1") + layer(11, "Layer 2")
        assertEquals(2, ColoringRules.detect(old)?.added?.size)
        val full = picture() + (10..13).map { layer(it, "Layer ${it - 9}") }
        assertEquals(8, ColoringRules.detect(full)?.order?.size)
    }

    @Test
    fun aReorderedPictureIsStillOneInItsNewOrder() {
        // Background on top, the Outline at the bottom, a layer he added between
        val order = listOf(
            layer(1, "Background"),
            layer(10, "Layer 1"),
            layer(2, "Color", current = true),
            layer(4, "Sketch"),
            layer(3, "Outline", reference = true),
        )
        val p = ColoringRules.detect(order)
        assertNotNull(p)
        assertEquals(listOf(1uL, 10uL, 2uL, 4uL, 3uL), p!!.slots.map { it.id })
        assertEquals(3uL, p.outline.id)
        assertEquals(ColoringLayer.COLOR, p.current)
        assertEquals(2uL, p.currentId)
        // every order of the five is still the same coloring picture
        for (shift in order.indices) {
            val turned = order.drop(shift) + order.take(shift)
            val q = ColoringRules.detect(turned)
            assertNotNull("shift $shift", q)
            assertEquals(turned.map { it.id }, q!!.order.map { it.id })
        }
    }

    @Test
    fun stillNoColoringPictureWithoutItsOwnLayersOrWithANameTwice() {
        // an added layer can't stand in for one of its own
        assertNull(ColoringRules.detect(withAdded().filter { it.name != "Color" }))
        // its own names twice
        assertNull(ColoringRules.detect(withAdded() + layer(20, "color")))
        assertNull(ColoringRules.detect(withAdded() + layer(20, "Outline")))
        // a group or a mask among them, or the Outline not the reference
        assertNull(ColoringRules.detect(withAdded().map { if (it.id == 10uL) it.copy(plain = false) else it }))
        assertNull(ColoringRules.detect(withAdded().map { it.copy(reference = false) }))
        // a plain drawing with a few layers
        assertNull(ColoringRules.detect(listOf(layer(1, "Layer 1"), layer(2, "Layer 2"), layer(3, "Layer 3"))))
    }

    @Test
    fun aLayerHeAddedIsAColourLayer() {
        val p = ColoringRules.detect(withAdded("Layer 1"))!!
        assertEquals(10uL, p.currentId)
        assertEquals(ColoringLayer.COLOR, p.current)
        assertNull(p.kindOf(10uL))
        assertEquals(ColoringLayer.COLOR, p.roleOf(10uL))
        assertEquals(ColoringLayer.OUTLINE, p.roleOf(3uL))
        assertNull(p.roleOf(99uL))
        // the tools on it are Color's: Fill, Stay inside, Magic!; no Snip, no fixed colour
        assertTrue(ColoringRules.fillOffered(p.current))
        assertTrue(ColoringRules.stayInsideOffered(p.current))
        assertTrue(ColoringRules.magicOffered(p.current))
        assertFalse(ColoringRules.snipOffered(p.current))
        assertNull(ColoringRules.fixedColor(p.current))
        assertTrue(ColoringRules.stayInside(p.current, switchOn = true, tool = ColoringTool.BRUSH))
        // choosing it locks the Outline, as Color does
        assertTrue(ColoringRules.plan(p.roleOf(10uL)!!).lockOutline)
        // the Sketch is still left out of Photos (and a layer he added isn't)
        assertTrue(ColoringRules.photoLeavesOutSketch(p))
    }

    @Test
    fun atMostEightLayers() {
        assertEquals(8, ColoringRules.MOST_LAYERS)
        assertTrue(ColoringRules.detect(withAdded())!!.canAdd)
        val seven = picture() + (10..12).map { layer(it, "Layer ${it - 9}") }
        assertTrue(ColoringRules.detect(seven)!!.canAdd)
        val eight = seven + layer(13, "Layer 4")
        assertFalse(ColoringRules.detect(eight)!!.canAdd)
        // a picture from before the Sketch has room for five
        val old = picture().filter { it.name != "Sketch" } + (10..14).map { layer(it, "Layer ${it - 9}") }
        assertFalse(ColoringRules.detect(old)!!.canAdd)
    }

    @Test
    fun aNewLayerTakesTheLowestNumberFree() {
        assertEquals("Layer 1", ColoringRules.addedName(listOf("Outline", "Sketch", "Color", "Background")))
        assertEquals("Layer 2", ColoringRules.addedName(listOf("Outline", "layer 1 ", "Color")))
        assertEquals("Layer 2", ColoringRules.addedName(listOf("Layer 1", "Layer 3")))
        assertEquals("Layer 4", ColoringRules.addedName(listOf("Layer 1", "Layer 2", "Layer 3")))
    }

    @Test
    fun onlyALayerHeAddedCanBeRemoved() {
        val p = ColoringRules.detect(withAdded())!!
        assertTrue(ColoringRules.removable(p, 10uL))
        for (own in listOf(1uL, 2uL, 3uL, 4uL)) assertFalse("$own", ColoringRules.removable(p, own))
        assertFalse(ColoringRules.removable(p, 99uL))
        assertFalse(ColoringRules.removable(null, 10uL))
        // the chosen one removed: the one below it is chosen (the bottom one: the one above it)
        assertEquals(2uL, ColoringRules.afterRemoving(p, 10uL))
        val bottom = ColoringRules.detect(picture() + layer(10, "Layer 1"))!!
        assertEquals(1uL, ColoringRules.afterRemoving(bottom, 10uL))
    }

    @Test
    fun aDraggedButtonLandsInTheNearestPlace() {
        // five buttons 100 px apart
        assertEquals(2, ColoringRules.dropIndex(2, 0f, 100f, 5))
        assertEquals(2, ColoringRules.dropIndex(2, 49f, 100f, 5))
        assertEquals(3, ColoringRules.dropIndex(2, 51f, 100f, 5))
        assertEquals(1, ColoringRules.dropIndex(2, -60f, 100f, 5))
        assertEquals(4, ColoringRules.dropIndex(2, 1000f, 100f, 5))
        assertEquals(0, ColoringRules.dropIndex(2, -1000f, 100f, 5))
        assertEquals(2, ColoringRules.dropIndex(2, 300f, 0f, 5))
        assertEquals(2, ColoringRules.dropIndex(2, Float.NaN, 100f, 5))
        // the others stand aside
        val items = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("b", "c", "d", "a", "e"), ColoringRules.moved(items, 0, 3))
        assertEquals(listOf("e", "a", "b", "c", "d"), ColoringRules.moved(items, 4, 0))
        assertEquals(items, ColoringRules.moved(items, 2, 2))
        assertEquals(items, ColoringRules.moved(items, 7, 0))
    }

    @Test
    fun undoTellsNewLayerFromMakingThePicture() {
        // a layer he added: its name goes on to the layer, which is the tap's one thing
        assertEquals(ColoringRules.AfterUndo.GO_ON, ColoringRules.afterUndo("rename layer", stillColoring = true))
        assertEquals(ColoringRules.AfterUndo.STOP, ColoringRules.afterUndo("new layer", stillColoring = true))
        // making the picture: put back
        for (step in listOf("new layer", "rename layer", "reference layer on")) {
            assertEquals(step, ColoringRules.AfterUndo.PUT_BACK, ColoringRules.afterUndo(step, stillColoring = false))
        }
        // a layer button's step goes on; a stroke, a move or a removal stops
        assertEquals(ColoringRules.AfterUndo.GO_ON, ColoringRules.afterUndo("select layer", stillColoring = true))
        for (step in listOf("Brush stroke", "move layer", "delete layer", null)) {
            assertEquals("$step", ColoringRules.AfterUndo.STOP, ColoringRules.afterUndo(step, stillColoring = true))
        }
        // redo brings a new layer back with its name, and nothing else with it
        assertTrue(ColoringRules.redoTakesNext("new layer", "rename layer"))
        assertFalse(ColoringRules.redoTakesNext("new layer", "Brush stroke"))
        assertFalse(ColoringRules.redoTakesNext("select layer", "rename layer"))
        assertFalse(ColoringRules.redoTakesNext("new layer", null))
        // the history strip: a new layer is a place; its name and the layer buttons go with it
        assertFalse(ColoringRules.groupsWithBefore("new layer"))
        assertTrue(ColoringRules.groupsWithBefore("rename layer"))
        assertTrue(ColoringRules.groupsWithBefore("lock layer"))
        assertFalse(ColoringRules.groupsWithBefore("move layer"))
        assertFalse(ColoringRules.groupsWithBefore("delete layer"))
    }
}
