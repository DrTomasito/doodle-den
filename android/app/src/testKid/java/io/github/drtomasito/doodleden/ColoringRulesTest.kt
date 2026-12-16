package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 2: what makes a coloring picture, what each button does, when Stay inside is on, and Undo's steps. */
class ColoringRulesTest {
    private fun layer(id: Int, name: String, current: Boolean = false, reference: Boolean = false, plain: Boolean = true, visible: Boolean = true, locked: Boolean = false) =
        LayerFacts(id.toULong(), name, visible, locked, current, reference, plain)

    /** As the engine lists them: top first. */
    private fun coloring(current: String = "Outline") = listOf(
        layer(3, "Outline", current = current == "Outline", reference = true),
        layer(2, "Color", current = current == "Color"),
        layer(1, "Background", current = current == "Background"),
    )

    @Test
    fun threeNamedLayersWithTheOutlineAsReferenceAreAColoringPicture() {
        val p = ColoringRules.detect(coloring())
        assertNotNull(p)
        assertEquals(3uL, p!!.outline.id)
        assertEquals(2uL, p.color.id)
        assertEquals(1uL, p.background.id)
        assertEquals(ColoringLayer.OUTLINE, p.current)
        assertEquals(ColoringLayer.COLOR, ColoringRules.detect(coloring("Color"))?.current)
        assertEquals(ColoringLayer.BACKGROUND, ColoringRules.detect(coloring("Background"))?.current)
    }

    @Test
    fun namesAreReadWithoutCaseOrSpacesAndInAnyOrder() {
        val layers = listOf(layer(1, " background"), layer(3, "OUTLINE ", reference = true), layer(2, "color"))
        assertNotNull(ColoringRules.detect(layers))
    }

    @Test
    fun anythingElseIsAnOrdinaryDrawing() {
        // a new drawing
        assertNull(ColoringRules.detect(listOf(layer(1, "Layer 1", current = true))))
        // the Outline not the reference layer
        assertNull(ColoringRules.detect(coloring().map { it.copy(reference = false) }))
        // another layer is the reference
        assertNull(ColoringRules.detect(coloring().map { it.copy(reference = it.name == "Color") }))
        // a fourth layer
        assertNull(ColoringRules.detect(coloring() + layer(4, "Layer 4")))
        // a group or a mask among them
        assertNull(ColoringRules.detect(coloring().map { if (it.name == "Color") it.copy(plain = false) else it }))
        // a name twice
        assertNull(ColoringRules.detect(listOf(layer(3, "Outline", reference = true), layer(2, "Color"), layer(1, "Color"))))
        // a name missing
        assertNull(ColoringRules.detect(listOf(layer(3, "Outline", reference = true), layer(2, "Color"), layer(1, "Layer 1"))))
        assertNull(ColoringRules.detect(emptyList()))
    }

    @Test
    fun theLayersAreMadeBottomUpAsBackgroundColorOutline() {
        assertEquals(listOf("Background", "Color", "Outline"), ColoringRules.MADE_BOTTOM_UP.map { it.label })
        // the buttons go top to bottom as the layers lie
        assertEquals(listOf("Outline", "Color", "Background"), ColoringLayer.entries.map { it.label })
    }

    @Test
    fun eachButtonSelectsItsLayerAndOnlyOutlineUnlocksTheOutline() {
        assertEquals(LayerPlan(ColoringLayer.OUTLINE, lockOutline = false), ColoringRules.plan(ColoringLayer.OUTLINE))
        assertEquals(LayerPlan(ColoringLayer.COLOR, lockOutline = true), ColoringRules.plan(ColoringLayer.COLOR))
        assertEquals(LayerPlan(ColoringLayer.BACKGROUND, lockOutline = true), ColoringRules.plan(ColoringLayer.BACKGROUND))
    }

    @Test
    fun stayInsideIsOnForABrushOrTheEraserOnColorWithItsSwitchOn() {
        val layers = ColoringLayer.entries + listOf(null)
        for (layer in layers) {
            for (switchOn in listOf(true, false)) {
                for (tool in ColoringTool.entries) {
                    val want = layer == ColoringLayer.COLOR && switchOn && (tool == ColoringTool.BRUSH || tool == ColoringTool.ERASER)
                    assertEquals("$layer, switch $switchOn, $tool", want, ColoringRules.stayInside(layer, switchOn, tool))
                }
            }
        }
    }

    @Test
    fun anOrdinaryDrawingStaysInsideWithItsSwitchOnAndAFlipBookNever() {
        assertEquals(true, ColoringRules.drawingStayInside(switchOn = true, flipBook = false))
        assertEquals(false, ColoringRules.drawingStayInside(switchOn = false, flipBook = false))
        assertEquals(false, ColoringRules.drawingStayInside(switchOn = true, flipBook = true))
        // the button: on an ordinary drawing only (a coloring picture has its own on its bar)
        assertEquals(true, ColoringRules.drawingStayInsideOffered(coloringPicture = false, flipBook = false))
        assertEquals(false, ColoringRules.drawingStayInsideOffered(coloringPicture = true, flipBook = false))
        assertEquals(false, ColoringRules.drawingStayInsideOffered(coloringPicture = false, flipBook = true))
    }

    @Test
    fun fillShowsOnColorAndBackgroundAndStayInsideOnColor() {
        assertFalse(ColoringRules.fillOffered(ColoringLayer.OUTLINE))
        assertTrue(ColoringRules.fillOffered(ColoringLayer.COLOR))
        assertTrue(ColoringRules.fillOffered(ColoringLayer.BACKGROUND))
        assertFalse(ColoringRules.fillOffered(null))
        assertTrue(ColoringRules.stayInsideOffered(ColoringLayer.COLOR))
        assertFalse(ColoringRules.stayInsideOffered(ColoringLayer.OUTLINE))
        assertFalse(ColoringRules.stayInsideOffered(ColoringLayer.BACKGROUND))
    }

