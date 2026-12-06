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
@Config(sdk = [34], qualifiers = "de-w1280dp-h800dp-mdpi")
class ButtonEditorTest {
    @get:Rule val rule = createComposeRule()

    private var saved: DeckButton? = null
    private val initial = DeckButton("x", "Test", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))))

    private val console = kotlinx.coroutines.flow.MutableStateFlow(MixerState(faders = mapOf("line/ch1/volume" to 0.4f, "main/ch1/volume" to 0.7252f)))

    private fun show(start: DeckButton = initial) = rule.setContent {
        MaterialTheme { ButtonEditor(start, isNew = false, mixer = console, maxSpan = 4, onSave = { saved = it }, onDelete = {}, onDismiss = {}) }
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
        val cmds = ButtonLogic.plan(b.actions, MixerState()).filterIsInstance<Command.SetMute>()
        assertEquals(listOf("line/ch1", "line/ch5"), cmds.map { it.channelPath })
    }

    @Test fun rangesAndListsWithSpaces() {
        assertEquals("5, 15, 20-25", specAfter("5, 15, 20-25"))
        assertEquals(listOf(5, 15, 20, 21, 22, 23, 24, 25), ChannelSpec.parse("5, 15, 20-25"))
    }

    @Test fun levelActionTakesFaderPositionFromConsole() {
        show(DeckButton("x", "Mic", actions = emptyList()))
        rule.onAllNodesWithText("+ Pegel setzen")[0].performScrollTo().performClick()
        rule.onNodeWithText("Pult-Wert übernehmen").performScrollTo().performClick()
        rule.onNodeWithText("3 s").performScrollTo().performClick()
        rule.onNodeWithText("Speichern").performClick()
        val a = saved!!.actions.single() as LevelAction
        assertEquals(0.4f, a.level); assertEquals(3000, a.fadeMs); assertEquals("line/ch1", a.path())
    }

    @Test fun stepActionChoosesDb() {
        show(DeckButton("x", "Main", actions = emptyList()))
        rule.onAllNodesWithText("+ Pegel ±")[0].performScrollTo().performClick()
        rule.onNodeWithText("−3 dB").performScrollTo().performClick()
        rule.onNodeWithText("Speichern").performClick()
        val a = saved!!.actions.single() as StepAction
        assertEquals(-3f, a.db); assertEquals("main/ch1", a.path())
    }

    @Test fun holdToFireHidesLongPressSection() {
        show()
        rule.onNodeWithText("Beim langen Drücken (optional)").assertExists()
        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.onNodeWithText("Beim langen Drücken (optional)").assertDoesNotExist()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(true, saved!!.holdToFire)
    }

    @Test fun longPressActionsAreSeparate() {
        show()
        // second "+ Szene laden" button belongs to the long-press list (tap list has the first)
        rule.onAllNodesWithText("+ Szene laden")[1].performScrollTo().performClick()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(1, saved!!.actions.size); assertEquals(1, saved!!.longActions.size)
        assertEquals(true, saved!!.longActions[0] is SceneAction)
    }

    @Test fun pickerSelectsChannelsByName() {
        console.value = MixerState(names = mapOf("line/ch2/username" to "Piano"), counts = mapOf("line" to 8))
        show()
        rule.onAllNodesWithText("Wählen")[0].performClick()
        rule.onNodeWithText("Keine").performClick()
        rule.onNodeWithText("2 Piano").performClick()
        rule.onNodeWithText("5").performClick()
        rule.onNodeWithText("6").performClick()
        rule.onNodeWithText("OK").performClick()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals("2,5,6", (saved!!.actions[0] as MuteAction).targets[0].spec)
    }

    @Test fun duplicateCallsBackWithDraft() {
        var dup: DeckButton? = null
        rule.setContent { MaterialTheme { ButtonEditor(initial, isNew = false, mixer = console, maxSpan = 4, onSave = {}, onDelete = {}, onDismiss = {}, onDuplicate = { dup = it }) } }
        rule.onNodeWithText("Duplizieren").performClick()
        assertEquals("Test", dup?.label)
    }

    @Test fun faderActionWidensButtonAndPageActionPicksDeck() {
        rule.setContent { MaterialTheme { ButtonEditor(initial.copy(actions = emptyList()), isNew = true, mixer = console, maxSpan = 4, onSave = { saved = it }, onDelete = {}, onDismiss = {},
            decks = listOf(Deck("a", "Akt 1", 4, emptyList()), Deck("b", "Akt 2", 4, emptyList()))) } }
        rule.onAllNodesWithText("+ Fader (Ziehen)")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("+ Seite wechseln")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("Akt 2")[0].performScrollTo().performClick()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(2, saved!!.span)
        assertEquals(PageAction("b"), saved!!.actions[1])
    }

    @Test fun takeLevelsFromConsoleAddsLevelActions() {
        console.value = MixerState(faders = mapOf("line/ch1/volume" to 0.4f, "line/ch2/volume" to 0.6f), counts = mapOf("line" to 4))
        show()
        rule.onAllNodesWithText("+ Pegel vom Pult übernehmen …")[0].performScrollTo().performClick()
        rule.onNodeWithText("Alle").performClick()
        rule.onNodeWithText("Hinzufügen").performClick()
        rule.onNodeWithText("Speichern").performClick()
        val levels = saved!!.actions.filterIsInstance<LevelAction>()
        assertEquals(listOf(1 to 0.4f, 2 to 0.6f), levels.map { it.number to it.level })
    }

    @Test fun waitActionCanBeAdded() {
        show()
        rule.onAllNodesWithText("+ Warten")[0].performScrollTo().performClick()
        rule.onAllNodesWithText("3 s")[0].performScrollTo().performClick()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(WaitAction(3000), saved!!.actions.last())
    }
}
