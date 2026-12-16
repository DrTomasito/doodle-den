package io.github.drtomasito.doodleden

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 9: a flip book from paper's rules, and its frames made from a list of pages (no scanner, no engine). */
class PaperFlipBookTest {
    // ---- how many pages ----

    @Test
    fun aFlipBookTakesTwelvePagesAtMost() {
        assertEquals(12, PaperFlipBook.roomFor(0))
        assertEquals(7, PaperFlipBook.roomFor(5))
        assertEquals(0, PaperFlipBook.roomFor(12))
        assertEquals(0, PaperFlipBook.roomFor(20))
    }

    @Test
    fun theScannerIsToldHowManyMorePagesThereIsRoomFor() {
        assertEquals(12, PaperFlipBook.scannerLimit(0))
        assertEquals(3, PaperFlipBook.scannerLimit(9))
        // the scanner wants at least one
        assertEquals(1, PaperFlipBook.scannerLimit(12))
    }

    @Test
    fun pagesPastTheTwelfthAreLeftOutTheFirstKept() {
        val incoming = (1..15).toList()
        assertEquals((1..12).toList(), PaperFlipBook.take(0, incoming))
        assertEquals(listOf(1, 2), PaperFlipBook.take(10, incoming))
        assertEquals(emptyList<Int>(), PaperFlipBook.take(12, incoming))
    }

    // ---- where the pages go ----

    @Test
    fun theCanvasIsTheScreenLyingDownOrStandingUpAsTheFirstPageIs() {
        assertEquals(2400 to 1600, PaperFlipBook.canvasFor(2048, 1448, 2400, 1600))
        assertEquals(1600 to 2400, PaperFlipBook.canvasFor(1448, 2048, 2400, 1600))
    }

    @Test
    fun theFirstPageIsFittedInTheMiddle() {
        val at = PaperFlipBook.place(2000, 1000, null, 2400, 1600)
        assertEquals(Placement(0f, 200f, 2400f, 1200f), at)
    }

    @Test
    fun aPageOfAboutTheFirstsShapeGoesExactlyWhereTheFirstWent() {
        val first = PaperFlipBook.place(2048, 1448, null, 2400, 1600)
        // cropped a little differently by the scanner: no jump
        assertEquals(first, PaperFlipBook.place(2048, 1420, first, 2400, 1600))
        assertEquals(first, PaperFlipBook.place(2000, 1448, first, 2400, 1600))
        // the same shape at another size
        assertEquals(first, PaperFlipBook.place(1024, 724, first, 2400, 1600))
    }

    @Test
    fun aPageOfAnotherShapeIsFittedIntoTheCanvas() {
        val first = PaperFlipBook.place(2048, 1448, null, 2400, 1600)
        // turned the other way
        val turned = PaperFlipBook.place(1448, 2048, first, 2400, 1600)
        assertEquals(PaperToLines.fit(1448, 2048, 2400, 1600), turned)
        assertTrue(turned.height <= 1600f + 0.01f && turned.width < first.width)
    }

    @Test
    fun aPagesPictureOnThePagesScreenIsSmall() {
        assertEquals(360 to 240, PaperFlipBook.thumbSize(2400, 1600))
        assertEquals(240 to 360, PaperFlipBook.thumbSize(1600, 2400))
    }

    @Test
    fun thePagesCardsFitTheirShape() {
        assertEquals(1.5f, PaperFlipBook.ratio(2400, 1600), 0.001f)
        assertEquals(1.5f, PaperFlipBook.ratio(0, 0), 0.001f)
        assertEquals(1, PaperFlipBook.columns(150f, 200f))
        assertEquals(3, PaperFlipBook.columns(700f, 200f))
        assertEquals(4, PaperFlipBook.columns(1600f, 200f))
    }

    // ---- what is said ----

