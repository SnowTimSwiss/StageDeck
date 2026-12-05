package app.stagedeck.core.ucnet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

data class DiscoveredMixer(val name: String, val model: String, val serial: String, val host: String)

/** Listens for the console's UDP broadcast announcements on port 47809. */
object Discovery {
    fun listen(): Flow<DiscoveredMixer> = flow {
        val socket = DatagramSocket(null).apply {
            reuseAddress = true
            broadcast = true
            soTimeout = 1000 // lets us notice cancellation
            bind(InetSocketAddress(Ucnet.DISCOVERY_PORT))
        }
        try {
            val buf = ByteArray(2048)
            while (true) {
                currentCoroutineContext().ensureActive()
                val dp = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(dp)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                parse(buf.copyOf(dp.length), dp.address.hostAddress ?: continue)?.let { emit(it) }
            }
        } finally {
            socket.close()
        }
    }.flowOn(Dispatchers.IO)

    /** Visible for testing. */
    fun parse(packet: ByteArray, host: String): DiscoveredMixer? {
        if (packet.size < Ucnet.PREFIX_SIZE + 20) return null
        if (!Ucnet.HEADER.indices.all { packet[it] == Ucnet.HEADER[it] }) return null
        val payload = packet.copyOfRange(Ucnet.PREFIX_SIZE + 20, packet.size)
        val parts = String(payload, Charsets.UTF_8).split('\u0000')
        // [model, ?, serial, name, ...]
        val model = parts.getOrNull(0).orEmpty()
        val serial = parts.getOrNull(2).orEmpty()
        if (serial.isBlank()) return null
        val name = parts.getOrNull(3).orEmpty().ifBlank { model }
        return DiscoveredMixer(name = name, model = model, serial = serial, host = host)
    }
}
