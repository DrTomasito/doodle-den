package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 11: a comic page's layouts, its picture, its layers, its bubbles and its Undo. */
class ComicTest {
    private val wideW = 2400
    private val wideH = 1600

    // ---- layouts ----

    @Test
    fun eachLayoutHasItsPanelsOnBothPages() {
        val counts = mapOf(
            ComicLayout.ONE to 1, ComicLayout.TWO to 2, ComicLayout.THREE to 3,
            ComicLayout.FOUR to 4, ComicLayout.BIG_TOP to 3, ComicLayout.SIX to 6,
        )
        for ((layout, n) in counts) {
            for (wide in listOf(true, false)) {
                val panels = ComicPages.unitPanels(layout, wide)
                assertEquals("$layout wide=$wide", n, panels.size)
                for (p in panels) {
                    assertTrue(p.left >= 0f && p.top >= 0f && p.right <= 1f && p.bottom <= 1f)
                    assertTrue(p.width > 0f && p.height > 0f)
                }
                // together they fill the page, none over another
                assertEquals(1.0, panels.sumOf { (it.width * it.height).toDouble() }, 1e-4)
            }
        }
    }

    @Test
    fun twoAndThreePanelsFollowThePagesLongSide() {
        val wide = ComicPages.unitPanels(ComicLayout.THREE, wide = true)
        assertTrue("side by side on a wide page", wide.all { it.top == 0f && it.bottom == 1f })
        val tall = ComicPages.unitPanels(ComicLayout.THREE, wide = false)
        assertTrue("one above the other on a tall page", tall.all { it.left == 0f && it.right == 1f })
    }

    @Test
    fun theBigPanelIsAcrossTheTopOverTwo() {
        val p = ComicPages.unitPanels(ComicLayout.BIG_TOP, wide = true)
        assertEquals(0f, p[0].left)
        assertEquals(1f, p[0].right)
        assertTrue(p[0].height > p[1].height)
        assertEquals(p[1].top, p[2].top)
    }

    @Test
    fun panelsKeepInsideTheMarginAndApartByTheGutter() {
        for (layout in ComicLayout.entries) {
            for ((w, h) in listOf(wideW to wideH, wideH to wideW)) {
                val m = minOf(w, h) * ComicPages.MARGIN
                val gutter = minOf(w, h) * ComicPages.GUTTER
                val panels = ComicPages.panels(layout, w, h)
                for (p in panels) {
                    assertTrue(p.left >= m - 0.5f && p.top >= m - 0.5f && p.right <= w - m + 0.5f && p.bottom <= h - m + 0.5f)
                }
                for (a in panels) for (b in panels) {
                    if (a === b) continue
                    val apartX = maxOf(b.left - a.right, a.left - b.right)
                    val apartY = maxOf(b.top - a.bottom, a.top - b.bottom)
                    assertTrue("$layout: panels apart by the gutter", maxOf(apartX, apartY) >= gutter - 0.5f)
                }
            }
        }
    }

    @Test
    fun thePictureIsWhiteRoundTheBordersBlackAndThePanelsClear() {
        val w = 600
        val h = 400
        val pic = ComicPages.picture(ComicLayout.FOUR, w, h)
        val panels = ComicPages.panels(ComicLayout.FOUR, w, h)
        fun at(x: Float, y: Float) = pic[y.toInt() * w + x.toInt()]
        assertEquals("the margin", ComicPages.WHITE, pic[0])
        for (p in panels) {
            assertEquals("inside a panel", ComicPages.CLEAR, at(p.centerX, p.centerY))
            assertEquals("its border", ComicPages.BLACK, at(p.left + 1, p.centerY))
            assertEquals("its border", ComicPages.BLACK, at(p.centerX, p.bottom - 1))
        }
        // the gutter between the top two panels
        assertEquals(ComicPages.WHITE, at((panels[0].right + panels[1].left) / 2f, panels[0].centerY))
    }

