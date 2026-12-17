package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Polish round 3: the sure test of a blank drawing, from its saved files (Robolectric: for Android's org.json). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BlankRulesTest {
    private val json = """{"format":"procraft-artwork","version":1,"name":"Drawing","document":{"layers":[]}}"""
    private val clear: (String) -> Boolean? = { true }

    @Test
    fun clearLayersAreBlank() {
        assertTrue(BlankRules.blank(json, listOf("1.png", "1.thumb.png", "2.png"), plays = false, clear))
        // a layer with no file is clear
        assertTrue(BlankRules.blank(json, emptyList(), plays = false, clear))
    }

    @Test
    fun onePaintedPixelKeepsIt() {
        assertFalse(BlankRules.blank(json, listOf("1.png", "2.png"), plays = false) { it == "1.png" })
    }

    @Test
    fun anythingUnreadableKeepsIt() {
        assertFalse(BlankRules.blank(null, listOf("1.png"), plays = false, clear))
        assertFalse(BlankRules.blank(json, null, plays = false, clear))
        assertFalse(BlankRules.blank("not json", listOf("1.png"), plays = false, clear))
        assertFalse(BlankRules.blank("{}", listOf("1.png"), plays = false, clear))
        assertFalse(BlankRules.blank(json, listOf("1.png"), plays = false) { null })
    }

    @Test
    fun aFlipBookWithMoreThanOneFrameIsKept() {
        assertFalse(BlankRules.blank(json, listOf("1.png", "2.png"), plays = true, clear))
        assertTrue(BlankRules.blank(json, listOf("1.png"), plays = true, clear))
    }

    @Test
    fun otherKindsOfContentKeepIt() {
        assertFalse(BlankRules.blank(json, listOf("1.png", "1.vector"), plays = false, clear))
        assertFalse(BlankRules.blank(json, listOf("1.png", "1.layerdata"), plays = false, clear))
        assertFalse(BlankRules.blank(json, listOf("1.png", "1.store"), plays = false, clear))
        assertFalse(BlankRules.blank(json, listOf("1.png", "1-00ff.outside"), plays = false, clear))
        val withModel = """{"document":{},"model":{"x":1}}"""
        assertFalse(BlankRules.blank(withModel, listOf("1.png"), plays = false, clear))
        val withOutside = """{"document":{},"outside":[[1,2]]}"""
        assertFalse(BlankRules.blank(withOutside, listOf("1.png"), plays = false, clear))
        // empty or null ones say nothing
        assertTrue(BlankRules.blank("""{"document":{},"outside":[],"model":null}""", listOf("1.png"), plays = false, clear))
    }

    @Test
    fun theQuestionCountsThem() {
        assertEquals("No blank drawings.", tidyQuestion(0))
        assertEquals("1 blank drawing. Remove it?", tidyQuestion(1))
        assertEquals("3 blank drawings. Remove them?", tidyQuestion(3))
    }
}
