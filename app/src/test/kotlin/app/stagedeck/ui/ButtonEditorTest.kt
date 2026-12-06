package app.stagedeck.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.MixerState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class ButtonEditorTest {
    @get:Rule val rule = createComposeRule()

    private var saved: DeckButton? = null
    private val initial = DeckButton("x", "Test", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))))

    private fun show() = rule.setContent {
        MaterialTheme { ButtonEditor(initial, isNew = false, mixer = MixerState(), maxSpan = 4, onSave = { saved = it }, onDelete = {}, onDismiss = {}) }
    }

    private fun specAfter(input: String): String {
        show()
        val field = rule.onNode(hasSetTextAction() and hasText("1"))
        field.performTextClearance()
        rule.onNode(hasSetTextAction() and hasText("Nummern", substring = true)).performTextInput(input)
        rule.onNodeWithText("Speichern").performClick()
        return ((saved!!.actions[0] as MuteAction).targets[0]).spec
    }

    @Test fun commaSeparatedChannelsInOneField() {
        val spec = specAfter("1,5")
        assertEquals("1,5", spec)
        val b = saved!!
        val cmds = ButtonLogic.plan(b, MixerState()).filterIsInstance<Command.SetMute>()
        assertEquals(listOf("line/ch1", "line/ch5"), cmds.map { it.channelPath })
    }

    @Test fun rangesAndListsWithSpaces() {
        assertEquals("5, 15, 20-25", specAfter("5, 15, 20-25"))
        assertEquals(listOf(5, 15, 20, 21, 22, 23, 24, 25), ChannelSpec.parse("5, 15, 20-25"))
    }
}