    // ---- its layers ----

    /** A drawing's layers as the engine keeps them (bottom to top). */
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

        fun facts(): List<LayerFacts> = stack.map { LayerFacts(it.id, it.name, true, it.locked, it.id == current, it.reference, plain = true) }
    }

    @Test
    fun aNewPageGetsDrawingUnderLockedPanels() {
        val f = FakeLayers()
        val panels = f.stack.first().id
        assertTrue(ComicSetup.run(f))
        assertEquals(listOf("Drawing", "Panels"), f.stack.map { it.name })
        val top = f.stack.last()
        assertEquals(panels, top.id)
        assertTrue(top.locked)
        assertTrue(top.reference)
        assertFalse(f.stack.first().locked)
        assertEquals("he draws on Drawing", f.stack.first().id, f.current)
        assertTrue(ComicRules.isComic(f.facts()))
    }

    @Test
    fun aDrawingOfMoreThanOneLayerIsLeftAlone() {
        val f = FakeLayers(start = 2)
        assertFalse(ComicSetup.run(f))
        assertEquals(listOf("Layer 1", "Layer 2"), f.stack.map { it.name })
    }

    @Test(expected = IllegalStateException::class)
    fun noRoomForTheDrawingLayerThrows() {
        ComicSetup.run(FakeLayers(start = 1, room = 1))
    }

    @Test
    fun onlyAReferenceLayerNamedPanelsMakesAComic() {
        fun l(name: String, reference: Boolean, plain: Boolean = true) = LayerFacts(1uL, name, true, true, false, reference, plain)
        assertTrue(ComicRules.isComic(listOf(l(" panels ", true))))
        assertFalse(ComicRules.isComic(listOf(l("Panels", false))))
        assertFalse(ComicRules.isComic(listOf(l("Outline", true))))
        assertFalse(ComicRules.isComic(listOf(l("Panels", true, plain = false))))
        assertFalse(ComicRules.isComic(emptyList()))
    }

    // ---- undo ----

    @Test
    fun aBubblesTwoStepsGoTogether() {
        assertTrue(ComicRules.undoGoesOn("merge down"))
        assertFalse(ComicRules.undoGoesOn("Brush stroke"))
        assertFalse(ComicRules.undoGoesOn(null))
        assertTrue(ComicRules.redoGoesOn("Imported Image"))
        assertFalse(ComicRules.redoGoesOn("merge down"))
        assertTrue(ComicRules.isBubbleMerge(ColoringRules.stepName("Redo merge down")))
        assertEquals("Imported Image", ColoringRules.stepName("Undo Imported Image"))
    }

    // ---- bubbles ----

    private val panels = ComicPages.panels(ComicLayout.FOUR, wideW, wideH)

    @Test
    fun aBubbleGoesWhereItIsPutAndStaysInItsPanel() {
        val p = panels[0]
        for (kind in BubbleKind.entries) for (size in BubbleSize.entries) {
            // (a little above the middle: room for the biggest, with its tail below it)
            val at = ComicPoint(p.centerX, p.top + p.height * 0.4f)
            val place = Bubbles.place(kind, size, at, panels, wideW, wideH)
            assertNotNull(place)
            place!!
            assertEquals(at.x, place.body.centerX, 0.5f)
            assertEquals(at.y, place.body.centerY, 0.5f)
            for (pt in Bubbles.shape(place).points) assertTrue("$kind $size inside its panel", p.contains(pt))
            assertTrue("the tail below it", place.tail.y > place.body.bottom)
        }
    }

    @Test
    fun aBubbleNearTheEdgeIsPushedBackIn() {
        val p = panels[3]
        for (kind in BubbleKind.entries) {
            for (at in listOf(ComicPoint(p.right - 2, p.bottom - 2), ComicPoint(p.left + 1, p.top + 1))) {
                val place = Bubbles.place(kind, BubbleSize.BIG, at, panels, wideW, wideH)!!
                val box = Bubbles.bounds(Bubbles.shape(place), place.edge)
                assertTrue("$kind inside", box.left >= p.left && box.top >= p.top && box.right <= p.right && box.bottom <= p.bottom)
            }
        }
    }

    @Test
    fun aBubblePutInTheGutterGoesInTheNearestPanel() {
        val a = panels[0]
        val b = panels[1]
        val gap = ComicPoint((a.right + b.left) / 2f - 1f, a.centerY)
        assertEquals(a, Bubbles.panelFor(gap, panels))
        val place = Bubbles.place(BubbleKind.SPEECH, BubbleSize.SMALL, gap, panels, wideW, wideH)!!
        assertTrue(a.contains(ComicPoint(place.body.right, place.body.centerY)))
    }

    @Test
    fun aSmallPanelMakesTheBubbleSmaller() {
        val tiny = listOf(ComicRect(100f, 100f, 400f, 300f))
        val place = Bubbles.place(BubbleKind.THOUGHT, BubbleSize.BIG, ComicPoint(250f, 200f), tiny, wideW, wideH)!!
        assertTrue(place.body.width < wideH * BubbleSize.BIG.share)
        for (pt in Bubbles.shape(place).points) assertTrue(tiny[0].contains(pt))
    }

    @Test
    fun theTailLeansToThePanelsMiddle() {
        val p = panels[0]
        val left = Bubbles.place(BubbleKind.SPEECH, BubbleSize.SMALL, ComicPoint(p.left + 10, p.centerY), panels, wideW, wideH)!!
        assertTrue(left.tail.x > left.body.centerX)
        val right = Bubbles.place(BubbleKind.SPEECH, BubbleSize.SMALL, ComicPoint(p.right - 10, p.centerY), panels, wideW, wideH)!!
        assertTrue(right.tail.x < right.body.centerX)
    }

    @Test
    fun biggerSizesMakeBiggerBubbles() {
        val p = ComicPages.panels(ComicLayout.ONE, wideW, wideH)
        val at = ComicPoint(p[0].centerX, p[0].centerY)
        val widths = BubbleSize.entries.map { Bubbles.place(BubbleKind.SPEECH, it, at, p, wideW, wideH)!!.body.width }
        assertEquals(widths.sorted(), widths)
        assertTrue(widths.first() < widths.last())
    }

    @Test
    fun aThoughtHasLittleCirclesAndTheOthersNone() {
        val p = panels[0]
        val at = ComicPoint(p.centerX, p.centerY)
        fun shape(kind: BubbleKind) = Bubbles.shape(Bubbles.place(kind, BubbleSize.MEDIUM, at, panels, wideW, wideH)!!)
        assertEquals(3, shape(BubbleKind.THOUGHT).apart.size)
        assertTrue(shape(BubbleKind.SPEECH).apart.isEmpty())
        assertTrue(shape(BubbleKind.SHOUT).apart.isEmpty())
    }

    @Test
    fun aBubbleThatJustFitsNeverFails() {
        assertEquals(5f, Bubbles.keepWithin(9f, 0f, 5f))
        assertEquals(2f, Bubbles.keepWithin(9f, 2.00001f, 1.99999f), 1e-3f)
        // panels of every size round a bubble's that only just fits
        for (side in 60..400 step 7) {
            val panel = listOf(ComicRect(10f, 10f, 10f + side * 1.7f, 10f + side.toFloat()))
            for (kind in BubbleKind.entries) for (size in BubbleSize.entries) {
                Bubbles.place(kind, size, ComicPoint(20f, 20f), panel, wideW, wideH)?.let { Bubbles.shape(it) }
            }
        }
    }

    @Test
    fun noPanelsNoBubble() {
        assertNull(Bubbles.place(BubbleKind.SPEECH, BubbleSize.SMALL, ComicPoint(10f, 10f), emptyList(), wideW, wideH))
    }
}