    @Test
    fun eachLayerStartsWithItsOwnBrushAndColour() {
        assertEquals(LayerTool("marker", 0x1E1E1E), ColoringRules.defaultTool(ColoringLayer.OUTLINE))
        assertEquals("marker", ColoringRules.defaultTool(ColoringLayer.COLOR).brushId)
        assertEquals("paint", ColoringRules.defaultTool(ColoringLayer.BACKGROUND).brushId)
        // each a brush button there is, and the Outline black (a swatch)
        val ids = KidBrushes.ALL.map { it.id }
        for (which in ColoringLayer.entries) assertTrue(ColoringRules.defaultTool(which).brushId in ids)
        assertTrue(KidPalette.any { it.first == ColoringRules.defaultTool(ColoringLayer.OUTLINE).color })
        assertTrue(KidPalette.any { it.first == ColoringRules.defaultTool(ColoringLayer.COLOR).color })
    }

    @Test
    fun undoNoticesNameTheirStep() {
        assertEquals("select layer", ColoringRules.stepName("Undo select layer"))
        assertEquals("lock layer", ColoringRules.stepName("Redo lock layer"))
        assertEquals("Brush stroke", ColoringRules.stepName("Undo Brush stroke"))
        assertNull(ColoringRules.stepName("Undo"))
        assertNull(ColoringRules.stepName("Redo "))
        assertNull(ColoringRules.stepName("Saved"))
        assertNull(ColoringRules.stepName(null))
    }

    @Test
    fun layerSwitchesAndSetupAreToldApartFromDrawing() {
        for (step in listOf("select layer", "lock layer", "unlock layer", "Unlock layer")) assertTrue(step, ColoringRules.isLayerSwitch(step))
        for (step in listOf(null, "Brush stroke", "Toggle visibility", "new layer", "Lock Layer Group")) assertFalse("$step", ColoringRules.isLayerSwitch(step))
        for (step in listOf("new layer", "rename layer", "reference layer on")) assertTrue(step, ColoringRules.isSetup(step))
        for (step in listOf(null, "select layer", "Brush stroke", "reference layer off")) assertFalse("$step", ColoringRules.isSetup(step))
        assertTrue(ColoringRules.MOST_STEPS_A_TAP >= 3)
    }

    @Test
    fun theCanvasFitsLeftOfTheColoringBar() {
        val top = ScreenBox(0f, 0f, 2000f, 100f)
        val rail = ScreenBox(0f, 100f, 120f, 900f)
        val bar = ScreenBox(1760f, 200f, 2000f, 800f)
        val fit = KidFit.insets(2000f, 1000f, top, rail, null, 10f, right = bar)
        assertEquals(250f, fit.right, 0.01f)
        assertEquals(130f, fit.left, 0.01f)
        // without the bar, as before
        assertEquals(10f, KidFit.insets(2000f, 1000f, top, rail, null, 10f).right, 0.01f)
    }

    // ---- polish: Fill and Stay inside tapped ----

    @Test
    fun fillTappedAgainLeavesFill() {
        assertEquals(FillState(filling = true, stayInside = true), ColoringRules.tapFill(filling = false, stayInside = true))
        assertEquals(FillState(filling = false, stayInside = true), ColoringRules.tapFill(filling = true, stayInside = true))
        assertEquals(FillState(filling = false, stayInside = false), ColoringRules.tapFill(filling = true, stayInside = false))
    }

    @Test
    fun stayInsideTappedWhileFillingLeavesFillAndStaysOn() {
        assertEquals(FillState(filling = false, stayInside = true), ColoringRules.tapStayInside(filling = true, stayInside = true))
        assertEquals(FillState(filling = false, stayInside = true), ColoringRules.tapStayInside(filling = true, stayInside = false))
        // not filling: the switch turns over
        assertEquals(FillState(filling = false, stayInside = false), ColoringRules.tapStayInside(filling = false, stayInside = true))
        assertEquals(FillState(filling = false, stayInside = true), ColoringRules.tapStayInside(filling = false, stayInside = false))
    }

    @Test
    fun whileFillingStayInsideNeverShowsAsTheToolInUse() {
        assertFalse(ColoringRules.stayInsideShownOn(filling = true, stayInside = true))
        assertFalse(ColoringRules.stayInsideShownOn(filling = true, stayInside = false))
        assertTrue(ColoringRules.stayInsideShownOn(filling = false, stayInside = true))
        assertFalse(ColoringRules.stayInsideShownOn(filling = false, stayInside = false))
    }

    // M7: Magic scribble

    @Test
    fun magicShowsOnTheColorLayerOnly() {
        assertTrue(ColoringRules.magicOffered(ColoringLayer.COLOR))
        assertFalse(ColoringRules.magicOffered(ColoringLayer.OUTLINE))
        assertFalse(ColoringRules.magicOffered(ColoringLayer.BACKGROUND))
        assertFalse(ColoringRules.magicOffered(null))
    }

    @Test
    fun magicThatFilledNothingAsksForAScribbleFirst() {
        assertNull(ColoringRules.magicSaid(1))
        assertNull(ColoringRules.magicSaid(12))
        assertEquals("Scribble a color inside a shape first", ColoringRules.magicSaid(0))
        assertEquals(ColoringRules.MAGIC_FAILED, ColoringRules.magicSaid(-1))
    }
}
