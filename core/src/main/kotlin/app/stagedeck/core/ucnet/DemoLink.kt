package app.stagedeck.core.ucnet

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Simulated 32-channel console for trying the UI without hardware. Not used with a real desk. */
class DemoLink(private val scope: CoroutineScope) : MixerLink {
    private val names = listOf(
        "Kick", "Snare", "Hi-Hat", "Tom 1", "Tom 2", "OH L", "OH R", "Bass DI",
        "Gitarre", "Keys L", "Keys R", "Sax", "Lead Vox", "Backing 1", "Backing 2", "Chor",
        "Sprecher 1", "Sprecher 2", "Sprecher 3", "Sprecher 4", "Headset 1", "Headset 2", "Headset 3", "Headset 4",
        "Zuspieler L", "Zuspieler R", "Ansage", "Pult-TB", "Spare 1", "Spare 2", "Spare 3", "Spare 4",
    )
    private val dcas = listOf("Band", "Gesang", "Sprechmix", "Zuspieler", "FX", "Alle", "Publikum", "Spare")

    private val _state = MutableStateFlow(initial())
    override val state: StateFlow<MixerState> = _state.asStateFlow()
    private val _status = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()
    private var job: Job? = null

    private fun initial(): MixerState {
        val mutes = HashMap<String, Boolean>()
        val nm = HashMap<String, String>()
        names.forEachIndexed { i, n -> nm["line/ch${i + 1}/username"] = n; mutes["line/ch${i + 1}/mute"] = i >= 16 }
        dcas.forEachIndexed { i, n -> nm["filtergroup/ch${i + 1}/username"] = n; mutes["filtergroup/ch${i + 1}/mute"] = false }
        return MixerState(mutes = mutes, names = nm, counts = mapOf("line" to 32, "filtergroup" to 8), project = "Demo.proj", scene = "Demo-Szene")
    }

    override fun start() {
        if (job?.isActive == true) return
        _status.value = ConnectionStatus.CONNECTING
        job = scope.launch {
            delay(600)
            _status.value = ConnectionStatus.CONNECTED
            // pretend someone touches the desk now and then, to show live feedback
            while (isActive) {
                delay(7000)
                _state.update { s -> val k = "line/ch13/mute"; s.copy(mutes = s.mutes + (k to !(s.mutes[k] ?: false))) }
            }
        }
    }

    override fun stop() { job?.cancel(); job = null; _status.value = ConnectionStatus.DISCONNECTED }

    override fun setMute(channelPath: String, muted: Boolean) {
        _state.update { it.copy(mutes = it.mutes + ("$channelPath/mute" to muted)) }
    }

    override fun recallScene(projectFile: String, sceneFile: String) {
        _state.update { it.copy(project = projectFile, scene = sceneFile) }
    }
}
