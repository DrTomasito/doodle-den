package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5: the grown-ups' settings: the passcode pad, what Home and the drawing screen show, and a new canvas's shape. */
class SettingsRulesTest {
    // ---- the passcode pad ----

    @Test
    fun theRightCodeOpens() {
        val pad = PasscodePad()
        repeat(3) { pad.type(1) }
        assertEquals("111", pad.typed)
        assertFalse(pad.right)
        pad.type(1)
        assertTrue(pad.right)
        assertFalse(pad.wrong)
    }

    @Test
    fun aWrongCodeClearsAndSaysTryAgainUntilTheNextDigit() {
        val pad = PasscodePad()
        for (d in listOf(1, 2, 3, 4)) pad.type(d)
        assertFalse(pad.right)
        assertTrue(pad.wrong)
        assertEquals("", pad.typed)
        pad.type(1)
        assertFalse(pad.wrong)
        assertEquals("1", pad.typed)
        // no lock-out: the right code still opens after a wrong one
        repeat(3) { pad.type(1) }
        assertTrue(pad.right)
    }

    @Test
    fun deleteTakesTheLastDigitBack() {
        val pad = PasscodePad()
        pad.type(1)
        pad.type(7)
        pad.delete()
        assertEquals("1", pad.typed)
        pad.delete()
        pad.delete() // nothing left: stays empty
        assertEquals("", pad.typed)
        repeat(4) { pad.type(1) }
        assertTrue(pad.right)
    }

    @Test
    fun theCodeIs1111() {
        assertEquals("1111", PasscodePad.CODE)
        assertEquals(4, PasscodePad.LENGTH)
    }

    // ---- Home ----

    @Test
    fun toddlerSettingKeepsOnlyNewDrawingOnHome() {
        val all = listOf("New drawing", "New coloring picture", "New flip book", "Scan a drawing", "New comic", "New character")
        assertEquals(all, all.filter { SettingsRules.homeShows(it, toddler = false) })
        assertEquals(listOf("New drawing"), all.filter { SettingsRules.homeShows(it, toddler = true) })
        assertTrue(SettingsRules.cardMenu(toddler = false))
        assertFalse(SettingsRules.cardMenu(toddler = true))
    }

    // ---- the drawing screen ----

    @Test
    fun everyControlShowsUntilSwitchedOff() {
        val none = KidSettingsValues()
        for (c in DrawingControl.entries) assertTrue(c.name, SettingsRules.shows(c, none))
        val noHistory = KidSettingsValues(hidden = setOf(DrawingControl.HISTORY))
        assertFalse(SettingsRules.shows(DrawingControl.HISTORY, noHistory))
        assertTrue(SettingsRules.shows(DrawingControl.SIZE, noHistory))
    }

    @Test
    fun toddlerSettingPutsAwayAllButTheSizeOnTopOfTheSwitches() {
        val toddler = KidSettingsValues(toddler = true)
        assertTrue(SettingsRules.shows(DrawingControl.SIZE, toddler))
        for (c in DrawingControl.entries - DrawingControl.SIZE) assertFalse(c.name, SettingsRules.shows(c, toddler))
        // the size switched off too: off
        assertFalse(SettingsRules.shows(DrawingControl.SIZE, toddler.copy(hidden = setOf(DrawingControl.SIZE))))
    }

    @Test
    fun aboutEightControlsWithShortLabels() {
        assertEquals(9, DrawingControl.entries.size) // M15 added Flip book
        for (c in DrawingControl.entries) {
            assertTrue(c.label, c.label.length <= 16)
            assertTrue(c.explain, c.explain.isNotBlank())
        }
    }

    // ---- a new canvas's shape ----

    @Test
    fun aNewCanvasIsWideOnAWideScreenAndTallOnATallOne() {
        assertEquals(2400 to 1600, SettingsRules.canvasSize(2400, 1600, landscapeOnly = false))
        assertEquals(1600 to 2400, SettingsRules.canvasSize(1600, 2400, landscapeOnly = false))
    }

    @Test
    fun landscapeOnlyAlwaysMakesItWide() {
        assertEquals(2400 to 1600, SettingsRules.canvasSize(1600, 2400, landscapeOnly = true))
        assertEquals(2400 to 1600, SettingsRules.canvasSize(2400, 1600, landscapeOnly = true))
    }

    @Test
    fun aSquareOrUnmeasuredScreenGivesAWideCanvasOfAtLeastOnePixel() {
        assertEquals(1000 to 1000, SettingsRules.canvasSize(1000, 1000, landscapeOnly = false))
        assertEquals(1 to 1, SettingsRules.canvasSize(0, 0, landscapeOnly = false))
    }

    @Test
    fun theSamePixelsEitherWay() {
        val (w1, h1) = SettingsRules.canvasSize(2000, 1200, false)
        val (w2, h2) = SettingsRules.canvasSize(1200, 2000, false)
        assertEquals(w1 * h1, w2 * h2)
        assertEquals(w1, h2)
    }
}
