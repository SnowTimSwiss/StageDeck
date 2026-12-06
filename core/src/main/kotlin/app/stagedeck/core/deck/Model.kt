package app.stagedeck.core.deck

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Console channel types; [path] is the key prefix the console uses. */
@Serializable
enum class ChannelType(val path: String, val label: String) {
    LINE("line", "Kanal"),
    RETURN("return", "Return"),
    FXRETURN("fxreturn", "FX-Return"),
    AUX("aux", "Aux"),
    FX("fxbus", "FX-Bus"),
    SUB("sub", "Subgruppe"),
    MAIN("main", "Main"),
    DCA("filtergroup", "DCA"),
}

/** A set of channels of one type, written like `5, 15, 20-25`. */
@Serializable
data class ChannelSet(val type: ChannelType, val spec: String) {
    fun numbers(): List<Int> = ChannelSpec.parse(spec)
    fun paths(): List<String> = numbers().map { "${type.path}/ch$it" }
}

object ChannelSpec {
    const val MAX = 128

    /** Parses `5, 15, 20-25` (comma/semicolon/space separated). Invalid parts are ignored. */
    fun parse(spec: String): List<Int> {
        val out = sortedSetOf<Int>()
        // "2 - 5", "2 – 5" (en dash) and "2-5" all mean the range 2..5
        val normalized = spec.replace(Regex("\\s*[-–—]\\s*"), "-")
        for (part in normalized.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }) {
            val bounds = part.split('-').map { it.trim().toIntOrNull() }
            when {
                bounds.size == 1 && bounds[0] != null -> add(out, bounds[0]!!, bounds[0]!!)
                bounds.size == 2 && bounds[0] != null && bounds[1] != null ->
                    add(out, minOf(bounds[0]!!, bounds[1]!!), maxOf(bounds[0]!!, bounds[1]!!))
            }
        }
        return out.toList()
    }

    /** Inverse of [parse]: `[1,2,3,5,7,8]` -> `1-3,5,7,8` (runs of 3+ become ranges). */
    fun format(numbers: Collection<Int>): String {
        val n = numbers.filter { it in 1..MAX }.distinct().sorted()
        val parts = mutableListOf<String>()
        var i = 0
        while (i < n.size) {
            var j = i
            while (j + 1 < n.size && n[j + 1] == n[j] + 1) j++
            if (j - i >= 2) parts += "${n[i]}-${n[j]}" else for (k in i..j) parts += "${n[k]}"
            i = j + 1
        }
        return parts.joinToString(",")
    }

    private fun add(out: MutableSet<Int>, from: Int, to: Int) {
        for (n in from.coerceAtLeast(1)..to.coerceAtMost(MAX)) out.add(n)
    }
}

enum class MuteMode { TOGGLE, MUTE, UNMUTE }

@Serializable
sealed interface DeckAction

/** Mutes/unmutes/toggles all [targets] together. */
@Serializable
@SerialName("mute")
data class MuteAction(val targets: List<ChannelSet>, val mode: MuteMode = MuteMode.TOGGLE) : DeckAction {
    fun paths(): List<String> = targets.flatMap { it.paths() }.distinct()
}

/** Moves one fader to [level] (fader position 0..1, taken from the console), optionally faded over [fadeMs]. */
@Serializable
@SerialName("level")
data class LevelAction(val channelType: ChannelType, val number: Int, val level: Float, val fadeMs: Int = 0) : DeckAction {
    fun path() = "${channelType.path}/ch$number"
}

/** Moves one fader up/down by [db] (approximate) from wherever it is now. */
@Serializable
@SerialName("step")
data class StepAction(val channelType: ChannelType, val number: Int, val db: Float) : DeckAction {
    fun path() = "${channelType.path}/ch$number"
}

/**
 * Turns the button into a fader: drag sideways on the tile to move the fader relative to where it
 * is now (never jumps); double tap returns to unity. Used as the only action of a button.
 */
@Serializable
@SerialName("fader")
data class FaderAction(val channelType: ChannelType, val number: Int) : DeckAction {
    fun path() = "${channelType.path}/ch$number"
}

/** Pauses a button's action sequence for [ms] (e.g. fade down, wait 3 s, then mute). */
@Serializable
@SerialName("wait")
data class WaitAction(val ms: Int) : DeckAction

/** Switches the app to another page (deck). */
@Serializable
@SerialName("page")
data class PageAction(val deckId: String) : DeckAction

/** Recalls a scene by project/scene file name, e.g. `01.Show.proj` and `02.Act1.scn`. */
@Serializable
@SerialName("scene")
data class SceneAction(val project: String, val scene: String) : DeckAction

@Serializable
data class DeckButton(
    val id: String,
    val label: String,
    /** ARGB. */
    val color: Long = 0xFF2E7D32,
    val actions: List<DeckAction> = emptyList(),
    /** Optional second set of actions, run on a long press. */
    val longActions: List<DeckAction> = emptyList(),
    /** Safety: a tap only shows a hint; [actions] run only on a long press. */
    val holdToFire: Boolean = false,
    /** Width in grid columns (1 = normal). Clamped to the deck's column count when shown. */
    val span: Int = 1,
)

@Serializable
data class Deck(
    val id: String,
    val name: String,
    val columns: Int = 4,
    val buttons: List<DeckButton> = emptyList(),
) {
    /** Buttons in the order given by [ids]; unknown ids are ignored, buttons not listed keep their place at the end. */
    fun reordered(ids: List<String>): Deck {
        val byId = buttons.associateBy { it.id }
        val ordered = ids.distinct().mapNotNull { byId[it] }
        return copy(buttons = ordered + buttons.filter { it.id !in ids })
    }

    fun spanOf(b: DeckButton) = b.span.coerceIn(1, columns)

    /** Adds a copy of [source] (with [newId]) right after the button that has the same id. */
    fun duplicated(source: DeckButton, newId: String, label: String = source.label): Deck {
        val copy = source.copy(id = newId, label = label)
        val at = buttons.indexOfFirst { it.id == source.id }
        return copy(buttons = if (at < 0) buttons + copy else buttons.toMutableList().also { it.add(at + 1, copy) })
    }
}

@Serializable
data class DeckConfig(val version: Int = 1, val decks: List<Deck>) {
    companion object {
        fun default() = DeckConfig(
            decks = listOf(
                Deck(
                    id = "deck-1",
                    name = "Theater",
                    buttons = listOf(
                        DeckButton("b1", "Mics 1-8", 0xFF1565C0, listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1-8"))))),
                        DeckButton("b2", "DCA 1", 0xFF6A1B9A, listOf(MuteAction(listOf(ChannelSet(ChannelType.DCA, "1"))))),
                    ),
                ),
            ),
        )
    }
}
