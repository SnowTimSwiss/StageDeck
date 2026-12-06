package app.stagedeck.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.FaderScale
import app.stagedeck.core.ucnet.MixerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w1280dp-h800dp-mdpi")
class FaderTileTest {
    @get:Rule val rule = createComposeRule()

    private val console = MutableStateFlow(MixerState(faders = mapOf("main/ch1/volume" to 0.5f)))
    private val sent = mutableListOf<Pair<String, Float>>()
    private val deck = Deck("d", "D", columns = 4, buttons = listOf(DeckButton("f", "Main", actions = listOf(FaderAction(ChannelType.MAIN, 1)), span = 2)))

    private fun show(editing: Boolean = false) = rule.setContent {
        MaterialTheme {
            Box(Modifier.size(1280.dp, 700.dp)) {
                DeckGrid(deck, mapOf("f" to ButtonStatus.NEUTRAL), editing, onPress = { _, _ -> }, onEdit = {}, onResize = {}, onAdd = {}, onReorder = {},
                    faderOf = { p -> console.map { it.faders["$p/volume"] } }, onFader = { p, l -> sent += p to l })
            }
        }
    }

    @Test fun dragMovesRelativeAndSendsFinalValue() {
        show()
        rule.onNodeWithText("Main").performTouchInput { down(center); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(40f, 0f), 50) }; up() }
        rule.waitForIdle()
        assertTrue(sent.isNotEmpty())
        assertEquals("main/ch1", sent.last().first)
        assertTrue("moved right relative to 0.5, got ${sent.last().second}", sent.last().second in 0.55f..0.85f) // no jump to the touch position
    }

    @Test fun tapSendsNothing() {
        show()
        rule.onNodeWithText("Main").performClick()
        assertTrue(sent.isEmpty())
    }

    @Test fun doubleTapGoesToUnity() {
        show()
        rule.onNodeWithText("Main").performTouchInput { doubleClick() }
        rule.waitForIdle()
        assertEquals(FaderScale.positionAt(0.0), sent.last().second, 0.0001f)
    }

    @Test fun unknownLevelCannotBeDragged() {
        console.value = MixerState()
        show()
        rule.onNodeWithText("Main").performTouchInput { down(center); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(40f, 0f), 50) }; up() }
        rule.waitForIdle()
        assertTrue(sent.isEmpty())
    }

    @Test fun editModeDoesNotSend() {
        show(editing = true)
        rule.onNodeWithText("Main").performTouchInput { doubleClick() }
        assertTrue(sent.isEmpty())
    }
}
