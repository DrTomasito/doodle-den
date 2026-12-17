package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Animation A2: the Stage, shown with a wooden doll (no engine), dragged and tapped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1400dp-h900dp")
class PuppetStageTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val S = PuppetSkeletons

    private var homes = 0
    private var draws = 0

    private fun show(state: StageState, extras: Boolean = false) {
        compose.setContent {
            PuppetStage(
                state, onHome = { homes++ }, onDraw = { draws++ }, animate = false,
                rail = { if (extras) Text("Moves here") },
                bottom = { if (extras) Column { Text("Bottom row here") } },
            )
        }
        compose.waitForIdle()
    }

    private fun drag(from: PuppetPoint, by: Offset) {
        compose.onNodeWithTag(STAGE_TAG).performTouchInput {
            down(Offset(from.x, from.y))
            for (k in 1..6) moveTo(Offset(from.x + by.x * k / 6f, from.y + by.y * k / 6f))
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun itShowsADollAndADraggedHandBendsTheArm() {
        val state = StageState(PuppetDoll.make(Skeleton.TWO_LEGS))
        show(state)
        assertNotNull("placed once the stage has a size", state.place)
        compose.onNodeWithText("Draw").assertExists()
        compose.onNodeWithText("Home").assertExists()
        compose.onNodeWithText("Reset").assertExists()
        compose.onNodeWithText("Fix joints").assertExists()
        compose.onNodeWithText("Faces").assertExists()
        // a handle on each hand and foot, the head and the tail's tip
        val handles = state.handlePoints()
        assertEquals(setOf(S.ARM_LEFT_LOWER, S.ARM_RIGHT_LOWER, S.LEG_LEFT_LOWER, S.LEG_RIGHT_LOWER, S.HEAD, S.TAIL_3), handles.keys)
        val hand = handles.getValue(S.ARM_LEFT_LOWER)
        val before = state.pose
        // the hand dragged up and out: the arm follows, and stays when let go
        val target = hand + PuppetPoint(60f, -160f)
        drag(hand, Offset(60f, -160f))
        assertNull(state.held)
        assertNotEquals(before.directions[S.ARM_LEFT_UPPER], state.pose.directions[S.ARM_LEFT_UPPER])
        val after = state.handlePoints().getValue(S.ARM_LEFT_LOWER)
        assertTrue("the hand went toward the finger: $hand to $after (finger at $target)", after.distanceTo(target) < hand.distanceTo(target) / 3f)
        assertTrue("within its limits", PuppetSolve.pastLimits(state.puppet, state.pose).isEmpty())
        // the other arm was left alone
        assertEquals(before.directions[S.ARM_RIGHT_UPPER], state.pose.directions[S.ARM_RIGHT_UPPER])
        // Reset puts it back
        compose.onNodeWithText("Reset").performClick()
        compose.waitForIdle()
        assertEquals(PuppetSolve.drawnPose(state.puppet), state.pose)
        assertEquals(state.home, state.place)
        compose.onNodeWithText("Draw").performClick()
        compose.onNodeWithText("Home").performClick()
        assertEquals(1, draws)
        assertEquals(1, homes)
    }

    @Test
    fun oneFingerOnTheCharacterMovesIt() {
        val state = StageState(PuppetDoll.make(Skeleton.TWO_LEGS))
        show(state)
        val start = state.place!!
        // the body's middle (no handle there)
        val f = state.frame()!!
        val body = f.bones.getValue(S.BODY)
        val mid = PuppetPoint((body.joint.x + body.tip.x) / 2f, (body.joint.y + body.tip.y) / 2f)
        drag(mid, Offset(-80f, 30f))
        assertEquals(start.x - 80f, state.place!!.x, 1f)
        assertEquals(start.y + 30f, state.place!!.y, 1f)
        assertEquals(PuppetSolve.drawnPose(state.puppet), state.pose)
    }

    @Test
    fun fixJointsMovesAJointAndItIsKept() {
        var kept: Puppet? = null
        val state = StageState(PuppetDoll.make(Skeleton.TWO_LEGS), onFixed = { kept = it })
        show(state)
        compose.onNodeWithText("Fix joints").performClick()
        compose.waitForIdle()
        assertTrue(state.fixing)
        compose.onNodeWithText("Done").assertExists()
        // a dot on every joint, and on the hands, feet, head and tail tip
        val dots = state.fixDots()
        assertTrue(FixDot(S.ARM_LEFT_LOWER, tip = false) in dots) // the elbow
        assertTrue(FixDot(S.ARM_LEFT_LOWER, tip = true) in dots) // the hand
        assertTrue(FixDot(S.HEAD, tip = true) in dots)
        val shoulder = dots.getValue(FixDot(S.ARM_LEFT_UPPER, tip = false))
        val was = state.puppet.bone(S.ARM_LEFT_UPPER)!!.joint
        val scale = state.home!!.size
        drag(shoulder, Offset(30f, 24f))
        val moved = state.puppet.bone(S.ARM_LEFT_UPPER)!!.joint
        assertEquals(was.x + 30f / scale, moved.x, 1.5f / scale)
        assertEquals(was.y + 24f / scale, moved.y, 1.5f / scale)
        // the character stands still meanwhile: the dot is under the finger
        val now = state.fixDots().getValue(FixDot(S.ARM_LEFT_UPPER, tip = false))
        assertEquals(shoulder.x + 30f, now.x, 1.5f)
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertFalse(state.fixing)
        assertNotNull("kept", kept)
        assertEquals(moved, kept!!.bone(S.ARM_LEFT_UPPER)!!.joint)
        assertTrue(S.ARM_LEFT_UPPER in kept!!.handPlaced)
        // and a hand dragged afterwards turns the arm from its new shoulder
        assertEquals(moved, state.puppet.bone(S.ARM_LEFT_UPPER)!!.joint)
    }

    @Test
    fun facesSwapAndOnlyTheOnesDrawnShow() {
        val state = StageState(PuppetDoll.make(Skeleton.TWO_LEGS))
        show(state)
        assertEquals(CharacterPart.FACE_HAPPY, state.shownFace)
        compose.onNodeWithText("Faces").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Surprised").performClick()
        compose.waitForIdle()
        assertEquals(CharacterPart.FACE_SURPRISED, state.shownFace)
        assertEquals(CharacterPart.FACE_SURPRISED, state.frame()!!.face)
    }

    @Test
    fun aPuppetWithOneFaceDrawnHasNoFacesButton() {
        val doll = PuppetDoll.make(Skeleton.TWO_LEGS)
        val oneFace = doll.with(doll.puppet.copy(parts = doll.puppet.parts.filter { it.face == null || it.face == CharacterPart.FACE_SAD }))
        show(StageState(oneFace))
        compose.onNodeWithText("Faces").assertDoesNotExist()
    }

    @Test
    fun theNextSessionsHaveARowAndRailButtons() {
        show(StageState(PuppetDoll.make(Skeleton.FOUR_LEGS)), extras = true)
        compose.onNodeWithText("Moves here").assertExists()
        compose.onNodeWithText("Bottom row here").assertExists()
    }

    @Test
    fun twoFingersMovePinchAndTwistAboutWhereTheyAre() {
        val state = StageState(PuppetDoll.make(Skeleton.WINGS))
        state.layout(1000f, 700f)
        val p = state.place!!
        // turned a quarter and doubled about the feet: the feet stay
        state.transform(0f, 0f, 2f, 90f, p.x, p.y)
        assertEquals(p.x, state.place!!.x, 0.01f)
        assertEquals(p.size * 2f, state.place!!.size, 0.001f)
        assertEquals(90f, state.place!!.turn, 0.01f)
        // about a point to the right: the feet swing round it
        state.reset()
        state.transform(0f, 0f, 1f, 90f, p.x + 100f, p.y)
        assertEquals(p.x + 100f, state.place!!.x, 0.01f)
        assertEquals(p.y - 100f, state.place!!.y, 0.01f)
        // never too small or too big
        state.reset()
        state.transform(0f, 0f, 100f, 0f, p.x, p.y)
        assertEquals(p.size * 4f, state.place!!.size, 0.001f)
    }

    @Test
    fun theHelloWaveIsWithinEveryLimitAndEndsAsDrawn() {
        for (skeleton in Skeleton.entries) {
            val doll = PuppetDoll.make(skeleton)
            val move = StageWave.move(skeleton)
            for (f in move.frames) assertTrue("$skeleton", PuppetSolve.pastLimits(doll.puppet, PuppetSolve.named(doll.puppet, f.pose)).isEmpty())
            val state = StageState(doll)
            state.layout(1000f, 700f)
            state.waveHello()
            assertTrue(state.playing)
            state.tick(700)
            assertNotEquals(PuppetSolve.drawnPose(doll.puppet), state.shownPose().copy(shift = PoseShift.HOME))
            state.tick(PuppetPlay.length(move).toLong() + 50)
            assertFalse(state.playing)
            // and once only
            state.waveHello()
            assertFalse(state.playing)
        }
    }
}
