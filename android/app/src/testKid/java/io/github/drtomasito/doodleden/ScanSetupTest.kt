package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 5: what a scan becomes, by the preview's choice: its picture and the new drawing's layers. */
class ScanSetupTest {
    /** A drawing's layers as the engine keeps them (bottom to top), for [ScanSetup] to work on. */
    private class FakeLayers(start: Int = 1, private val room: Int = 10) : LayerSteps {
        class L(val id: ULong, var name: String, var locked: Boolean = false, var reference: Boolean = false)

        val stack = mutableListOf<L>()
        var current: ULong = 0uL
        private var next = 1uL

        init {
            repeat(start) { stack += L(next, "Layer $next").also { next++ } }
            current = stack.lastOrNull()?.id ?: 0uL
        }

        private fun of(id: ULong) = stack.first { it.id == id }

        override fun ids(): List<ULong> = stack.map { it.id }

        override fun select(id: ULong) {
            current = of(id).id
        }

        override fun add(): ULong {
            if (stack.size >= room) return 0uL
            val l = L(next++, "Layer ${stack.size + 1}")
            stack.add(stack.indexOfFirst { it.id == current } + 1, l)
            current = l.id
            return l.id
        }

        override fun move(id: ULong, index: UInt): Boolean {
            val l = of(id)
            stack.remove(l)
            stack.add(index.toInt().coerceAtMost(stack.size), l)
            return true
        }

        override fun rename(id: ULong, name: String) {
            of(id).name = name
        }

        override fun reference(id: ULong, on: Boolean) {
            of(id).reference = on
        }

        override fun lock(id: ULong, on: Boolean) {
            of(id).locked = on
        }

        /** As the kid screens see the layers. */
        fun facts(): List<LayerFacts> = stack.map { LayerFacts(it.id, it.name, true, it.locked, it.id == current, it.reference, plain = true) }
    }

    @Test
    fun keepMyColorsMakesAPlainDrawingWithTheScanLockedUnderABlankLayer() {
        val layers = FakeLayers()
        val scan = layers.stack.single().id
        assertTrue(ScanSetup.run(ScanMode.COLORS, layers))
        assertEquals(2, layers.stack.size)
        val (bottom, top) = layers.stack
        assertEquals("the scan at the bottom", scan, bottom.id)
        assertEquals("My paper drawing", bottom.name)
        assertTrue("the scan locked", bottom.locked)
        assertFalse("the scan a normal layer, not the reference", bottom.reference)
        assertEquals("the blank layer above it chosen", top.id, layers.current)
        assertFalse(top.locked)
        // not a coloring picture: the plain drawing screen
        assertNull(ColoringRules.detect(layers.facts()))
    }

    @Test
    fun justMyLinesStillMakesAColoringPictureOnColor() {
        val layers = FakeLayers()
        val lines = layers.stack.single().id
        assertTrue(ScanSetup.run(ScanMode.LINES, layers))
        assertEquals(listOf("Background", "Color", "Outline"), layers.stack.map { it.name })
        assertEquals(lines, layers.stack.last().id)
        val picture = ColoringRules.detect(layers.facts())
        assertNotNull("a coloring picture", picture)
        assertEquals(ColoringLayer.COLOR, picture!!.current)
        assertTrue(picture.outline.locked && picture.outline.reference)
    }

    @Test
    fun aDrawingOfMoreThanOneLayerIsLeftAsItIs() {
        for (mode in ScanMode.entries) {
            val layers = FakeLayers(start = 2)
            assertFalse(ScanSetup.run(mode, layers))
            assertEquals(listOf("Layer 1", "Layer 2"), layers.stack.map { it.name })
            assertFalse(layers.stack.any { it.locked })
        }
    }

    @Test(expected = IllegalStateException::class)
    fun noRoomForTheBlankLayerIsAnError() {
        ScanSetup.run(ScanMode.COLORS, FakeLayers(room = 1))
    }

    // ---- the picture for each choice ----

    private val w = 120
    private val h = 90

    /** White paper with a red patch in the middle. */
    private fun redPatch() = ScanSource(
        IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 40 until 80 && y in 30 until 60) 0xFFDC1E1E.toInt() else 0xFFFFFFFF.toInt()
        },
        w,
        h,
    )

    @Test
    fun switchingTheChoiceMakesTheOtherPicture() {
        val source = redPatch()
        val lines = source.argb(ScanMode.LINES, 0.5f, 0f)
        val colors = source.argb(ScanMode.COLORS, 0.5f, 0f)
        val mid = 45 * w + 60
        // lines: the palette's black; colours: still red
        assertEquals(PaperToLines.LINE_RGB, lines[mid] and 0xFFFFFF)
        assertTrue((colors[mid] shr 16) and 0xFF > 180)
        assertTrue((colors[mid] shr 8) and 0xFF < 20)
        // both: the paper see-through
        assertEquals(0, lines[5] ushr 24)
        assertEquals(0, colors[5] ushr 24)
        // and back again: the same lines as before
        assertTrue(lines.contentEquals(source.argb(ScanMode.LINES, 0.5f, 0f)))
    }

    @Test
    fun theChoiceStartsOnJustMyLines() {
        assertEquals(ScanMode.LINES, ScanMode.entries.first())
    }
}
