package app.stagedeck

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

    private companion object { const val DEMO = "demo" }

    private var foreground = false
    private var discoveryJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    // ---- lifecycle -------------------------------------------------------------------------
    fun setForeground(fg: Boolean) {
        foreground = fg
        refresh()
    }

    private fun refresh() {
        val host = _host.value
        if (foreground && host != null) {
            stopDiscovery()
            if (client.value == null) client.value = (if (host == DEMO) DemoLink(viewModelScope) else UcClient(host, scope = viewModelScope)).also { it.start() }
        } else {
            client.value?.stop(); client.value = null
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
        client.value?.stop()
    }

    // ---- actions ---------------------------------------------------------------------------
    fun press(button: DeckButton) {
        val c = client.value ?: return
        if (status.value != ConnectionStatus.CONNECTED) return
        for (cmd in ButtonLogic.plan(button, mixer.value)) when (cmd) {
            is Command.SetMute -> c.setMute(cmd.channelPath, cmd.muted)
            is Command.RecallScene -> c.recallScene(cmd.project, cmd.scene)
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

    fun deleteButton(deckId: String, buttonId: String) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { d -> if (d.id == deckId) d.copy(buttons = d.buttons.filterNot { it.id == buttonId }) else d })
    }

    fun moveButton(deckId: String, buttonId: String, delta: Int) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { d ->
            if (d.id != deckId) return@map d
            val i = d.buttons.indexOfFirst { it.id == buttonId }
            val j = i + delta
            if (i < 0 || j !in d.buttons.indices) return@map d
            val l = d.buttons.toMutableList(); l.add(j, l.removeAt(i)); d.copy(buttons = l)
        })
    }

    fun updateDeck(deckId: String, name: String, columns: Int) = edit { cfg ->
        cfg.copy(decks = cfg.decks.map { if (it.id == deckId) it.copy(name = name.ifBlank { it.name }, columns = columns.coerceIn(1, 8)) else it })
    }

    fun addDeck(): String {
        val id = newId()
        edit { it.copy(decks = it.decks + Deck(id, "Seite ${it.decks.size + 1}")) }
        return id
    }

    fun deleteDeck(deckId: String) = edit { cfg ->
        if (cfg.decks.size <= 1) cfg else cfg.copy(decks = cfg.decks.filterNot { it.id == deckId })
    }
}
