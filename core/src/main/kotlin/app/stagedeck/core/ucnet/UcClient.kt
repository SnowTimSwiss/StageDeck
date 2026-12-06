package app.stagedeck.core.ucnet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Connection to one console. Call [start]; it connects, syncs and reconnects forever until
 * [stop]. [state] is updated live from console pushes (also when changed on the desk).
 */
class UcClient(
    private val host: String,
    private val port: Int = Ucnet.TCP_PORT,
    private val scope: CoroutineScope,
) : MixerLink {
    override val capture = ParamCapture()
    private val _state = MutableStateFlow(MixerState())
    override val state: StateFlow<MixerState> = _state.asStateFlow()

    private val _status = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val outbound = Channel<ByteArray>(Channel.UNLIMITED)
    private var job: Job? = null
    private val fades = java.util.concurrent.ConcurrentHashMap<String, Job>()

    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var backoff = 500L
            while (isActive) {
                _status.value = ConnectionStatus.CONNECTING
                try {
                    runSession()
                    backoff = 500L
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    // fall through to reconnect
                }
                _status.value = ConnectionStatus.DISCONNECTED
                delay(backoff)
                backoff = minOf(backoff * 2, 5000L)
            }
        }
    }

    override fun stop() {
        cancelFades()
        job?.cancel()
        job = null
        _status.value = ConnectionStatus.DISCONNECTED
    }

    /** Sets mute for a channel key like `line/ch5`; applied optimistically, then confirmed by the console. */
    override fun setMute(channelPath: String, muted: Boolean) {
        val key = "$channelPath/mute"
        _state.update { it.copy(mutes = it.mutes + (key to muted)) }
        outbound.trySend(Ucnet.encode("PV", key.toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0) + floatLe(if (muted) 1f else 0f)))
    }

    override fun setLevel(channelPath: String, level: Float, fadeMs: Int) {
        fades.remove(channelPath)?.cancel()
        val target = level.coerceIn(0f, 1f)
        val from = _state.value.faderOf(channelPath)
        if (fadeMs <= 0 || from == null || from == target) {
            sendLevel(channelPath, target)
        } else {
            fades[channelPath] = scope.launchFade(from, target, fadeMs) { sendLevel(channelPath, it) }
        }
    }

    override fun stepLevel(channelPath: String, db: Float) {
        val from = _state.value.faderOf(channelPath) ?: return // unknown position: do nothing rather than guess
        fades.remove(channelPath)?.cancel()
        sendLevel(channelPath, FaderScale.step(from, db))
    }

    private fun sendLevel(channelPath: String, level: Float) {
        val key = "$channelPath/volume"
        _state.update { it.copy(faders = it.faders + (key to level)) }
        outbound.trySend(Ucnet.encode("PV", key.toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0) + floatLe(level)))
    }

    private fun cancelFades() {
        fades.values.forEach { it.cancel() }
        fades.clear()
    }

    /** Recalls a scene of a project, e.g. `01.Show.proj` / `02.Act1.scn`. */
    override fun recallScene(projectFile: String, sceneFile: String) {
        val json = buildJsonObject {
            put("id", "RestorePreset")
            put("url", "presets")
            put("presetTarget", "")
            put("presetTargetSlave", 0)
            put("presetFile", "presets/proj/$projectFile/$sceneFile")
        }
        outbound.trySend(jsonPacket(json))
    }

    // ---------------------------------------------------------------------------------------

    private suspend fun runSession() = withContext(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = 1000
            socket.connect(InetSocketAddress(host, port), 3000)
            cancelFades()
            _state.value = MixerState()
            val reducer = StateReducer(capture)
            while (outbound.tryReceive().isSuccess) { /* drop commands queued while offline */ }
            outbound.trySend(jsonPacket(SUBSCRIBE)) // must be the very first packet on the wire

            coroutineScope {
                val out = socket.getOutputStream()
                launch { // writer
                    for (bytes in outbound) { out.write(bytes); out.flush() }
                }
                launch { // keep-alive: KA + a file request the console answers, so we notice dead links
                    var id = 1
                    while (isActive) {
                        outbound.send(Ucnet.encode("KA"))
                        outbound.send(Ucnet.encode("FR", byteArrayOf((id shr 8).toByte(), id.toByte(), 0x46, 0x74, 0x62, 0x72, 0, 0)))
                        id = (id % 0xFFFE) + 1
                        delay(1000)
                    }
                }

                val input = socket.getInputStream()
                val frames = FrameReader()
                val buf = ByteArray(16 * 1024)
                var lastRecv = System.nanoTime()
                try {
                    while (isActive) {
                        val n = try { input.read(buf) } catch (_: SocketTimeoutException) { 0 }
                        if (n < 0) throw IOException("Console closed the connection")
                        if (n == 0) { // read timeout: only a problem if the console has been silent too long
                            if (System.nanoTime() - lastRecv > TIMEOUT_NS) throw IOException("Console stopped answering")
                            continue
                        }
                        lastRecv = System.nanoTime()
                        frames.feed(buf, n) { p ->
                            val before = _state.value
                            val next = reducer.apply(before, p)
                            if (next !== before) _state.value = next
                            if (_status.value != ConnectionStatus.CONNECTED && next.counts.isNotEmpty()) {
                                _status.value = ConnectionStatus.CONNECTED
                            }
                        }
                    }
                } finally {
                    runCatching { socket.close() } // unblocks the writer if the link is dead
                }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private companion object {
        const val TIMEOUT_NS = 5_000_000_000L

        val SUBSCRIBE = buildJsonObject {
            put("id", "Subscribe")
            put("clientName", "StageDeck")
            put("clientInternalName", "ucremoteapp")
            put("clientType", "StudioLive API")
            put("clientDescription", "StageDeck")
            put("clientIdentifier", "133d066a919ea0ea")
            put("clientOptions", "perm users levl redu rtan")
            put("clientEncoding", 23106)
        }

        // same layout as the reference client (JSON.stringify with 1-space indent)
        val pretty = Json { prettyPrint = true; prettyPrintIndent = " " }

        fun floatLe(f: Float): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(f).array()

        /** JM payload: u16 LE length, 00 00, JSON. */
        fun jsonPacket(json: JsonObject): ByteArray {
            val body = pretty.encodeToString(JsonObject.serializer(), json).toByteArray(Charsets.UTF_8)
            val data = ByteArray(4 + body.size)
            data[0] = (body.size and 0xFF).toByte()
            data[1] = (body.size shr 8).toByte()
            body.copyInto(data, 4)
            return Ucnet.encode("JM", data)
        }
    }
}
