package app.stagedeck.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.MixerState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** English is the default language; German is only used when the device language is German. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w1280dp-h800dp-mdpi")
class EnglishUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun editorIsEnglishByDefault() {
        var saved: DeckButton? = null
        rule.setContent {
            MaterialTheme {
                ButtonEditor(DeckButton("x", "T", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1"))))), false,
                    MutableStateFlow(MixerState()), 4, onSave = { saved = it }, onDelete = {}, onDismiss = {})
            }
        }
        rule.onNodeWithText("Edit button").assertExists()
        rule.onNodeWithText("Duplicate").assertExists()
        rule.onNodeWithText("Save").performClick()
        assertEquals("T", saved?.label)
    }
}
