package app.stagedeck.core.ucnet

import kotlinx.coroutines.flow.StateFlow

/** What the UI needs from a console connection (real [UcClient] or the offline [DemoLink]). */
interface MixerLink {
    val state: StateFlow<MixerState>
    val status: StateFlow<ConnectionStatus>
    fun start()
    fun stop()
    fun setMute(channelPath: String, muted: Boolean)
    fun recallScene(projectFile: String, sceneFile: String)
}
