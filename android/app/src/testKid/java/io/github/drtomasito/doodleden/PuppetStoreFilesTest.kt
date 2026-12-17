package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Animation A2: a puppet's folder on disk is never lost or damaged: his moves survive every
 * failed or cut-off save, a file from a newer app is left alone, a broken one is set aside, and
 * forgetting an odd id deletes nothing. (Folders and text files only: no pictures.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PuppetStoreFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "drawing-1"

    private fun puppetText(name: String = id) = PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 1200, 800, id = name).toJson()

    /** A kept puppet: its file (marked [mark] in its drawing name) and one of his moves. */
    private fun kept(root: File, mark: String = "old"): File {
        val dir = File(root, id)
        File(dir, "parts").mkdirs()
        File(dir, PuppetStore.FILE).writeText(PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 1200, 800, id = id, drawing = mark).toJson())
        File(dir, "moves").mkdirs()
        File(dir, "moves/jump.json").writeText("his jump")
        return dir
    }

    /** A whole new puppet, not yet in place (named as save names one, being written). */
    private fun PuppetStore.fresh(): File {
        val f = File(root, "$id.new-1")
        writing("$id.new-1")
        File(f, "parts").mkdirs()
        File(f, PuppetStore.FILE).writeText(PuppetSkeletons.defaultPuppet(Skeleton.TWO_LEGS, 1200, 800, id = id, drawing = "new").toJson())
        return f
    }

    /** A rename that fails on the calls numbered in [failing] (1 is the first). */
    private fun failingOn(vararg failing: Int): (File, File) -> Boolean {
        var n = 0
        return { a, b ->
            n++
            if (n in failing) false else a.renameTo(b)
        }
    }

    private fun drawingOf(store: PuppetStore) = (store.read(id) as PuppetRead.Ok).value.drawing

    private fun movesKept(root: File) = assertEquals("his moves", "his jump", File(root, "$id/moves/jump.json").readText())

    private fun leftovers(root: File) = root.listFiles()!!.map { it.name }.filter { it != id }

    @Test
    fun aNewPuppetTakesTheOldOnesPlaceAndKeepsHisMoves() {
        val root = tmp.newFolder("p")
        kept(root)
        val store = PuppetStore(root)
        store.swapIn(id, store.fresh())
        assertEquals("new", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun theOldPuppetCantBeMovedAside() {
        val root = tmp.newFolder("p")
        kept(root)
        val store = PuppetStore(root, failingOn(1))
        val f = store.fresh()
        assertThrows { store.swapIn(id, f) }
        f.deleteRecursively() // (as save's finally does)
        assertEquals("old", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun theNewPuppetCantBePutInPlace() {
        val root = tmp.newFolder("p")
        kept(root)
        val store = PuppetStore(root, failingOn(2))
        val f = store.fresh()
        assertThrows { store.swapIn(id, f) }
        f.deleteRecursively()
        assertEquals("old", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun theOldOneCantBePutBackEitherSoItIsNextTime() {
        val root = tmp.newFolder("p")
        kept(root)
        val failing = PuppetStore(root, failingOn(2, 3))
        val f = failing.fresh()
        assertThrows { failing.swapIn(id, f) }
        f.deleteRecursively()
        assertFalse("the real folder is missing for now", File(root, id).exists())
        assertTrue("the old one is aside", root.listFiles()!!.any { it.name.startsWith("$id.old-") })
        // next time the puppet is touched: put back
        val store = PuppetStore(root)
        assertEquals("old", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun hisMovesCantBeMovedAcrossSoTheyAreNextTime() {
        val root = tmp.newFolder("p")
        kept(root)
        // renames: old aside (1), new in (2), moves across (3) fails
        PuppetStore(root, failingOn(3)).let { it.swapIn(id, it.fresh()) }
        assertFalse(File(root, "$id/moves").exists())
        assertTrue("the old folder is kept, holding his moves", root.listFiles()!!.any { it.name.startsWith("$id.old-") && File(it, "moves/jump.json").isFile })
        val store = PuppetStore(root)
        assertEquals("new", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun killedBetweenTheTwoRenamesTheOldPuppetIsPutBack() {
        val root = tmp.newFolder("p")
        kept(root).renameTo(File(root, "$id.old-5"))
        File(root, "$id.new-6/parts").mkdirs() // half written
        val store = PuppetStore(root)
        assertTrue(store.has(id))
        assertEquals("old", drawingOf(store))
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun killedBeforeHisMovesWereMovedAcrossTheyAre() {
        val root = tmp.newFolder("p")
        kept(root).renameTo(File(root, "$id.old-5"))
        PuppetStore(root).fresh().renameTo(File(root, id))
        File(root, "$id/moves").mkdirs()
        File(root, "$id/moves/run.json").writeText("his run") // a move made since
        val store = PuppetStore(root)
        assertEquals("new", drawingOf(store))
        movesKept(root)
        assertEquals("his run", File(root, "$id/moves/run.json").readText())
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun aPuppetFromANewerAppIsLeftUntouched() {
        val root = tmp.newFolder("p")
        val dir = kept(root)
        val newer = puppetText().replace("\"version\":1", "\"version\":99").replace("\"version\": 1", "\"version\": 99")
        assertTrue("the test's file says version 99", newer.contains("99"))
        File(dir, PuppetStore.FILE).writeText(newer)
        val store = PuppetStore(root)
        assertEquals(PuppetBefore.TooNew, store.before(id))
        assertEquals(newer, File(dir, PuppetStore.FILE).readText())
        movesKept(root)
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test
    fun aBrokenPuppetIsSetAsideNotDeleted() {
        val root = tmp.newFolder("p")
        val dir = kept(root)
        File(dir, PuppetStore.FILE).writeText("{ not a puppet")
        val store = PuppetStore(root)
        assertEquals(PuppetBefore.None, store.before(id))
        assertFalse(dir.exists())
        val aside = root.listFiles()!!.single { it.name.startsWith("$id.broken-") }
        assertEquals("{ not a puppet", File(aside, PuppetStore.FILE).readText())
        assertEquals("his jump", File(aside, "moves/jump.json").readText())
        // and one kept well reads as itself
        kept(root, "good")
        assertEquals(PuppetBefore.Ok::class, store.before(id)::class)
    }

    @Test
    fun forgettingAnOddIdDeletesNothing() {
        val root = tmp.newFolder("p")
        kept(root)
        File(root, "other").mkdirs()
        val outside = File(root.parentFile, "outside.txt").apply { writeText("keep") }
        val store = PuppetStore(root)
        for (odd in listOf("", " ", ".", "..", "../p", "a/b", "..\\p", "$id/moves")) store.forget(odd)
        movesKept(root)
        assertTrue(File(root, "other").isDirectory)
        assertTrue(outside.isFile)
        // a real one goes with all that was left aside for it, and nothing else
        File(root, "$id.old-1").mkdirs()
        File(root, "$id.broken-2").mkdirs()
        File(root, "${id}x").mkdirs()
        store.forget(id)
        assertEquals(setOf("other", "${id}x"), root.listFiles()!!.map { it.name }.toSet())
        store.forget("never-made")
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalStateException) {
            assertNotNull(e.message)
            return
        }
        fail("expected it to fail")
    }
}
