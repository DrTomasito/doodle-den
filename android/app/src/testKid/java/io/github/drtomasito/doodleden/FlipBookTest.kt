package io.github.drtomasito.doodleden

import io.github.artcraftandroid.procraft.core.AnimationPlayback
import io.github.artcraftandroid.procraft.core.AnimationSettings
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FlipBookTest {
    @Test
    fun eachSpeedIsAFrameRate() {
        assertEquals(listOf(6, 12, 18), FlipSpeed.entries.map { it.fps })
        assertEquals(listOf("Slow", "Normal", "Fast"), FlipSpeed.entries.map { it.label })
        assertEquals(FlipSpeed.NORMAL, FlipSpeed.START)
        for (s in FlipSpeed.entries) assertEquals(s, FlipSpeed.of(s.fps))
    }

    @Test
    fun anyOtherFrameRateShowsAsTheNearestSpeed() {
        assertEquals(FlipSpeed.SLOW, FlipSpeed.of(1))
        assertEquals(FlipSpeed.FAST, FlipSpeed.of(24))
        assertEquals(FlipSpeed.FAST, FlipSpeed.of(16))
        // halfway: Normal
        assertEquals(FlipSpeed.NORMAL, FlipSpeed.of(9))
        assertEquals(FlipSpeed.NORMAL, FlipSpeed.of(15))
    }

    @Test
    fun onionSkinChoicesAreFramesShown() {
        assertEquals(listOf(0, 1, 3), OnionSkin.entries.map { it.frames })
        assertEquals(listOf("Off", "A little", "A lot"), OnionSkin.entries.map { it.label })
        assertEquals(OnionSkin.LITTLE, OnionSkin.START)
        assertEquals(0.5f, OnionSkin.OPACITY, 0f)
        assertEquals(OnionSkin.OFF, OnionSkin.of(0))
        assertEquals(OnionSkin.LITTLE, OnionSkin.of(1))
        assertEquals(OnionSkin.LITTLE, OnionSkin.of(2))
        assertEquals(OnionSkin.LOT, OnionSkin.of(3))
        assertEquals(OnionSkin.LOT, OnionSkin.of(12))
    }

    @Test
    fun holdsAreCountedAsTimesShown() {
        assertEquals(listOf(0, 1, 2), FlipBook.HOLDS)
        assertEquals(listOf("1×", "2×", "3×"), FlipBook.HOLDS.map(FlipBook::holdLabel))
        assertEquals("5×", FlipBook.holdLabel(4))
        assertNull(FlipBook.holdBadge(0))
        assertEquals("2×", FlipBook.holdBadge(1))
    }

    @Test
    fun eachFramesHoldComesFromTheTimeline() {
        assertEquals(listOf(0, 1, 2), FlipBook.holdsOf(3, listOf(0, 1, 1, 2, 2, 2)))
        assertEquals(listOf(0, 0), FlipBook.holdsOf(2, listOf(0, 1)))
        // a frame not on the timeline yet: no hold
        assertEquals(listOf(0, 0), FlipBook.holdsOf(2, listOf(0)))
    }

    @Test
    fun pingPongGoesThereAndBackOnce() {
        assertEquals(listOf(0, 1, 2, 3, 2, 1), FlipBook.pingPongOrder(listOf(0, 1, 2, 3)))
        // a held frame stays held both ways
        assertEquals(listOf(0, 0, 1, 2, 1, 0), FlipBook.pingPongOrder(listOf(0, 0, 1, 2)))
        assertEquals(listOf(0, 1), FlipBook.pingPongOrder(listOf(0, 1)))
        assertEquals(listOf(0), FlipBook.pingPongOrder(listOf(0)))
        assertEquals(emptyList<Int>(), FlipBook.pingPongOrder(emptyList()))
        assertEquals(listOf(0, 1, 2), FlipBook.movieOrder(listOf(0, 1, 2), pingPong = false))
        assertEquals(listOf(0, 1, 2, 1), FlipBook.movieOrder(listOf(0, 1, 2), pingPong = true))
    }

    /** B17: the GIF and the video share one order; a hold keeps its length both ways, as the player plays the timeline's places. */
    @Test
    fun aSavedMovieKeepsHoldsAndFollowsPingPong() {
        // frame 1 held 3× (the engine's play order lists it three times)
        val played = listOf(0, 1, 1, 1, 2)
        assertEquals(listOf(0, 1, 1, 1, 2), FlipBook.movieOrder(played, pingPong = false))
        assertEquals(listOf(0, 1, 1, 1, 2, 1, 1, 1), FlipBook.movieOrder(played, pingPong = true))
        // each place shows for one frame's time: 8 places at 12 a second is two thirds of a second, then it loops
        assertEquals(8, FlipBook.movieOrder(played, pingPong = true).size)
        // the last frame held: shown at the turn as often as the player shows it there (its places out and back)
        assertEquals(listOf(0, 1, 2, 2, 2, 2, 2, 1), FlipBook.movieOrder(listOf(0, 1, 2, 2, 2), pingPong = true))
    }

    @Test
    fun aMovieIsAtMost1280Across() {
        assertEquals(1280, FlipBook.movieSide(2400, 1600))
        assertEquals(1280, FlipBook.movieSide(1600, 2400))
        assertEquals(800, FlipBook.movieSide(800, 600))
        assertEquals(1, FlipBook.movieSide(0, 0))
    }

    @Test
    fun framesAreShapedLikeTheCanvas() {
        assertEquals(1.5f, FlipBook.aspect(2400, 1600), 0.001f)
        assertEquals(0.5f, FlipBook.aspect(100, 1000), 0f)
        assertEquals(2f, FlipBook.aspect(1000, 100), 0f)
        assertEquals(1.5f, FlipBook.aspect(0, 0), 0f)
    }

    @Test
    fun aMovieIsNamedByWhenItWasSaved() {
        // 24 Dec 2026, 09:30:05 UTC
        val t = 1_798_104_605_000L
        assertEquals("Flip book 2026-12-24 09.30.05.gif", MovieNames.fileName(t, "gif", TimeZone.getTimeZone("UTC")))
        assertEquals("Flip book 2026-12-24 10.30.05.mp4", MovieNames.fileName(t, "mp4", TimeZone.getTimeZone("GMT+01:00")))
        assertFalse(MovieNames.fileName(System.currentTimeMillis(), "mp4").any { it in "/\\:*?\"<>|" })
        assertEquals("Pictures/Doodle Den", MovieNames.gifPath("Doodle Den"))
        assertEquals("Movies/Doodle Den", MovieNames.videoPath("Doodle Den"))
        assertEquals("Movies/Art Den", MovieNames.videoPath("  Art/Den: "))
    }

    @Test
    fun aNewFlipBookLoopsAtNormalSpeedWithALittleOnionSkin() {
        val engineStart = AnimationSettings(
            fps = 15u, onionFrames = 12u, onionOpacity = 0.6f, playback = AnimationPlayback.ONE_SHOT, blendPrimary = false,
            before = listOf(1f, 0f, 0f), after = listOf(0f, 1f, 0f), background = false, foreground = false, pages = false,
        )
        val kid = KidFlipEngine.kidStart(engineStart)
        assertEquals(12u, kid.fps)
        assertEquals(1u, kid.onionFrames)
        assertEquals(0.5f, kid.onionOpacity, 0f)
        assertEquals(AnimationPlayback.LOOP, kid.playback)
        // the rest as the engine started it
        assertEquals(engineStart.copy(fps = 12u, onionFrames = 1u, onionOpacity = 0.5f, playback = AnimationPlayback.LOOP), kid)
    }
}
