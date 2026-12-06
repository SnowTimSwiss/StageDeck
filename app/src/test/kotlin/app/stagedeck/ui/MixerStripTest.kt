package app.stagedeck.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.stagedeck.core.deck.ChannelType
import app.stagedeck.core.ucnet.FaderScale
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w1280dp-h800dp-mdpi")
class MixerStripTest {
    @get:Rule val rule = createComposeRule()

    private val level = MutableStateFlow<Float?>(0.5f)
    private val muted = MutableStateFlow<Boolean?>(false)
    private val sent = mutableListOf<Float>()
    private var mutes = 0

    private fun show() = rule.setContent {
        MaterialTheme { Box(Modifier.size(120.dp, 600.dp)) { Strip(ChannelType.LINE, 3, level, muted, MutableStateFlow("Piano"), { sent += it }, { mutes++ }) } }
    }

    @Test fun showsNameAndLevel() { show(); rule.onNodeWithText("Piano").assertExists(); rule.onNodeWithText(FaderScale.label(0.5f)).assertExists() }

    @Test fun dragUpRaisesRelativeAndDownLowers() {
        show()
        rule.onNodeWithText(FaderScale.label(0.5f)).performTouchInput { down(center); repeat(5) { moveBy(Offset(0f, -30f), 50) }; up() }
        rule.waitForIdle()
        assertTrue("got $sent", sent.isNotEmpty() && sent.last() > 0.55f)
        sent.clear()
        rule.onNodeWithText(FaderScale.label(0.5f)).performTouchInput { down(center); repeat(5) { moveBy(Offset(0f, 30f), 50) }; up() }
        rule.waitForIdle()
        assertTrue("got $sent", sent.isNotEmpty() && sent.last() < 0.45f)
    }

    @Test fun doubleTapUnityAndUnknownDoesNothing() {
        show()
        rule.onNodeWithText(FaderScale.label(0.5f)).performTouchInput { doubleClick() }
        rule.waitForIdle()
        assertEquals(FaderScale.positionAt(0.0), sent.last(), 0.0001f)
        sent.clear(); level.value = null; rule.waitForIdle()
        rule.onNodeWithText("–").performTouchInput { down(center); repeat(5) { moveBy(Offset(0f, -30f), 50) }; up() }
        assertTrue(sent.isEmpty())
    }

    @Test fun muteButtonToggles() {
        show(); rule.onNodeWithText("Mute").performClick(); assertEquals(1, mutes)
        muted.value = null; rule.waitForIdle(); rule.onNodeWithText("Mute").performClick(); assertEquals(1, mutes) // unknown state: disabled
    }
}
