package app.stagedeck.core

import app.stagedeck.core.ucnet.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.Deflater
import kotlin.test.*

/** Talks to a fake console over a real TCP socket. */
class ClientE2eTest {
    private fun ubj(vararg kv: Pair<String, Any>): ByteArray {
        val o = ByteArrayOutputStream()
        o.write('{'.code)
        for ((k, v) in kv) {
            o.write('i'.code); o.write(k.length); o.write(k.toByteArray())
            when (v) {
                is String -> { o.write('S'.code); o.write('i'.code); o.write(v.length); o.write(v.toByteArray()) }
                is Int -> { o.write('i'.code); o.write(v) }
                is ByteArray -> o.write(v)
            }
        }
        o.write('}'.code)
        return o.toByteArray()
    }

    private fun zb(): ByteArray {
        val ch = ubj("values" to ubj("mute" to 0, "username" to "Kick"))
        val root = ubj("id" to "Synchronize", "children" to ubj("line" to ubj("children" to ubj("ch1" to ch))))
        val d = Deflater().apply { setInput(root); finish() }
        val buf = ByteArray(4096); val n = d.deflate(buf); d.end()
        return Ucnet.encode("ZB", ByteArray(4) + buf.copyOf(n))
    }

    private fun pvPacket(key: String, v: Float) = Ucnet.encode("PV",
        key.toByteArray() + byteArrayOf(0, 0, 0) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(v).array())

    @Test fun connectSyncMuteAndLivePush() = runBlocking {
        val server = ServerSocket(0)
        val received = LinkedBlockingQueue<Packet>()
        val serverJob = launch(Dispatchers.IO) {
            server.accept().use { s ->
                val out = s.getOutputStream()
                val frames = FrameReader()
                val buf = ByteArray(4096)
                var synced = false
                while (isActive) {
                    val n = s.getInputStream().read(buf)
                    if (n < 0) break
                    frames.feed(buf, n) { p ->
                        received.add(p)
                        if (p.code == "JM" && !synced) { synced = true; out.write(zb()); out.flush() }
                    }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = UcClient("127.0.0.1", server.localPort, scope)
        client.start()
        try {
            withTimeout(5000) { client.status.first { it == ConnectionStatus.CONNECTED } }
            assertEquals("Kick", client.state.value.nameOf("line", 1))
            assertEquals(false, client.state.value.mutes["line/ch1/mute"])

            // first thing the console must see is the Subscribe JSON
            val first = withContext(Dispatchers.IO) { received.poll(2, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals("JM", first.code)
            assertTrue(String(first.data, 4, first.data.size - 4).contains("\"Subscribe\""))

            // mute: optimistic locally + correct PV on the wire
            client.setMute("line/ch1", true)
            assertEquals(true, client.state.value.mutes["line/ch1/mute"])
            var pv: Packet?
            val deadline = System.currentTimeMillis() + 3000
            do { pv = withContext(Dispatchers.IO) { received.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) } } while (pv?.code != "PV" && System.currentTimeMillis() < deadline)
            assertNotNull(pv); assertEquals("PV", pv.code)
            assertContentEquals("line/ch1/mute".toByteArray() + byteArrayOf(0, 0, 0) + byteArrayOf(0, 0, -128, 63), pv.data)
        } finally {
            client.stop(); scope.cancel(); server.close(); serverJob.cancel()
        }
    }

    @Test fun reconnectsQuicklyWhenConsoleDropsTheConnection() = runBlocking {
        val server = ServerSocket(0)
        val accepts = java.util.concurrent.atomic.AtomicInteger()
        val serverJob = launch(Dispatchers.IO) {
            while (isActive) { runCatching { server.accept().close(); accepts.incrementAndGet() } }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = UcClient("127.0.0.1", server.localPort, scope)
        client.start()
        try {
            // backoff is 0.5s, 1s, 2s ... so 3 connects take ~3.5s; a spin-until-timeout bug would need >10s
            withTimeout(6000) { while (accepts.get() < 3) delay(50) }
            assertEquals(ConnectionStatus.DISCONNECTED, client.status.value.takeIf { it != ConnectionStatus.CONNECTING } ?: ConnectionStatus.DISCONNECTED)
        } finally {
            client.stop(); scope.cancel(); server.close(); serverJob.cancel()
        }
    }

    @Test fun sceneRecallSendsRestorePresetJson() = runBlocking {
        val server = ServerSocket(0)
        val received = LinkedBlockingQueue<Packet>()
        val serverJob = launch(Dispatchers.IO) {
            server.accept().use { s ->
                val frames = FrameReader(); val buf = ByteArray(4096)
                while (isActive) { val n = s.getInputStream().read(buf); if (n < 0) break; frames.feed(buf, n) { received.add(it) } }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = UcClient("127.0.0.1", server.localPort, scope)
        client.start()
        try {
            delay(300)
            client.recallScene("01.Show.proj", "02.Akt1.scn")
            var json: String? = null
            val deadline = System.currentTimeMillis() + 3000
            while (json == null && System.currentTimeMillis() < deadline) {
                val p = withContext(Dispatchers.IO) { received.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS) } ?: continue
                if (p.code != "JM") continue
                val text = String(p.data, 4, p.data.size - 4)
                if (text.contains("RestorePreset")) {
                    json = text
                    // the 2-byte length prefix must equal the JSON byte length
                    assertEquals(text.toByteArray().size, (p.data[0].toInt() and 0xFF) or ((p.data[1].toInt() and 0xFF) shl 8))
                }
            }
            assertNotNull(json)
            assertTrue(json.contains("\"presetFile\": \"presets/proj/01.Show.proj/02.Akt1.scn\""))
        } finally {
            client.stop(); scope.cancel(); server.close(); serverJob.cancel()
        }
    }
}