    @Test
    fun whatIsSaid() {
        assertEquals("Getting page 2 of 5 ready…", PaperFlipBook.cleaningLabel(2, 5))
        assertEquals("1 page", PaperFlipBook.pagesLabel(1))
        assertEquals("5 pages", PaperFlipBook.pagesLabel(5))
        assertNull(PaperFlipBook.note(0, 0))
        assertEquals("1 page didn't work.", PaperFlipBook.note(1, 0))
        assertEquals("2 pages didn't work. A flip book takes 12 pages.", PaperFlipBook.note(2, 3))
        assertEquals("A flip book takes 12 pages.", PaperFlipBook.note(0, 1))
        assertNull(PaperFlipBook.madeNote(5, 5))
        assertEquals("Only 4 pages fit in the flip book.", PaperFlipBook.madeNote(4, 5))
    }

    // ---- the frames made from the pages ----

    /** A new drawing's layers (one to start: the first page), as the engine keeps them, for [PaperFlipSetup]. */
    private class FakeDrawing(start: Int = 1, private val room: Int = 50, private val unreadable: Set<Int> = emptySet()) : FrameSteps {
        val stack = mutableListOf<Pair<ULong, Int>>() // a layer's id, and the page on it
        var current = 0uL
        var flipBook = false
        val calls = mutableListOf<String>()
        private var next = 1uL

        init {
            repeat(start) { stack += next++ to 0 }
            current = stack.lastOrNull()?.first ?: 0uL
        }

        override fun ids(): List<ULong> = stack.map { it.first }

        override fun select(id: ULong) {
            calls += "select $id"
            current = id
        }

        override suspend fun addFrame(page: Int): FrameAdded {
            calls += "page $page"
            if (page in unreadable) return FrameAdded.Unreadable
            if (stack.size >= room) return FrameAdded.NoRoom
            val id = next++
            stack.add(stack.indexOfFirst { it.first == current } + 1, id to page)
            current = id
            return FrameAdded.Made(id)
        }

        override fun flipBookOn() {
            calls += "flip book on"
            flipBook = true
        }

        val pagesInOrder: List<Int> get() = stack.map { it.second }
    }

    @Test
    fun eachPageBecomesAFrameInTheOrderScannedTheFirstCurrent() = runBlocking {
        val d = FakeDrawing()
        val made = PaperFlipSetup.run(5, d)
        assertEquals(PaperFlipSetup.Made(frames = 5, unreadable = 0, full = false), made)
        assertEquals(listOf(0, 1, 2, 3, 4), d.pagesInOrder)
        assertTrue(d.flipBook)
        // the first frame (the first page) is current as it opens
        assertEquals(1uL, d.current)
        // a flip book once the frames are in
        assertEquals("flip book on", d.calls[d.calls.size - 2])
    }

    @Test
    fun onePageIsAFlipBookOfOneFrame() = runBlocking {
        val d = FakeDrawing()
        assertEquals(PaperFlipSetup.Made(1, 0, false), PaperFlipSetup.run(1, d))
        assertEquals(listOf(0), d.pagesInOrder)
        assertTrue(d.flipBook)
    }

    @Test
    fun aPageThatCantBeReadIsLeftOutTheOthersKept() = runBlocking {
        val d = FakeDrawing(unreadable = setOf(2))
        val made = PaperFlipSetup.run(5, d)
        assertEquals(PaperFlipSetup.Made(frames = 4, unreadable = 1, full = false), made)
        assertEquals(listOf(0, 1, 3, 4), d.pagesInOrder)
    }

    @Test
    fun onceTheDrawingIsFullTheRestAreLeftOut() = runBlocking {
        val d = FakeDrawing(room = 3)
        val made = PaperFlipSetup.run(6, d)
        assertEquals(PaperFlipSetup.Made(frames = 3, unreadable = 0, full = true), made)
        assertEquals(listOf(0, 1, 2), d.pagesInOrder)
        // no page asked for after the one that didn't fit
        assertFalse("page 4" in d.calls)
        assertTrue(d.flipBook)
    }

    @Test
    fun aDrawingNotOfOneLayerIsLeftAsItIs() = runBlocking {
        val d = FakeDrawing(start = 2)
        assertNull(PaperFlipSetup.run(3, d))
        assertTrue(d.calls.isEmpty())
        assertFalse(d.flipBook)
    }
}
