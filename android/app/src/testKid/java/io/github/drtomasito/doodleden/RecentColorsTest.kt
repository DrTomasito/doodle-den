package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentColorsTest {
    @Test
    fun newestComesFirst() {
        val r = RecentColors()
        r.add(0xFF0000)
        r.add(0x00FF00)
        assertEquals(listOf(0x00FF00, 0xFF0000), r.colors)
    }

    @Test
    fun aColourUsedAgainMovesToTheFrontOnce() {
        val r = RecentColors(listOf(0x111111, 0x222222, 0x333333))
        r.add(0x333333)
        assertEquals(listOf(0x333333, 0x111111, 0x222222), r.colors)
    }

    @Test
    fun keepsAtMostSix() {
        val r = RecentColors()
        for (c in 1..10) r.add(c)
        assertEquals(listOf(10, 9, 8, 7, 6, 5), r.colors)
    }

    @Test
    fun alphaIsIgnored() {
        val r = RecentColors()
        r.add(0xFF123456.toInt())
        r.add(0x123456)
        assertEquals(listOf(0x123456), r.colors)
    }

    @Test
    fun keptAsTextAndReadBack() {
        val r = RecentColors()
        r.add(0x0000FF)
        r.add(0xFFFFFF)
        r.add(0x000000)
        val text = r.encode()
        assertEquals("000000,ffffff,0000ff", text)
        assertEquals(r.colors, RecentColors.decode(text))
    }

    @Test
    fun badTextReadsAsWhatIsGoodInIt() {
        assertEquals(emptyList<Int>(), RecentColors.decode(null))
        assertEquals(emptyList<Int>(), RecentColors.decode(""))
        assertEquals(listOf(0xABCDEF, 0x000001), RecentColors.decode("abcdef, zzzzzz,12,000001,abcdef"))
        assertEquals(6, RecentColors.decode((1..9).joinToString(",") { "00000$it" }).size)
    }
}
