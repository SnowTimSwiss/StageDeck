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
        val faders = HashMap<String, Float>()
        val unity = FaderScale.positionAt(0.0)
        for (i in 1..32) faders["line/ch$i/volume"] = unity
        for (i in 1..8) faders["filtergroup/ch$i/volume"] = unity
        faders["main/ch1/volume"] = unity
        return MixerState(mutes = mutes, faders = faders, names = nm, counts = mapOf("line" to 32, "filtergroup" to 8), project = "Demo.proj", scene = "Demo-Szene")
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

    private val fades = HashMap<String, Job>()

    override fun setLevel(channelPath: String, level: Float, fadeMs: Int) {
        fades.remove(channelPath)?.cancel()
        val to = level.coerceIn(0f, 1f)
        val from = _state.value.faderOf(channelPath)
        fun apply(v: Float) = _state.update { it.copy(faders = it.faders + ("$channelPath/volume" to v)) }
        if (fadeMs <= 0 || from == null) apply(to) else fades[channelPath] = scope.launchFade(from, to, fadeMs, ::apply)
    }

    override fun stepLevel(channelPath: String, db: Float) {
        val from = _state.value.faderOf(channelPath) ?: return
        setLevel(channelPath, FaderScale.step(from, db), 0)
    }

    override val capture = ParamCapture()

    override fun recallScene(projectFile: String, sceneFile: String) {
        _state.update { it.copy(project = projectFile, scene = sceneFile) }
    }
}
