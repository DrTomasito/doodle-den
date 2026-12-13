package io.github.drtomasito.doodleden

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class KidBrushesTest {
    private val pencil = KidBrush(
        "pencil", "Pencil", KidBrushIcon.PENCIL,
        listOf(StockBrushName("Sketching", "6B Pencil"), StockBrushName("Sketching", "HB Pencil")),
    )

    @Test
    fun findsTheFirstChoiceInItsSet() {
        val library = listOf(
            "Inking" to listOf("Marker", "6B Pencil"),
            "Sketching" to listOf("Spearmint", "HB Pencil", "6B Pencil"),
        )
        assertEquals(1 to 2, KidBrushes.resolve(pencil, library))
    }

    @Test
    fun aMissingFirstChoiceFallsToTheNext() {
        val library = listOf("Sketching" to listOf("Spearmint", "HB Pencil"))
        assertEquals(0 to 1, KidBrushes.resolve(pencil, library))
    }

    @Test
    fun aBrushMovedToAnotherSetIsStillFound() {
        val library = listOf("Sketching" to listOf("Spearmint"), "My brushes" to listOf("6B Pencil"))
        assertEquals(1 to 0, KidBrushes.resolve(pencil, library))
    }

    @Test
    fun namesMatchWhateverTheirCase() {
        val library = listOf("sketching" to listOf("6b pencil"))
        assertEquals(0 to 0, KidBrushes.resolve(pencil, library))
    }

    @Test
    fun noneOfItsBrushesTakesTheFirstOfItsSet() {
        val library = listOf("Inking" to listOf("Marker"), "Sketching" to listOf("Spearmint", "Eskdale"))
        assertEquals(1 to 0, KidBrushes.resolve(pencil, library))
    }

    @Test
    fun nothingAtAllIsNone() {
        assertNull(KidBrushes.resolve(pencil, emptyList()))
        assertNull(KidBrushes.resolve(pencil, listOf("Inking" to listOf("Marker"))))
    }

    @Test
    fun theRailIsMarkerPencilCrayonPaintPenTheMarkerFirst() {
        assertEquals(listOf("marker", "pencil", "crayon", "paint", "pen"), KidBrushes.RAIL.map { it.id })
        assertEquals("marker", KidBrushes.DEFAULT.id)
        assertTrue(KidBrushes.RAIL.all { it.label.length <= 8 && it.stock.isNotEmpty() })
        // the spray can went into the tray
        assertFalse(KidBrushes.RAIL.any { it.id == "spray" })
        assertTrue(KidBrushes.inTray("spray"))
    }

    @Test
    fun theTrayHasEightToTenBrushesEachWithItsOwnIdAndLabel() {
        assertTrue(KidBrushes.MORE.size in 8..10)
        assertEquals(KidBrushes.RAIL + KidBrushes.MORE, KidBrushes.ALL)
        val all = KidBrushes.ALL + KidBrushes.ERASER
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.label }.toSet().size)
        assertTrue(KidBrushes.MORE.all { it.label.length <= 10 && it.stock.isNotEmpty() })
        assertTrue(KidBrushes.MORE.all { KidBrushes.inTray(it.id) })
        assertFalse(KidBrushes.RAIL.any { KidBrushes.inTray(it.id) })
        assertFalse(KidBrushes.inTray(null))
        assertEquals("watercolor", KidBrushes.byId("watercolor")?.id)
        assertNull(KidBrushes.byId("gone"))
    }

    @Test
    fun theEraserIsAHardRoundBrushAboutAFingertipWide() {
        assertEquals(StockBrushName("Basics", "Livingstone"), KidBrushes.ERASER.stock.first())
        assertEquals(50f, 2000f * KidBrushes.ERASER_SHARE, 0.01f)
    }

    @Test
    fun theSliderForAWidthIsFoundByHalving() {
        // as the engine has it: least + (most - least) × slider^2.2
        val width = { s: Float -> 1f + 1999f * Math.pow(s.toDouble(), 2.2).toFloat() }
        val s = KidBrushes.sliderFor(50f, width)
        assertEquals(50f, width(s), 0.05f)
        // past either end: the end
        assertEquals(1f, KidBrushes.sliderFor(5000f, width), 0f)
        assertEquals(0f, KidBrushes.sliderFor(0.5f, width), 0f)
    }

    /** Each brush's stock brushes are in the stock library, in the sets named (read from the core's list of them). */
    @Test
    fun everyChoiceIsAStockBrush() {
        val source = listOf(File("../../crates/core/src/stock_brushes.rs"), File("../crates/core/src/stock_brushes.rs"), File("crates/core/src/stock_brushes.rs"))
            .firstOrNull { it.isFile }
        assumeTrue("the core's stock brush list isn't beside the app", source != null)
        val library = mutableListOf<Pair<String, MutableList<String>>>()
        val setLine = Regex("""^StockSet \{ name: "([^"]+)"""")
        val brushLine = Regex("""^B \{ name: "([^"]+)"""")
        for (line in source!!.readLines()) {
            setLine.find(line)?.let { library.add(it.groupValues[1] to mutableListOf()) }
            brushLine.find(line)?.let { library.lastOrNull()?.second?.add(it.groupValues[1]) }
        }
        assertTrue("stock sets read", library.size > 10)
        for (kb in KidBrushes.ALL + KidBrushes.ERASER) {
            for (want in kb.stock) {
                val set = library.firstOrNull { it.first == want.set }
                assertNotNull("${kb.id}: no stock set ${want.set}", set)
                assertTrue("${kb.id}: no ${want.brush} in ${want.set}", want.brush in set!!.second)
            }
        }
    }
}
