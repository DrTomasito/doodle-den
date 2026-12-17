package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.min

/**
 * Animation A2: contact sheets, pictures to look at, drawn with PuppetCanvas and Android's real
 * graphics into android/app/build/kid-sheets/a2/ (the workflow keeps them, locked, as `kid-sheets`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PuppetSheetsTest {
    private val s = PuppetSkeletons
    private val panelW = 560
    private val panelH = 520

    /** The poses of a sheet for [skeleton]: its name and pose. */
    private fun poses(skeleton: Skeleton, puppet: Puppet): List<Pair<String, Pose>> {
        val wave = PuppetPlay.poseAt(puppet, StageWave.move(skeleton), 650f)
        return if (skeleton == Skeleton.FOUR_LEGS) {
            listOf(
                "as drawn" to Pose(),
                "front paw up" to Pose().with(s.FRONT_LEG_1_UPPER, 20f).with(s.FRONT_LEG_1_LOWER, 100f).with(s.HEAD, -20f),
                "back knee lifted, tail curled" to Pose().with(s.BACK_LEG_1_UPPER, 60f).with(s.BACK_LEG_1_LOWER, 140f)
                    .with(s.TAIL_1, -40f).with(s.TAIL_2, -35f).with(s.TAIL_3, -30f),
                "waving" to wave,
            )
        } else {
            val armsUp = Pose().with(s.ARM_LEFT_UPPER, -60f).with(s.ARM_LEFT_LOWER, -100f).with(s.ARM_RIGHT_UPPER, -120f).with(s.ARM_RIGHT_LOWER, -80f)
            listOf(
                "as drawn" to Pose(),
                "arms up" to if (skeleton == Skeleton.WINGS) armsUp.with(s.WING_LEFT, -40f).with(s.WING_RIGHT, 40f) else armsUp,
                "one knee lifted" to Pose().with(s.LEG_LEFT_UPPER, 20f).with(s.LEG_LEFT_LOWER, 90f)
                    .with(s.ARM_LEFT_UPPER, 30f).with(s.ARM_LEFT_LOWER, -10f).with(s.ARM_RIGHT_UPPER, 150f).with(s.ARM_RIGHT_LOWER, 190f),
                "waving" to wave,
            )
        }
    }

    /** A row of panels, each [loaded] in a pose, fitted as the Stage fits it, with its bones drawn if [bones]. */
    private fun sheet(name: String, loaded: LoadedPuppet, poses: List<Pair<String, Pose>>, bones: Boolean = false) {
        val bmp = Bitmap.createBitmap(panelW * poses.size, panelH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(255, 248, 231))
        val box = PuppetCanvas.drawnBox(loaded.puppet)
        val k = min(panelW * 0.6f / box.width(), panelH * 0.62f / box.height())
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 22f
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(240, 138, 36)
            strokeWidth = 3f
        }
        val divider = Paint().apply { color = Color.LTGRAY }
        for ((i, pair) in poses.withIndex()) {
            val (label, pose) = pair
            val left = i * panelW
            val at = PuppetCanvas.mapping(loaded.puppet, k, left + panelW / 2f - box.centerX() * k, panelH * 0.52f - box.centerY() * k)
            val frame = PuppetSolve.solve(loaded.puppet, pose, at)
            PuppetCanvas.bounds(frame)?.let { PuppetCanvas.shadow(c, at.x, at.y, it.width() * 0.75f) }
            PuppetCanvas.draw(c, frame, loaded::picture)
            if (bones) {
                for (b in frame.bones.values) {
                    c.drawLine(b.joint.x, b.joint.y, b.tip.x, b.tip.y, line)
                    c.drawCircle(b.joint.x, b.joint.y, 6f, line)
                }
            }
            c.drawText(label, left + 16f, 32f, text)
            if (i > 0) c.drawRect(left.toFloat(), 0f, left + 2f, panelH.toFloat(), divider)
        }
        val f = File(PuppetStoreTest.sheets(), "$name.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }

    @Test
    fun eachDollInItsPoses() {
        for (skeleton in Skeleton.entries) {
            val doll = PuppetDoll.make(skeleton)
            val poses = poses(skeleton, doll.puppet)
            for ((label, pose) in poses) assertTrue("$skeleton $label is within its limits", PuppetSolve.pastLimits(doll.puppet, pose).isEmpty())
            sheet("doll-${skeleton.id}", doll, poses)
            // its faces, one panel each
            sheet("doll-${skeleton.id}-faces", doll, doll.puppet.faces.map { it.label to Pose(face = it) })
        }
    }

    @Test
    fun theDollRiggedFromItsLayers() {
        // as Make it move! does: each part a full-size layer, read and rigged; its bones drawn over it
        val dir = File(PuppetStoreTest.sheets(), "../a2-layers").apply { deleteRecursively(); mkdirs() }
        try {
            for (skeleton in Skeleton.entries) {
                val doll = PuppetDoll.make(skeleton)
                val files = doll.puppet.parts.groupBy { it.characterPart!!.layerName }.map { (layer, parts) ->
                    val full = Bitmap.createBitmap(doll.puppet.width, doll.puppet.height, Bitmap.Config.ARGB_8888)
                    val c = Canvas(full)
                    for (p in parts) c.drawBitmap(doll.picture(p)!!, p.box.left.toFloat(), p.box.top.toFloat(), null)
                    File(dir, "$layer.png").also { f -> f.outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                }
                val made = PuppetStore.make(files, skeleton, doll.puppet.width, doll.puppet.height, "rigged", "d") as PuppetMade.Ok
                sheet("rigged-${skeleton.id}", made.loaded, poses(skeleton, made.loaded.puppet), bones = true)
                files.forEach { it.delete() }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aOnePictureCharacterAsASkinAndInOnePiece() {
        val doll = PuppetDoll.make(Skeleton.TWO_LEGS)
        val p = doll.puppet
        // the doll flattened into one picture
        val flat = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
        PuppetCanvas.draw(Canvas(flat), doll, Pose(), PuppetSolve.asDrawn(p))
        val box = PuppetCanvas.drawnBox(p)
        val l = box.left.toInt()
        val t = box.top.toInt()
        val cut = Bitmap.createBitmap(flat, l, t, box.width().toInt(), box.height().toInt())
        val picture = Part("Picture", "parts/Picture.png", PartBox(l, t, cut.width, cut.height), 0, p.bones.map { it.name }, skin = true)
        val skin = LoadedPuppet(p.copy(id = "skin", parts = listOf(picture)), mapOf(picture.file to cut))
        sheet("skin-two_legs", skin, poses(Skeleton.TWO_LEGS, skin.puppet), bones = true)
        // one piece: only the body, carrying the whole picture; still placed, turned, squashed and bounced
        val body = p.bone(s.BODY)!!
        val onePart = picture.copy(bones = listOf(s.BODY), skin = false)
        val one = LoadedPuppet(p.copy(id = "one", bones = listOf(body), parts = listOf(onePart)), mapOf(onePart.file to cut))
        sheet(
            "one-piece-two_legs", one,
            listOf(
                "as drawn" to Pose(),
                "squashed" to Pose(shift = PoseShift(stretch = 0.75f)),
                "jumping, stretched" to Pose(shift = PoseShift(y = -0.25f, stretch = 1.2f)),
                "falling over" to Pose(shift = PoseShift(turn = 60f)),
            ),
        )
    }
}
