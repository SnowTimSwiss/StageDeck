package app.stagedeck.core.deck

import app.stagedeck.core.ucnet.FaderScale
import app.stagedeck.core.ucnet.MixerState

sealed interface Command {
    data class SetMute(val channelPath: String, val muted: Boolean) : Command
    data class SetLevel(val channelPath: String, val level: Float, val fadeMs: Int) : Command
    data class StepLevel(val channelPath: String, val db: Float) : Command
    data class RecallScene(val project: String, val scene: String) : Command
    data class GoToPage(val deckId: String) : Command
    data class Wait(val ms: Int) : Command
}

/** ON = all state-checkable actions satisfied, OFF = none, PARTIAL = mixed, NEUTRAL = nothing to check, UNKNOWN = console state missing. */
enum class ButtonStatus { ON, OFF, PARTIAL, NEUTRAL, UNKNOWN }

object ButtonLogic {
    private fun mutedAt(s: MixerState, path: String): Boolean? = s.mutes["$path/mute"]

    /** Commands for [actions]. TOGGLE: if every target is muted -> unmute all, else mute all. */
    fun plan(actions: List<DeckAction>, state: MixerState): List<Command> = actions.flatMap { a ->
        when (a) {
            is SceneAction -> listOf(Command.RecallScene(a.project, a.scene))
            is LevelAction -> listOf(Command.SetLevel(a.path(), a.level, a.fadeMs))
            is StepAction -> listOf(Command.StepLevel(a.path(), a.db))
            is PageAction -> listOf(Command.GoToPage(a.deckId))
            is WaitAction -> listOf(Command.Wait(a.ms.coerceIn(0, 60_000)))
            is FaderAction -> emptyList() // handled by dragging the tile itself
            is MuteAction -> {
                val paths = a.paths()
                val target = when (a.mode) {
                    MuteMode.MUTE -> true
                    MuteMode.UNMUTE -> false
                    MuteMode.TOGGLE -> !paths.all { mutedAt(state, it) == true }
                }
                paths.map { Command.SetMute(it, target) }
            }
        }
    }

    fun status(button: DeckButton, state: MixerState): ButtonStatus {
        var total = 0
        var satisfied = 0
        for (a in button.actions) {
            when (a) {
                is MuteAction -> for (p in a.paths()) {
                    val muted = mutedAt(state, p) ?: return ButtonStatus.UNKNOWN
                    total++
                    if (muted == (a.mode != MuteMode.UNMUTE)) satisfied++
                }
                is LevelAction -> {
                    val f = state.faderOf(a.path()) ?: return ButtonStatus.UNKNOWN
                    total++
                    if (FaderScale.isAt(f, a.level)) satisfied++
                }
                else -> {}
            }
        }
        return when {
            total == 0 -> ButtonStatus.NEUTRAL
            satisfied == total -> ButtonStatus.ON
            satisfied == 0 -> ButtonStatus.OFF
            else -> ButtonStatus.PARTIAL
        }
    }
}
