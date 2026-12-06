package app.stagedeck

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = DeckRepository(File(app.filesDir, "decks.json"))
    private val prefs = app.getSharedPreferences("stagedeck", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(repo.load())
    val config: StateFlow<DeckConfig> = _config.asStateFlow()

    /** Host we want to be connected to (null = connect screen). */
    private val _host = MutableStateFlow<String?>(null)
    val host: StateFlow<String?> = _host.asStateFlow()

    val lastHost: String get() = prefs.getString("host", "") ?: ""

    private val _discovered = MutableStateFlow<List<DiscoveredMixer>>(emptyList())
    val discovered: StateFlow<List<DiscoveredMixer>> = _discovered.asStateFlow()

    private val client = MutableStateFlow<MixerLink?>(null)

    val mixer: StateFlow<MixerState> = client
        .flatMapLatest { it?.state ?: flowOf(MixerState()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MixerState())

    /** Separate flow so the deck only recomposes when the scene name changes. */
    val scene: StateFlow<String?> = mixer.map { it.scene }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val status: StateFlow<ConnectionStatus> = client
        .flatMapLatest { it?.status ?: flowOf(ConnectionStatus.DISCONNECTED) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ConnectionStatus.DISCONNECTED)

    /** Per-button status; recomputed only when something relevant changes. */
    val buttonStatus: StateFlow<Map<String, ButtonStatus>> =
        combine(_config, mixer, status) { cfg, mx, st ->
            cfg.decks.flatMap { it.buttons }.associate { b ->
                b.id to if (st == ConnectionStatus.CONNECTED) ButtonLogic.status(b, mx) else ButtonStatus.UNKNOWN
            }
        }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private fun str(id: Int, vararg a: Any) = getApplication<Application>().getString(id, *a)

    private companion object { const val DEMO = "demo" }

    private var foreground = false
    private var discoveryJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    // ---- lifecycle -------------------------------------------------------------------------
    fun setForeground(fg: Boolean) {
        foreground = fg
        refresh()
    }

    private fun refresh() {
        val host = _host.value
        if (foreground && host != null) {
            stopDiscovery()
            acquireWifiLock()
            if (client.value == null) client.value = (if (host == DEMO) DemoLink(viewModelScope) else UcClient(host, scope = viewModelScope)).also { it.start() }
        } else {
            client.value?.stop(); client.value = null
            releaseWifiLock()
            if (foreground && host == null) startDiscovery() else stopDiscovery()
        }
    }

    fun connect(host: String) {
        val h = host.trim()
        if (h.isEmpty()) return
        prefs.edit().putString("host", h).apply()
        _host.value = h
        refresh()
    }

    fun connectDemo() {
        _host.value = DEMO
        refresh()
    }

    fun disconnect() {
        _host.value = null
        refresh()
    }

    /** Keeps the Wi-Fi radio out of power-save while we talk to the console (less latency/jitter). */
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wifi = getApplication<Application>().applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = runCatching { wifi.createWifiLock(mode, "stagedeck").apply { setReferenceCounted(false); acquire() } }.getOrNull()
    }

    private fun releaseWifiLock() {
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    private fun startDiscovery() {
        if (discoveryJob?.isActive == true) return
        val wifi = getApplication<Application>().applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        // Without this many devices drop broadcast packets to save power.
        multicastLock = wifi.createMulticastLock("stagedeck").apply { setReferenceCounted(false); acquire() }
        discoveryJob = viewModelScope.launch {
            try {
                Discovery.listen().collect { m ->
                    _discovered.update { list -> list.filterNot { it.serial == m.serial } + m }
                }
            } catch (_: java.io.IOException) {
                // port busy / no wifi: manual IP still works
            }
        }
    }

    private fun stopDiscovery() {
        discoveryJob?.cancel(); discoveryJob = null
        multicastLock?.takeIf { it.isHeld }?.release(); multicastLock = null
    }

    override fun onCleared() {
        stopDiscovery()
        releaseWifiLock()
        client.value?.stop()
    }

    // ---- actions ---------------------------------------------------------------------------
    /**
     * Runs a tap ([long] = false) or long press of [button].
     * With "hold to fire" only the long press runs the button's actions.
     */
    fun press(button: DeckButton, long: Boolean = false) {
        val actions = when {
            button.holdToFire -> if (long) button.actions else return
            long -> button.longActions
            else -> button.actions
        }
        val cmds = ButtonLogic.plan(actions, mixer.value)
        // Runs right away on the main thread until the first wait, so taps stay instant.
        viewModelScope.launch {
            for (cmd in cmds) {
                if (cmd is Command.Wait) { delay(cmd.ms.toLong()); continue }
                if (cmd is Command.GoToPage) { _pageRequests.tryEmit(cmd.deckId); continue } // works offline too
                val c = client.value ?: continue
                if (status.value != ConnectionStatus.CONNECTED) continue // re-checked after every wait
                when (cmd) {
                    is Command.SetMute -> c.setMute(cmd.channelPath, cmd.muted)
                    is Command.SetLevel -> c.setLevel(cmd.channelPath, cmd.level, cmd.fadeMs)
                    is Command.StepLevel -> c.stepLevel(cmd.channelPath, cmd.db)
                    is Command.RecallScene -> c.recallScene(cmd.project, cmd.scene)
                    else -> {}
                }
            }
        }
    }

    private val _pageRequests = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** A button asked to open another page. */
    val pageRequests: SharedFlow<String> = _pageRequests.asSharedFlow()

    /** Fader tiles: move a fader (no fade). Ignored while not connected. */
    fun setFader(channelPath: String, level: Float) {
        if (status.value == ConnectionStatus.CONNECTED) client.value?.setLevel(channelPath, level, 0)
    }

    /** Live fader position of one channel; emits only when that fader changes. */
    fun faderFlow(channelPath: String): Flow<Float?> =
        mixer.map { it.faderOf(channelPath) }.distinctUntilChanged()

    /** Live mute state of one channel (null = unknown); emits only when it changes. */
    fun muteFlow(channelPath: String): Flow<Boolean?> =
        mixer.map { it.mutes["$channelPath/mute"] }.distinctUntilChanged()

    fun nameFlow(type: String, n: Int): Flow<String?> = mixer.map { it.nameOf(type, n) }.distinctUntilChanged()

    /** Mixer view: flip the mute of one channel. Ignored while offline or when its state is unknown. */
    fun toggleMute(channelPath: String) {
        if (status.value != ConnectionStatus.CONNECTED) return
        val now = mixer.value.mutes["$channelPath/mute"] ?: return
        client.value?.setMute(channelPath, !now)
    }

    // ---- diagnostics: find the console's real parameter names ----------------------------------
    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    fun toggleRecording() {
        val on = !_recording.value
        client.value?.capture?.let { it.recording = on; if (on) it.clear() }
        _recording.value = on
    }

    fun exportDump(uri: Uri) = exportLines(uri) { it.capture.dumpLines() }
    fun exportLive(uri: Uri) = exportLines(uri) { it.capture.liveLines() }

    private fun exportLines(uri: Uri, lines: (MixerLink) -> List<String>) {
        val l = client.value?.let(lines).orEmpty()
        viewModelScope.launch(Dispatchers.IO) {
            if (l.isEmpty()) { _messages.emit(str(R.string.msg_no_data)); return@launch }
            val ok = runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(l.joinToString("\n").toByteArray()) }
            }.isSuccess
            _messages.emit(str(if (ok) R.string.msg_saved else R.string.msg_save_failed))
        }
    }

    // ---- backup ----------------------------------------------------------------------------
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Short user-facing results (export/import), shown as toasts. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun exportTo(uri: Uri) {
        val text = repo.encode(_config.value)
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
            }.isSuccess
            _messages.emit(str(if (ok) R.string.msg_saved else R.string.msg_save_failed))
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }.takeIf { it.size <= 2_000_000 }?.decodeToString()
            }.getOrNull()
            val cfg = text?.let { repo.decode(it) }
            if (cfg == null) { _messages.emit(str(R.string.msg_invalid_backup)); return@launch }
            // keep what was there until now, just in case
            DeckRepository(File(getApplication<Application>().filesDir, "decks.backup.json")).save(_config.value)
            edit { cfg }
            _messages.emit(str(R.string.msg_imported, cfg.decks.size))
        }
    }

    // ---- editing ---------------------------------------------------------------------------
    private fun edit(transform: (DeckConfig) -> DeckConfig) {
        val next = transform(_config.value)
        if (next == _config.value) return
        _config.value = next
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { repo.save(next) }
    }

    fun newId() = UUID.randomUUID().toString().take(8)

    fun upsertButton(deckId: String, button: DeckButton) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { d ->
            if (d.id != deckId) d
            else if (d.buttons.any { it.id == button.id }) d.copy(buttons = d.buttons.map { if (it.id == button.id) button else it })
            else d.copy(buttons = d.buttons + button)
        })
    }

    fun duplicateButton(deckId: String, button: DeckButton, copyLabel: String) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { if (it.id == deckId) it.duplicated(button, newId(), copyLabel) else it })
    }

    fun deleteButton(deckId: String, buttonId: String) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { d -> if (d.id == deckId) d.copy(buttons = d.buttons.filterNot { it.id == buttonId }) else d })
    }

    fun reorderButtons(deckId: String, ids: List<String>) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { if (it.id == deckId) it.reordered(ids) else it })
    }

    fun updateDeck(deckId: String, name: String, columns: Int) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { if (it.id == deckId) it.copy(name = name.ifBlank { it.name }, columns = columns.coerceIn(1, 8)) else it })
    }

    fun addDeck(): String {
        val id = newId()
        edit { it.copy(decks = it.decks + Deck(id, str(R.string.page_default_name, it.decks.size + 1))) }
        return id
    }

    fun deleteDeck(deckId: String) = edit { cfg ->
        if (cfg.decks.size <= 1) cfg else cfg.copy(decks = cfg.decks.filterNot { it.id == deckId })
    }
}
