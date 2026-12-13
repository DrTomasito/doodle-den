package io.github.drtomasito.doodleden

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoNamesTest {
    @Test
    fun aPictureIsNamedByWhenItWasSaved() {
        // 24 Dec 2026, 09:30:05 UTC
        val t = 1_798_104_605_000L
        assertEquals("Drawing 2026-12-24 09.30.05.png", PhotoNames.fileName(t, TimeZone.getTimeZone("UTC")))
        assertEquals("Drawing 2026-12-24 10.30.05.png", PhotoNames.fileName(t, TimeZone.getTimeZone("GMT+01:00")))
    }

    @Test
    fun theNameHoldsNothingAFileNameMayNot() {
        val name = PhotoNames.fileName(System.currentTimeMillis())
        assertFalse(name.any { it in "/\\:*?\"<>|" })
        assertTrue(name.endsWith(".png"))
    }

    @Test
    fun theFolderIsTheAppsNameTidied() {
        assertEquals("Doodle Den", PhotoNames.folderName("Doodle Den"))
        assertEquals("Art Den", PhotoNames.folderName("  Art/Den: "))
        assertEquals("Pictures/My Art", PhotoNames.relativePath("My   Art!"))
        assertEquals(PhotoNames.FALLBACK_FOLDER, PhotoNames.folderName("/:*"))
    }

    @Test
    fun shadesGoFromLightToDark() {
        val shades = shadesOf(0f)
        assertEquals(8, shades.size)
        assertEquals(0xFF0000, hsvRgb(0f, 1f, 1f))
        assertEquals(0x00FF00, hsvRgb(1f / 3f, 1f, 1f))
        assertEquals(0x0000FF, hsvRgb(2f / 3f, 1f, 1f))
        assertEquals(0xFFFFFF, hsvRgb(0.5f, 0f, 1f))
        fun light(rgb: Int) = ((rgb shr 16) and 0xFF) + ((rgb shr 8) and 0xFF) + (rgb and 0xFF)
        assertTrue(shades.zipWithNext().all { (a, b) -> light(a) >= light(b) })
    }

    @Test
    fun coloursOffByAStepAreTheSame() {
        assertTrue(sameColor(0x102030, 0x112233))
        assertFalse(sameColor(0x102030, 0x102040))
    }
}
