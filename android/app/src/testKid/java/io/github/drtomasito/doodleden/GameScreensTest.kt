package io.github.drtomasito.doodleden

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

/** M13: the game's screens with made-up games: the turn bar and its dots, the lobby's pages, the end, a drop, the replay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp")
class GameScreensTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    private val did = mutableListOf<String>()

    private fun view(canDraw: Boolean, dots: List<Boolean>, banner: String, canUndo: Boolean = canDraw, canPass: Boolean = canDraw, passing: String? = null) =
        GameView(practice = false, banner = banner, canDraw = canDraw, dots = dots, turnName = "Me", canUndo = canUndo, canPass = canPass, ended = false, passing = passing)

    @Test
    fun onYourTurnTheBarShowsTheDotsAndItsButtonsWork() {
        compose.setContent {
            GameTopBar(view(true, listOf(true, true, false), "Your turn!"), onHome = { did += "home" }, onUndo = { did += "undo" }, onPass = { did += "pass" }, onFinish = { did += "finish" })
        }
        compose.onNodeWithText("Your turn!").assertExists()
        compose.onNodeWithContentDescription("2 of 3 lines left").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithText("Pass").performClick()
        compose.onNodeWithText("Finish").performClick()
        compose.onNodeWithText("Home").performClick()
        assertEquals(listOf("undo", "pass", "finish", "home"), did)
    }

    @Test
    fun onTheOthersTurnUndoAndPassAreGreyed() {
        compose.setContent {
            GameTopBar(view(false, listOf(true, true, true, true, true), "Dad is drawing…"), onHome = {}, onUndo = { did += "undo" }, onPass = { did += "pass" }, onFinish = {})
        }
        compose.onNodeWithText("Dad is drawing…").assertExists()
        compose.onNodeWithContentDescription("5 of 5 lines left").assertExists()
        compose.onNodeWithText("Undo").assertIsNotEnabled()
        compose.onNodeWithText("Pass").assertIsNotEnabled()
        compose.onNodeWithText("Finish").assertIsEnabled()
    }

    @Test
    fun theLastDotSaysTheTurnIsPassing() {
        compose.setContent {
            GameTopBar(view(false, listOf(false, false, false), "Your turn!", canUndo = true, canPass = false, passing = "Passing to Dad…"), onHome = {}, onUndo = { did += "undo" }, onPass = {}, onFinish = {})
        }
        compose.onNodeWithText("Passing to Dad…").assertExists()
        compose.onNodeWithText("Undo").assertIsEnabled().performClick()
        assertEquals(listOf("undo"), did)
    }

    @Test
    fun theLobbysFirstPage() {
        compose.setContent { Column { GameChoose(null, onStart = { did += "start" }, onJoin = { did += "join" }, onPractice = { did += "practice" }) } }
        compose.onNodeWithText("Start a game").performClick()
        compose.onNodeWithText("Join a game").performClick()
        compose.onNodeWithText("Practice on this tablet").performClick()
        assertEquals(listOf("start", "join", "practice"), did)
    }

    @Test
    fun settingUpTheStrokesEachTurn() {
        compose.setContent {
            Column {
                GameSetup("Start a game", strokes = 3, onStrokes = { did += "strokes $it" }, nameLabels = listOf("Your name"), names = listOf(""), onName = { _, n -> did += "name $n" }, go = "Start", onGo = { did += "go" })
            }
        }
        compose.onNodeWithText("3").assertIsSelected()
        compose.onNodeWithText("5").performClick()
        compose.onNodeWithText("1").performClick()
        compose.onNodeWithText("Start").performClick()
        assertEquals(listOf("strokes 5", "strokes 1", "go"), did)
    }

    @Test
    fun bothTabletsShowTheSameCode() {
        compose.setContent { Column { GameConfirm("4712", onYes = { did += "yes" }, onNo = { did += "no" }) } }
        compose.onNodeWithText("4712").assertExists()
        compose.onNodeWithText("Yes, the same").performClick()
        compose.onNodeWithText("No").performClick()
        assertEquals(listOf("yes", "no"), did)
    }

    @Test
    fun theGamesFoundAreButtons() {
        compose.setContent { Column { GameFoundList(listOf("Join Dad's game"), problem = null, onJoin = { did += "join $it" }) } }
        compose.onNodeWithText("Join Dad's game").performClick()
        assertEquals(listOf("join 0"), did)
    }

    @Test
    fun beforeAndroidAsksTheParentReadsWhy() {
        compose.setContent { Column { GamePermissionAsk(GamePermissions.sentences(GamePermissions.needed(36))) { did += "ok" } } }
        compose.onNodeWithText(GamePermissions.sentence("android.permission.BLUETOOTH_SCAN")).assertExists()
        compose.onNodeWithText(GamePermissions.sentence("android.permission.NEARBY_WIFI_DEVICES")).assertExists()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("ok"), did)
    }

    @Test
    fun theEnd() {
        compose.setContent { GameEndSheet(practice = false, onReplay = { did += "replay" }, onSave = { did += "save" }, onAlone = { did += "alone" }, onHome = { did += "home" }) }
        compose.onNodeWithText("The end!").assertExists()
        compose.onNodeWithText("Watch the replay").performClick()
        compose.onNodeWithText("Save to Photos").performClick()
        compose.onNodeWithText("Keep drawing alone").performClick()
        compose.onNodeWithText("Home").performClick()
        assertEquals(listOf("replay", "save", "alone", "home"), did)
    }

    @Test
    fun aDropLosesNothingAndOffersToWait() {
        compose.setContent { GameDropped(left = false, waiting = false, onWait = { did += "wait" }, onAlone = { did += "alone" }, onSave = {}, onHome = {}) }
        compose.onNodeWithText("The other tablet went away.").assertExists()
        compose.onNodeWithText("Nothing is lost: the drawing is here.").assertExists()
        compose.onNodeWithText("Wait for it").performClick()
        compose.onNodeWithText("Play on alone").performClick()
        assertEquals(listOf("wait", "alone"), did)
    }

    @Test
    fun theReplayNamesTheTurns() {
        val log = GameLog()
        log.add(0, 1, GameStroke("marker", 0xEF4444, 0.3f, false, 20f, true, listOf(GamePoint(10f, 10f, 0.5f, t = 0), GamePoint(400f, 300f, 0.8f, t = 60))))
        log.add(1, 2, GameStroke("", 0xFFFFFF, -1f, true, 30f, true, listOf(GamePoint(200f, 200f, 1f, t = 0))))
        // (the clock moved by hand: left to itself it runs the replay to its end at once)
        compose.mainClock.autoAdvance = false
        compose.setContent { GameReplay(log.turns(), listOf("Me", "Dad"), onClose = { did += "close" }) }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Turn 1: Me").assertExists()
        compose.mainClock.advanceTimeBy(5000)
        compose.onNodeWithText("Turn 2: Dad").assertExists()
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf("close"), did)
    }
}
