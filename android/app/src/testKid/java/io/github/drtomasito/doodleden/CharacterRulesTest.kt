package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 12: a character's parts, layers, faces, undo and guide, as plain rules. */
class CharacterRulesTest {
    private fun layer(id: Int, name: String, visible: Boolean = true, current: Boolean = false, plain: Boolean = true) =
        LayerFacts(id.toULong(), name, visible, locked = false, current = current, reference = false, plain = plain)

    /** [skeleton]'s layers as a new one has them (Happy showing, the head chosen). */
    private fun made(skeleton: Skeleton): List<LayerFacts> = CharacterRules.madeBottomUp(skeleton).mapIndexed { i, part ->
        layer(i + 1, part.layerName, visible = part !in CharacterRules.HIDDEN_AT_START, current = part == CharacterRules.START)
    }

    @Test
    fun theLayerNamesAreTheOnesTheAutoRigReads() {
        assertEquals(
            listOf("Head", "Body", "Left arm", "Right arm", "Left leg", "Right leg", "Tail"),
            CharacterRules.parts(Skeleton.TWO_LEGS).map { it.layerName },
        )
        assertEquals(listOf("Head", "Body", "Front legs", "Back legs", "Tail"), CharacterRules.parts(Skeleton.FOUR_LEGS).map { it.layerName })
        assertEquals(
            listOf("Head", "Body", "Left arm", "Right arm", "Left wing", "Right wing", "Left leg", "Right leg", "Tail"),
            CharacterRules.parts(Skeleton.WINGS).map { it.layerName },
        )
        assertEquals(listOf("Face happy", "Face sad", "Face surprised"), CharacterRules.FACES.map { it.layerName })
        assertEquals(listOf("Happy", "Sad", "Surprised"), CharacterRules.FACES.map { it.label })
    }

    @Test
    fun eachSkeletonMakesEveryPartAndFaceOnce() {
        for (s in Skeleton.entries) {
            val made = CharacterRules.madeBottomUp(s)
            assertEquals("$s: no part twice", made.size, made.toSet().size)
            assertEquals("$s: its buttons and faces", (CharacterRules.parts(s) + CharacterRules.FACES).toSet(), made.toSet())
            assertTrue(CharacterRules.START in made)
            assertTrue(made.containsAll(CharacterRules.HIDDEN_AT_START))
        }
    }

    @Test
    fun theLayersLieInASensibleOrder() {
        for (s in Skeleton.entries) {
            val made = CharacterRules.madeBottomUp(s)
            fun at(p: CharacterPart) = made.indexOf(p)
            assertTrue("$s: head over body", at(CharacterPart.HEAD) > at(CharacterPart.BODY))
            assertTrue("$s: tail behind body", at(CharacterPart.TAIL) < at(CharacterPart.BODY))
            for (f in CharacterRules.FACES) assertTrue("$s: faces on the head", at(f) > at(CharacterPart.HEAD))
            assertEquals("$s: Happy on top", CharacterPart.FACE_HAPPY, made.last())
        }
        val two = CharacterRules.madeBottomUp(Skeleton.TWO_LEGS)
        assertTrue("far arm behind the body", two.indexOf(CharacterPart.LEFT_ARM) < two.indexOf(CharacterPart.BODY))
        assertTrue("near arm over the body", two.indexOf(CharacterPart.RIGHT_ARM) > two.indexOf(CharacterPart.BODY))
        assertTrue("legs behind the body", two.indexOf(CharacterPart.RIGHT_LEG) < two.indexOf(CharacterPart.BODY))
        val wings = CharacterRules.madeBottomUp(Skeleton.WINGS)
        assertEquals("wings at the very back", setOf(CharacterPart.LEFT_WING, CharacterPart.RIGHT_WING), wings.take(2).toSet())
        val four = CharacterRules.madeBottomUp(Skeleton.FOUR_LEGS)
        assertTrue(four.indexOf(CharacterPart.FRONT_LEGS) < four.indexOf(CharacterPart.BODY))
        assertTrue(four.indexOf(CharacterPart.BACK_LEGS) < four.indexOf(CharacterPart.BODY))
    }

    @Test
    fun aCharacterIsKnownByItsLayers() {
        for (s in Skeleton.entries) {
            val p = CharacterRules.detect(made(s).shuffled())
            assertNotNull("$s", p)
            assertEquals(s, p!!.skeleton)
            assertEquals(CharacterPart.HEAD, p.current)
            assertEquals(CharacterPart.FACE_HAPPY, p.shownFace)
            assertEquals(CharacterRules.HIDDEN_AT_START.toSet(), p.hidden)
        }
        // any case, spaces around
        val loose = made(Skeleton.FOUR_LEGS).map { it.copy(name = "  " + it.name.uppercase() + " ") }
        assertEquals(Skeleton.FOUR_LEGS, CharacterRules.detect(loose)?.skeleton)
    }

    @Test
    fun otherDrawingsAreNotCharacters() {
        assertNull(CharacterRules.detect(emptyList()))
        assertNull(CharacterRules.detect(listOf(layer(1, "Layer 1"))))
        assertNull(CharacterRules.detect(listOf(layer(1, "Background"), layer(2, "Color"), layer(3, "Outline"))))
        val two = made(Skeleton.TWO_LEGS)
        assertNull("a part missing", CharacterRules.detect(two.drop(1)))
        assertNull("a layer more", CharacterRules.detect(two + layer(99, "Layer 2")))
        assertNull("a part twice", CharacterRules.detect(two + layer(99, "Head")))
        assertNull("a group", CharacterRules.detect(two.map { if (it.name == "Body") it.copy(plain = false) else it }))
        // two legs with a wing more is no skeleton
        assertNull(CharacterRules.detect(two + layer(99, "Left wing")))
    }

