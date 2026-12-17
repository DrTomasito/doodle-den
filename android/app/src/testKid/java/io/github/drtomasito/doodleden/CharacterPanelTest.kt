package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 12: the character's part bar and the skeleton tiles, shown with plain values, tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class CharacterPanelTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val picked = mutableListOf<CharacterPart>()
    private val eyes = mutableListOf<CharacterPart>()
    private var faces = 0
    private var guides = 0

    private fun show(
        skeleton: Skeleton,
        current: CharacterPart? = CharacterPart.HEAD,
        hidden: Set<CharacterPart> = emptySet(),
        facesOpen: Boolean = false,
        guideShown: Boolean = true,
        horizontal: Boolean = false,
    ) {
        compose.setContent {
            CharacterPanel(
                skeleton = skeleton,
                current = current,
                hidden = hidden,
                facesOpen = facesOpen,
                shownFace = CharacterPart.FACE_HAPPY,
                guideShown = guideShown,
                onPick = { picked += it },
                onEye = { eyes += it },
                onFaces = { faces++ },
                onGuide = { guides++ },
                horizontal = horizontal,
            )
        }
    }

    @Test
    fun eachPartHasAButtonThatPicksIt() {
        show(Skeleton.TWO_LEGS, current = CharacterPart.BODY)
        compose.onNodeWithText("Body").assertIsSelected()
        compose.onNodeWithText("Head").assertIsNotSelected()
        for (part in CharacterRules.parts(Skeleton.TWO_LEGS)) compose.onNodeWithText(part.label).performClick()
        assertEquals(CharacterRules.parts(Skeleton.TWO_LEGS), picked)
    }

    @Test
    fun wingsHaveTheirWings() {
        show(Skeleton.WINGS)
        compose.onNodeWithText("Left wing").performClick()
        compose.onNodeWithText("Right wing").performClick()
        assertEquals(listOf(CharacterPart.LEFT_WING, CharacterPart.RIGHT_WING), picked)
    }

    @Test
    fun fourLegsHaveFrontAndBackLegsAndNoArms() {
        show(Skeleton.FOUR_LEGS)
        compose.onNodeWithText("Front legs").performClick()
        compose.onNodeWithText("Back legs").performClick()
        assertEquals(listOf(CharacterPart.FRONT_LEGS, CharacterPart.BACK_LEGS), picked)
        compose.onAllNodesWithText("Left arm").assertCountEquals(0)
    }

    @Test
    fun eachPartsEyeHidesAndShowsIt() {
        show(Skeleton.TWO_LEGS, hidden = setOf(CharacterPart.LEFT_ARM))
        compose.onNodeWithContentDescription("Hide Head").performClick()
        compose.onNodeWithContentDescription("Show Left arm").performClick()
        assertEquals(listOf(CharacterPart.HEAD, CharacterPart.LEFT_ARM), eyes)
    }

    @Test
    fun facesAreClosedAtFirst() {
        show(Skeleton.TWO_LEGS)
        compose.onAllNodesWithText("Sad").assertCountEquals(0)
        compose.onNodeWithText("Faces").performClick()
        assertEquals(1, faces)
    }

    @Test
    fun facesOpenToHappySadAndSurprised() {
        show(Skeleton.TWO_LEGS, current = CharacterPart.FACE_SAD, facesOpen = true)
        compose.onNodeWithText("Sad").assertIsSelected()
        compose.onNodeWithText("Happy").assertIsNotSelected()
        compose.onNodeWithText("Surprised").performClick()
        compose.onNodeWithText("Happy").performClick()
        assertEquals(listOf(CharacterPart.FACE_SURPRISED, CharacterPart.FACE_HAPPY), picked)
    }

    @Test
    fun theGuideHasAnEye() {
        show(Skeleton.FOUR_LEGS)
        compose.onNodeWithContentDescription("Hide Guide").performClick()
        compose.onNodeWithText("Guide").performClick()
        assertEquals(2, guides)
    }

    @Test
    fun aHiddenGuidesEyeShowsIt() {
        show(Skeleton.FOUR_LEGS, guideShown = false)
        compose.onNodeWithContentDescription("Show Guide").performClick()
        assertEquals(1, guides)
    }

    @Test
    fun theStripHasEveryButtonToo() {
        show(Skeleton.WINGS, facesOpen = true, horizontal = true)
        for (part in CharacterRules.parts(Skeleton.WINGS) + CharacterRules.FACES) compose.onNodeWithText(part.label).performClick()
        assertEquals(CharacterRules.parts(Skeleton.WINGS) + CharacterRules.FACES, picked)
        compose.onNodeWithText("Guide").performClick()
        assertEquals(1, guides)
    }

    @Test
    fun theTilesPickASkeleton() {
        val chosen = mutableListOf<Skeleton>()
        var closed = 0
        compose.setContent { SkeletonTiles(onPick = { chosen += it }, onClose = { closed++ }) }
        compose.onNodeWithText("Pick a body").assertExists()
        compose.onNodeWithText("Four legs").performClick()
        compose.onNodeWithText("Wings").performClick()
        compose.onNodeWithText("Two legs").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(listOf(Skeleton.FOUR_LEGS, Skeleton.WINGS, Skeleton.TWO_LEGS), chosen)
        assertEquals(1, closed)
    }
}
