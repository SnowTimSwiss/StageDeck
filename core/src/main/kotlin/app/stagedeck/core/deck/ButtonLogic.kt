package app.stagedeck.core.deck

import app.stagedeck.core.ucnet.MixerState

sealed interface Command {
    data class SetMute(val channelPath: String, val muted: Boolean) : Command
    data class RecallScene(val project: String, val scene: String) : Command
}

/** ON = all mute actions satisfied, OFF = none, PARTIAL = mixed, NEUTRAL = no mute action. */
enum class ButtonStatus { ON, OFF, PARTIAL, NEUTRAL, UNKNOWN }

object ButtonLogic {
    private fun mutedAt(s: MixerState, path: String): Boolean? = s.mutes["$path/mute"]

    /** Commands a tap on [button] sends. TOGGLE: if every target is muted -> unmute all, else mute all. */
    fun plan(button: DeckButton, state: MixerState): List<Command> = button.actions.flatMap { a ->
        when (a) {
            is SceneAction -> listOf(Command.RecallScene(a.project, a.scene))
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
            if (a !is MuteAction) continue
            for (p in a.paths()) {
                val muted = mutedAt(state, p) ?: return ButtonStatus.UNKNOWN
                total++
                if (muted == (a.mode != MuteMode.UNMUTE)) satisfied++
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
