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
@Config(sdk = [34], qualifiers = "de-w1280dp-h800dp-mdpi")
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
                    onPress = { b, long -> pressed += (if (long) "L:" else "") + b.id }, onEdit = { edited += it.id }, onResize = { resized += it.id },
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
                DeckGrid(wide, emptyMap(), false, { _, _ -> }, {}, {}, {}, {})
            } }
        }
        val w = rule.onNodeWithText("Wide").fetchSemanticsNode().boundsInRoot.width
        val n = rule.onNodeWithText("N").fetchSemanticsNode().boundsInRoot.width
        assertEquals("span 2 ≈ 2 cells + gap", true, w > n * 1.9f && w < n * 2.3f)
    }

    // ---- gestures in play mode ---------------------------------------------------------------
    private fun showWith(vararg buttons: DeckButton) {
        val d = deck.copy(buttons = buttons.toList())
        rule.setContent {
            MaterialTheme { Box(Modifier.size(1280.dp, 700.dp)) {
                DeckGrid(d, emptyMap(), false, { b, long -> pressed += (if (long) "L:" else "") + b.id }, {}, {}, {}, {})
            } }
        }
    }

    @Test fun longPressRunsSecondaryActionsTapRunsPrimary() {
        showWith(DeckButton("a", "Alpha", actions = listOf(SceneAction("p", "s")), longActions = listOf(SceneAction("p", "t"))))
        rule.onNodeWithText("Alpha").performClick()
        rule.onNodeWithText("Alpha").performTouchInput { longClick() }
        assertEquals(listOf("a", "L:a"), pressed)
    }

    @Test fun holdToFireButtonOnlyShowsHintOnTap() {
        showWith(DeckButton("h", "Danger", actions = listOf(SceneAction("p", "s")), holdToFire = true))
        rule.onNodeWithText("Danger").performClick()
        assertEquals(emptyList<String>(), pressed)
        rule.onNodeWithText("GEDRÜCKT HALTEN").assertExists()
        rule.onNodeWithText("Danger").performTouchInput { longClick() }
        assertEquals(listOf("L:h"), pressed)
    }

    @Test fun plainButtonTreatsLongPressAsTap() { // no long action defined: holding then releasing still triggers it once
        showWith(DeckButton("p", "Plain", actions = listOf(SceneAction("p", "s"))))
        rule.onNodeWithText("Plain").performTouchInput { longClick() }
        assertEquals(listOf("p"), pressed)
    }

    @Test fun stepButtonFiresOnceOnTapAndRepeatsWhileHeld() {
        val step = DeckButton("s", "Main +", actions = listOf(StepAction(ChannelType.MAIN, 1, 1f)))
        showWith(step)
        rule.onNodeWithText("Main +").performClick()
        rule.waitForIdle()
        assertEquals("a tap is exactly one step", listOf("s"), pressed)

        pressed.clear()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Main +").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1200)
        rule.onNodeWithText("Main +").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
        val n = pressed.size
        assertEquals("held ~1.2 s: first step + repeats after 400 ms (every 110 ms)", true, n in 6..12)
        rule.mainClock.advanceTimeBy(1000)
        assertEquals("stops after release", n, pressed.size)
    }
}
