package io.github.drtomasito.doodleden

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Polish round 3 (B11): the "More" tray shows each brush's stroke once it is made, its icon until then. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp")
class MoreBrushesTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestActivityKnown()).around(compose)

    @Test
    fun strokesAndIconsTogetherStillPickAndFitUpright() {
        // (made as the history strip's test makes its pictures: Compose's own ImageBitmap() fails under Robolectric)
        val stroke: ImageBitmap = Bitmap.createBitmap(530, 162, Bitmap.Config.ARGB_8888).asImageBitmap()
        var asked = 0
        val picked = mutableListOf<String>()
        compose.setContent {
            MoreBrushes(
                brushes = KidBrushes.MORE,
                available = { true },
                current = "spray",
                paint = Color.Red,
                onPick = { picked += it.id },
                onClose = {},
                // half the strokes made, the rest still icons
                preview = { b -> if (KidBrushes.MORE.indexOf(b) % 2 == 0) stroke else null },
                loadPreviews = { asked++ },
            )
        }
        compose.waitForIdle()
        assertEquals("the strokes asked for once", 1, asked)
        compose.onNodeWithText("Spray").assertIsSelected()
        compose.onNodeWithText("Watercolor").performClick()
        compose.onNodeWithText("Sparkle").performClick()
        assertEquals(listOf("watercolor", "sparkle"), picked)
    }

    @Test
    fun aPaleColourShowsItsStrokeInInk() {
        assertEquals(Color.Red, strokeInk(Color.Red))
        assertEquals(Color(0xFF2F5FD0), strokeInk(Color(0xFF2F5FD0)))
        // white and pale yellow would hardly show on cream
        assertEquals(Kid.Ink.copy(alpha = 0.55f), strokeInk(Color.White))
        assertEquals(Kid.Ink.copy(alpha = 0.55f), strokeInk(Color(0xFFFFF59D)))
    }
}
