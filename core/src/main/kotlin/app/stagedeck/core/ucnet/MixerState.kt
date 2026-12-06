package app.stagedeck.core.ucnet

/**
 * Immutable snapshot of what we know about the console.
 * Keys are console paths such as `line/ch5/mute` or `filtergroup/ch2/username`.
 */
data class MixerState(
    val mutes: Map<String, Boolean> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
    /** Fader positions 0.0..1.0 as sent by the console, keyed like `line/ch5/volume`. */
    val faders: Map<String, Float> = emptyMap(),
    /** Number of channels per console channel type (`line`, `filtergroup`, ...). */
    val counts: Map<String, Int> = emptyMap(),
    val project: String? = null,
    val scene: String? = null,
) {
    fun isMuted(key: String): Boolean? = mutes[key]

    /** Fader position of a channel path such as `line/ch5`, or null if unknown. */
    fun faderOf(channelPath: String): Float? = faders["$channelPath/volume"]

    /** Display name of channel [n] of [type], falling back to null when unnamed. */
    fun nameOf(type: String, n: Int): String? = names["$type/ch$n/username"]?.takeIf { it.isNotBlank() }

    companion object {
        fun muteKey(type: String, n: Int) = "$type/ch$n/mute"
    }
}

enum class ConnectionStatus { DISCONNECTED, CONNECTING, CONNECTED }