    @Test
    fun tappingAFaceShowsItAndHidesTheOneShowing() {
        val p = CharacterRules.detect(made(Skeleton.TWO_LEGS))!!
        assertEquals(FacePlan(CharacterPart.FACE_SAD, listOf(CharacterPart.FACE_HAPPY)), CharacterRules.facePlan(p, CharacterPart.FACE_SAD))
        assertEquals(FacePlan(CharacterPart.FACE_HAPPY, emptyList()), CharacterRules.facePlan(p, CharacterPart.FACE_HAPPY))
        assertFalse(CharacterRules.facesOpenAtStart(p))
        val sadOn = CharacterRules.detect(
            made(Skeleton.TWO_LEGS).map {
                when (it.name) {
                    "Face happy" -> it.copy(visible = false)
                    "Face sad" -> it.copy(visible = true)
                    else -> it
                }
            },
        )!!
        assertEquals(CharacterPart.FACE_SAD, sadOn.shownFace)
        assertTrue(CharacterRules.facesOpenAtStart(sadOn))
    }

    @Test
    fun undoGroupsSwitchesAndNeverTakesTheSetupBack() {
        assertEquals("Toggle visibility", ColoringRules.stepName("Undo Toggle visibility"))
        assertTrue(CharacterRules.isSwitch("Toggle visibility"))
        assertTrue(CharacterRules.isSwitch("select layer"))
        assertFalse(CharacterRules.isSwitch("Brush stroke"))
        assertFalse(CharacterRules.isSwitch(null))
        for (step in listOf("new layer", "rename layer", "move layer", "hide background")) assertTrue(step, CharacterRules.isSetup(step))
        assertFalse(CharacterRules.isSetup("select layer"))
        assertTrue("a face swap (two eyes and a choice) fits in one tap", CharacterRules.MOST_STEPS_A_TAP > 3)
    }

    @Test
    fun theSkeletonIsKeptByItsId() {
        for (s in Skeleton.entries) assertEquals(s, Skeleton.byId(s.id))
        assertNull(Skeleton.byId("six_legs"))
        assertNull(Skeleton.byId(null))
        assertEquals(listOf("two_legs", "four_legs", "wings"), Skeleton.entries.map { it.id })
    }

    @Test
    fun theGuideHasEveryPartInsideItsSquare() {
        for (s in Skeleton.entries) {
            val shapes = CharacterGuide.shapes(s)
            assertEquals("$s", CharacterRules.madeBottomUp(s).toSet(), shapes.keys)
            for ((part, list) in shapes) {
                assertTrue("$s $part", list.isNotEmpty())
                for (g in list) {
                    val (lo, hi) = when (g) {
                        is GuideShape.Circle -> minOf(g.x - g.r, g.y - g.r) to maxOf(g.x + g.r, g.y + g.r)
                        is GuideShape.Oval -> minOf(g.x - g.rx, g.y - g.ry) to maxOf(g.x + g.rx, g.y + g.ry)
                        is GuideShape.Bar -> minOf(g.x1, g.x2, g.y1, g.y2) - g.r to maxOf(g.x1, g.x2, g.y1, g.y2) + g.r
                    }
                    assertTrue("$s $part $g", lo >= 0f && hi <= 1f)
                }
            }
        }
    }

    @Test
    fun theGuideDrawsTheChosenFaceAndAnExtraTailOnlyWhenChosen() {
        val plain = CharacterGuide.drawn(Skeleton.TWO_LEGS, CharacterPart.BODY)
        assertFalse(CharacterPart.TAIL in plain)
        assertTrue(CharacterRules.FACES.none { it in plain })
        assertTrue(CharacterPart.TAIL in CharacterGuide.drawn(Skeleton.TWO_LEGS, CharacterPart.TAIL))
        assertTrue(CharacterPart.TAIL in CharacterGuide.drawn(Skeleton.FOUR_LEGS, null))
        val sad = CharacterGuide.drawn(Skeleton.WINGS, CharacterPart.FACE_SAD)
        assertTrue(CharacterPart.FACE_SAD in sad)
        assertFalse(CharacterPart.FACE_HAPPY in sad)
        assertTrue("the face over the head", sad.indexOf(CharacterPart.FACE_SAD) > sad.indexOf(CharacterPart.HEAD))
    }

    @Test
    fun theGuideSitsInTheMiddleOfTheCanvas() {
        val p = CharacterGuide.place(2400, 1600)
        assertEquals(1600f * CharacterGuide.SHARE, p.side, 0.01f)
        assertEquals((2400f - p.side) / 2f, p.left, 0.01f)
        assertEquals((1600f - p.side) / 2f, p.top, 0.01f)
    }

    @Test
    fun theStripPutsAsManyPartsOnARowAsFit() {
        assertEquals(1, CharacterBarSizes.stripPerRow(100f))
        val wide = CharacterBarSizes.stripPerRow(1000f)
        assertTrue(wide in 4..6)
        assertTrue(CharacterBarSizes.stripPerRow(1600f) > wide)
        assertEquals(7 + 2, CharacterBarSizes.columnRows(7, facesOpen = false))
        assertEquals(7 + 2 + 3, CharacterBarSizes.columnRows(7, facesOpen = true))
    }
}
