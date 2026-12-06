package app.stagedeck.core.ucnet

import kotlinx.coroutines.flow.StateFlow

/** What the UI needs from a console connection (real [UcClient] or the offline [DemoLink]). */
interface MixerLink {
    val state: StateFlow<MixerState>
    val status: StateFlow<ConnectionStatus>
    /** Diagnostics for finding parameter names (see [ParamCapture]). */
    val capture: ParamCapture
    fun start()
    fun stop()
    fun setMute(channelPath: String, muted: Boolean)
    /** Moves a fader to [level] (0..1); with [fadeMs] > 0 it is eased over that time. */
    fun setLevel(channelPath: String, level: Float, fadeMs: Int = 0)
    /** Moves a fader relative to its current position by [db] (approximate). */
    fun stepLevel(channelPath: String, db: Float)
    fun recallScene(projectFile: String, sceneFile: String)
}
