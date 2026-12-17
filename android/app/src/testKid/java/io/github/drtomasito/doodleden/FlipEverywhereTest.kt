package io.github.drtomasito.doodleden

import io.github.artcraftandroid.procraft.core.AnimationPlayback
import io.github.artcraftandroid.procraft.core.AnimationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** M15: the Flip book button's and "Make a flip book"'s rules. */
class FlipEverywhereTest {
    private fun layer(id: Long, plain: Boolean = true, visible: Boolean = true, reference: Boolean = false) =
        LayerFacts(id.toULong(), "Layer $id", visible, locked = false, current = true, reference = reference, plain = plain)

    private fun state(flipBook: Boolean = false, pages: Int = 0, stripShown: Boolean = true, convertible: Boolean = true) =
        FlipButtonState(flipBook, pages, stripShown, convertible)

    @Test
    fun aDrawingOfOneLayerBecomesAFlipBookWhereItIs() {
        assertEquals(FlipButtonTap.TURN_ON, FlipEverywhere.tap(state(convertible = true)))
        // and the same button takes it back while it has one page
        assertEquals(FlipButtonTap.TURN_OFF, FlipEverywhere.tap(state(flipBook = true, pages = 1)))
    }

    @Test
    fun anythingElseIsCopiedAfterAsking() {
        assertEquals(FlipButtonTap.ASK_COPY, FlipEverywhere.tap(state(convertible = false)))
    }

    @Test
    fun aFlipBookOfManyPagesOnlyPutsItsStripAwayAndBack() {
        assertEquals(FlipButtonTap.HIDE_STRIP, FlipEverywhere.tap(state(flipBook = true, pages = 3, stripShown = true)))
        assertEquals(FlipButtonTap.SHOW_STRIP, FlipEverywhere.tap(state(flipBook = true, pages = 3, stripShown = false)))
        // one page with the strip away: shown again first (never turned off unseen)
        assertEquals(FlipButtonTap.SHOW_STRIP, FlipEverywhere.tap(state(flipBook = true, pages = 1, stripShown = false)))
    }

    @Test
    fun theButtonShowsChosenWhileTheStripShows() {
        assertTrue(FlipEverywhere.buttonSelected(state(flipBook = true, pages = 2, stripShown = true)))
        assertFalse(FlipEverywhere.buttonSelected(state(flipBook = true, pages = 2, stripShown = false)))
        assertFalse(FlipEverywhere.buttonSelected(state(flipBook = false, stripShown = true)))
    }

    @Test
    fun onlyOnePlainShowingLayerOutsideAColoringPictureIsConvertible() {
        assertTrue(FlipEverywhere.convertible(listOf(layer(1)), coloringPicture = false))
        assertFalse(FlipEverywhere.convertible(listOf(layer(1)), coloringPicture = true))
        // two layers would be two pages: copied (flattened) instead
        assertFalse(FlipEverywhere.convertible(listOf(layer(1), layer(2)), coloringPicture = false))
        assertFalse(FlipEverywhere.convertible(emptyList(), coloringPicture = false))
        assertFalse(FlipEverywhere.convertible(listOf(layer(1, plain = false)), coloringPicture = false))
        assertFalse(FlipEverywhere.convertible(listOf(layer(1, visible = false)), coloringPicture = false))
        assertFalse(FlipEverywhere.convertible(listOf(layer(1, reference = true)), coloringPicture = false))
    }

    @Test
    fun theButtonShowsOnDrawingsAndColoringPicturesNotComicsOrCharacters() {
        assertTrue(FlipEverywhere.buttonOffered(comic = false, character = false))
        assertFalse(FlipEverywhere.buttonOffered(comic = true, character = false))
        assertFalse(FlipEverywhere.buttonOffered(comic = false, character = true))
    }

    @Test
    fun homeOffersMakeAFlipBookOnEverythingButAFlipBook() {
        assertTrue(FlipEverywhere.menuOffered(isFlipBook = false))
        assertFalse(FlipEverywhere.menuOffered(isFlipBook = true))
    }

    @Test
    fun animationAssistsOwnStartIsToldFromTheKidStart() {
        val engine = AnimationSettings(
            fps = 15u,
            onionFrames = 12u,
            onionOpacity = 0.6f,
            playback = AnimationPlayback.LOOP,
            blendPrimary = false,
            before = listOf(0f, 0f, 0f),
            after = listOf(0f, 0f, 0f),
            background = false,
            foreground = false,
            pages = false,
        )
        assertTrue(KidFlipEngine.engineStart(engine))
        assertFalse(KidFlipEngine.engineStart(KidFlipEngine.kidStart(engine)))
    }
}
