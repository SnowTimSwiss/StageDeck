package app.stagedeck.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.stagedeck.core.deck.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercises the real grid (tap, edit, resize, drag & drop) without a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-mdpi")
class DeckGridTest {
    @get:Rule val rule = createComposeRule()

    private val deck = Deck("d", "D", columns = 4, buttons = listOf("A", "B", "C", "D").map { DeckButton(it.lowercase(), it) })

    private var pressed = mutableListOf<String>()
    private var edited = mutableListOf<String>()
    private var resized = mutableListOf<String>()
    private var reordered: List<String>? = null

    private fun show(editing: Boolean) = rule.setContent {
        MaterialTheme {
            Box(Modifier.size(1280.dp, 700.dp)) {
                DeckGrid(
                    deck, deck.buttons.associate { it.id to ButtonStatus.OFF }, editing,
                    onPress = { pressed += it.id }, onEdit = { edited += it.id }, onResize = { resized += it.id },
                    onAdd = {}, onReorder = { reordered = it },
                )
            }
        }
    }

    @Test fun tapPressesInPlayMode() {
        show(editing = false)
        rule.onNodeWithText("B").performClick()
        assertEquals(listOf("b"), pressed); assertEquals(emptyList<String>(), edited)
    }

    @Test fun playModeCannotDrag() {
        show(editing = false)
        rule.onNodeWithText("A").performTouchInput {
            down(center); advanceEventTime(800)
            repeat(12) { moveBy(Offset(width / 3f, 0f), 50) }
            up()
        }
        assertEquals(null, reordered)
    }

    @Test fun tapEditsInEditMode() {
        show(editing = true)
        rule.onNodeWithText("C").performClick()
        assertEquals(listOf("c"), edited); assertEquals(emptyList<String>(), pressed)
    }

    @Test fun resizeChipCyclesWidthWithoutEditing() {
        show(editing = true)
        rule.onAllNodesWithText("↔ 1")[0].performClick()
        assertEquals(listOf("a"), resized); assertEquals(emptyList<String>(), edited)
    }

    @Test fun longPressDragReordersAndReportsOnDrop() {
        show(editing = true)
        rule.onNodeWithText("A").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            repeat(20) { moveBy(Offset(width / 4f, 0f), 40) } // ~ 5 tile widths to the right
            up()
        }
        rule.waitForIdle()
        val order = reordered
        assertEquals("drop must report a new order", true, order != null)
        assertEquals(setOf("a", "b", "c", "d"), order!!.toSet())
        assertEquals("A must have moved", false, order.first() == "a")
    }

    @Test fun wideTileTakesTwoColumns() {
        val wide = deck.copy(buttons = listOf(DeckButton("w", "Wide", span = 2), DeckButton("n", "N")))
        rule.setContent {
            MaterialTheme { Box(Modifier.size(1280.dp, 700.dp)) {
                DeckGrid(wide, emptyMap(), false, {}, {}, {}, {}, {})
            } }
        }
        val w = rule.onNodeWithText("Wide").fetchSemanticsNode().boundsInRoot.width
        val n = rule.onNodeWithText("N").fetchSemanticsNode().boundsInRoot.width
        assertEquals("span 2 ≈ 2 cells + gap", true, w > n * 1.9f && w < n * 2.3f)
    }
}
