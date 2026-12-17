package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.hypot

/** Animation A2: puppets on disk, and made from full-size layer pictures as the engine writes them (with Android's real graphics). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PuppetStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun png(bmp: Bitmap, f: File): File {
        f.parentFile?.mkdirs()
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    /** The doll's parts as full-size layers ("Front legs" holding both front legs), written as the engine writes them: one PNG per layer, named after it. */
    private fun dollLayers(skeleton: Skeleton, dir: File): Pair<LoadedPuppet, List<File>> {
        val doll = PuppetDoll.make(skeleton)
        val byLayer = doll.puppet.parts.groupBy { it.characterPart!!.layerName }
        val files = byLayer.map { (layer, parts) ->
            val full = Bitmap.createBitmap(doll.puppet.width, doll.puppet.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(full)
            for (p in parts) c.drawBitmap(doll.picture(p)!!, p.box.left.toFloat(), p.box.top.toFloat(), null)
            png(full, File(dir, "$layer.png")).also { full.recycle() }
        }
        return doll to files
    }

    @Test
    fun aPuppetWrittenAndLoadedIsTheSame() {
        val store = PuppetStore(tmp.newFolder("kid-puppets"))
        val doll = PuppetDoll.make(Skeleton.TWO_LEGS)
        val p = doll.puppet.copy(id = "abc")
        store.save(doll.with(p))
        assertTrue(store.has("abc"))
        val back = store.load("abc")
        assertNotNull(back)
        assertEquals(p, back!!.puppet)
        for (part in p.parts) {
            val a = doll.picture(part)!!
            val b = back.picture(part)
            assertNotNull(part.file, b)
            assertEquals(part.file, a.width, b!!.width)
            assertEquals(part.file, a.height, b.height)
            assertEquals(part.file, a.getPixel(a.width / 2, a.height / 2), b.getPixel(b.width / 2, b.height / 2))
        }
        assertNotNull(store.thumbnail("abc"))
        // joints fixed: only the file again
        val fixed = PuppetSolve.moveJoint(p, PuppetSkeletons.HEAD, PuppetPoint(600f, 250f))
        store.saveJson(fixed)
        assertEquals(fixed, (store.read("abc") as PuppetRead.Ok).value)
        // made again: what else the folder held (his moves, later) stays
        File(store.folder("abc"), "moves").mkdirs()
        File(store.folder("abc"), "moves/one.json").writeText("{}")
        store.save(doll.with(p))
        assertTrue(File(store.folder("abc"), "moves/one.json").isFile)
        assertFalse(store.root.listFiles()!!.any { it.name != "abc" })
        // its drawing deleted: gone
        store.forget("abc")
        assertFalse(store.has("abc"))
        assertNull(store.load("abc"))
    }

    @Test
    fun cuttingKeepsThePaintAndItsPlace() {
        val full = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        c.drawRect(300f, 200f, 420f, 260f, Paint().apply { color = Color.rgb(200, 30, 40) })
        c.drawCircle(500f, 400f, 30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 120, 220) })
        val m = PuppetStore.measure(full, 1200, 800, AlphaGrid.cellFor(1200, 800))
        val box = m.box!!
        // the box is the paint's, to the pixel (the circle's soft edge too)
        assertEquals(300, box.left)
        assertEquals(200, box.top)
        assertTrue(box.left + box.width in 530..532)
        assertTrue(box.top + box.height in 430..432)
        val pic = m.picture!!
        assertEquals(box.width, pic.width)
        assertEquals(box.height, pic.height)
        for ((x, y) in listOf(300 to 200, 419 to 259, 500 to 400, 360 to 230, 450 to 300)) {
            assertEquals("pixel ($x, $y)", full.getPixel(x, y), pic.getPixel(x - box.left, y - box.top))
        }
        // the grid marks the paint, a cell of 3 pixels
        assertTrue(m.grid.at(360 / 3, 230 / 3) >= PuppetRig.OPAQUE)
        assertEquals(0, m.grid.at(10, 10))
        // an empty layer has no box and no picture
        val empty = PuppetStore.measure(Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888), 1200, 800, 3)
        assertNull(empty.box)
        assertNull(empty.picture)
    }

    @Test
    fun aPuppetIsMadeFromTheLayersPictures() {
        val timings = StringBuilder()
        for (skeleton in Skeleton.entries) {
            val (doll, files) = dollLayers(skeleton, tmp.newFolder("layers-${skeleton.id}"))
            val made = PuppetStore.make(files + File(files.first().parentFile, "Background.png"), skeleton, doll.puppet.width, doll.puppet.height, "made", "drawing")
            assertTrue("$skeleton made", made is PuppetMade.Ok)
            made as PuppetMade.Ok
            timings.append("$skeleton: ${files.size} layers of ${doll.puppet.width} x ${doll.puppet.height} read, rigged and cut in ${made.millis} ms\n")
            val p = made.loaded.puppet
            // joints near the doll's (the guide's)
            val side = CharacterGuide.place(p.width, p.height).side
            for (b in p.bones) {
                if (b.name == PuppetSkeletons.BODY) continue
                val g = doll.puppet.bone(b.name)!!
                assertTrue("$skeleton ${b.name}: ${b.joint} vs ${g.joint}", hypot(b.joint.x - g.joint.x, b.joint.y - g.joint.y) <= side * 0.07f)
            }
            // every part has its picture, cut to its paint, where it was
            for (part in p.parts) {
                val pic = made.loaded.picture(part)
                assertNotNull("$skeleton ${part.layer}", pic)
                assertEquals(part.box.width, pic!!.width)
                assertEquals(part.box.height, pic.height)
            }
            val body = p.parts.first { it.layer == "Body" }
            val dollBody = doll.puppet.parts.first { it.layer == "Body" }
            assertEquals(dollBody.box.left.toFloat(), body.box.left.toFloat(), 2f)
            assertEquals(dollBody.box.top.toFloat(), body.box.top.toFloat(), 2f)
            val a = doll.picture(dollBody)!!
            val b = made.loaded.picture(body)!!
            val cx = dollBody.box.left + dollBody.box.width / 2
            val cy = dollBody.box.top + dollBody.box.height / 2
            assertEquals(a.getPixel(cx - dollBody.box.left, cy - dollBody.box.top), b.getPixel(cx - body.box.left, cy - body.box.top))
            assertEquals(doll.puppet.faces, p.faces)
            // kept and loaded back
            val store = PuppetStore(tmp.newFolder("store-${skeleton.id}"))
            store.save(made.loaded)
            assertEquals(p, store.load("made")!!.puppet)
        }
        sheets().resolve("timings.txt").writeText(timings.toString())
        println(timings)
    }

    @Test
    fun twoLegsInOneLayerAreCutIntoTwoPictures() {
        val dir = tmp.newFolder("dog")
        val w = 1200
        val h = 800
        val wood = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 150, 90) }
        val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 80, 40)
            strokeWidth = 40f
            strokeCap = Paint.Cap.ROUND
        }
        fun layer(name: String, draw: (Canvas) -> Unit): File {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmp))
            return png(bmp, File(dir, "$name.png"))
        }
        val files = listOf(
            layer("Body") { it.drawOval(350f, 280f, 850f, 480f, wood) },
            layer("Head") { it.drawCircle(900f, 250f, 70f, wood) },
            layer("Front legs") {
                it.drawLine(700f, 480f, 700f, 700f, legPaint)
                it.drawLine(790f, 480f, 790f, 700f, legPaint)
            },
            layer("Back legs") { it.drawLine(450f, 480f, 450f, 700f, legPaint) },
            layer("Tail") {},
        )
        val made = PuppetStore.make(files, Skeleton.FOUR_LEGS, w, h, "dog", "dog") as PuppetMade.Ok
        val p = made.loaded.puppet
        val one = p.parts.first { it.layer == "Front legs 1" }
        val two = p.parts.first { it.layer == "Front legs 2" }
        // each piece's picture holds its own leg only, where it was
        assertTrue("near leg's box ${one.box}", one.box.left in 675..685 && one.box.left + one.box.width in 715..725)
        assertTrue("far leg's box ${two.box}", two.box.left in 765..775 && two.box.left + two.box.width in 805..815)
        val pic1 = made.loaded.picture(one)!!
        assertEquals(255, Color.alpha(pic1.getPixel(700 - one.box.left, 600 - one.box.top)))
        assertEquals(255, Color.alpha(made.loaded.picture(two)!!.getPixel(790 - two.box.left, 600 - two.box.top)))
        // one back leg drawn: one leg, and no tail
        assertNotNull(p.bone(PuppetSkeletons.BACK_LEG_1_UPPER))
        assertNull(p.bone(PuppetSkeletons.BACK_LEG_2_UPPER))
        assertNull(p.bone(PuppetSkeletons.TAIL_1))
        assertEquals(setOf("Body", "Head", "Front legs 1", "Front legs 2", "Back legs"), p.parts.map { it.layer }.toSet())
    }

    @Test
    fun noBodyDrawnSaysSo() {
        val dir = tmp.newFolder("nobody")
        val bmp = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val empty = png(bmp, File(dir, "Body.png"))
        Canvas(bmp).drawCircle(200f, 80f, 40f, Paint().apply { color = Color.BLACK })
        val head = png(bmp, File(dir, "Head.png"))
        assertEquals(PuppetMade.NoBody, PuppetStore.make(listOf(empty, head), Skeleton.TWO_LEGS, 400, 300, "x", "x"))
    }

    companion object {
        /** Where the tests' pictures go for looking at (the workflow keeps the folder). */
        fun sheets(): File = File("build/kid-sheets/a2").apply { mkdirs() }
    }
}
