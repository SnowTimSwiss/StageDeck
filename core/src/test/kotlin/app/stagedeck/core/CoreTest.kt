package app.stagedeck.core

import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import kotlin.test.*

class CoreTest {
    private fun pv(key: String, f: Float) =
        Ucnet.encode("PV", key.toByteArray() + byteArrayOf(0, 0, 0) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(f).array())

    private fun ps(key: String, v: String) = Ucnet.encode("PS", key.toByteArray() + byteArrayOf(0, 0, 0) + v.toByteArray() + 0)

    @Test fun encodeMatchesReferenceLayout() {
        val p = Ucnet.encode("KA")
        assertContentEquals(byteArrayOf(0x55, 0x43, 0, 1, 6, 0, 'K'.code.toByte(), 'A'.code.toByte(), 0x68, 0, 0x65, 0), p)
    }

    @Test fun frameReaderHandlesSplitsAndCoalescing() {
        val a = pv("line/ch1/mute", 1f)
        val b = Ucnet.encode("KA")
        val all = a + b + a
        val got = mutableListOf<Packet>()
        val r = FrameReader()
        all.toList().chunked(5).forEach { r.feed(it.toByteArray()) { p -> got += p } }
        assertEquals(listOf("PV", "KA", "PV"), got.map { it.code })
    }

    @Test fun frameReaderResyncsOnGarbage() {
        val got = mutableListOf<Packet>()
        FrameReader().feed(byteArrayOf(1, 2, 3) + Ucnet.encode("KA")) { got += it }
        assertEquals(1, got.size)
    }

    @Test fun paramValueUpdatesMuteAndIgnoresUntracked() {
        val r = StateReducer()
        var s = r.apply(MixerState(), Packet("PV", pv("line/ch5/mute", 1f).copyOfRange(12, pv("line/ch5/mute", 1f).size)))
        assertEquals(true, s.mutes["line/ch5/mute"])
        s = r.apply(s, Packet("PV", pv("line/ch5/mute", 0f).drop(12).toByteArray()))
        assertEquals(false, s.mutes["line/ch5/mute"])
        val same = r.apply(s, Packet("PV", pv("line/ch5/aux3", 0.5f).drop(12).toByteArray()))
        assertSame(s, same)
    }

    @Test fun paramStringSetsName() {
        val s = StateReducer().apply(MixerState(), Packet("PS", ps("line/ch2/username", "Vocal").drop(12).toByteArray()))
        assertEquals("Vocal", s.nameOf("line", 2))
    }

    private fun ubjObj(vararg kv: Pair<String, Any>): ByteArray {
        val o = ByteArrayOutputStream()
        fun str(s: String) { o.write('S'.code); o.write('i'.code); o.write(s.length); o.write(s.toByteArray()) }
        fun key(s: String) { o.write('i'.code); o.write(s.length); o.write(s.toByteArray()) }
        o.write('{'.code)
        for ((k, v) in kv) {
            key(k)
            when (v) {
                is String -> str(v)
                is Int -> { o.write('i'.code); o.write(v) }
                is ByteArray -> o.write(v)
            }
        }
        o.write('}'.code)
        return o.toByteArray()
    }

    private fun syncPayload(): ByteArray {
        val ch1 = ubjObj("values" to ubjObj("mute" to 1, "username" to "Kick"))
        val ch2 = ubjObj("values" to ubjObj("mute" to 0))
        val line = ubjObj("children" to ubjObj("ch1" to ch1, "ch2" to ch2))
        val root = ubjObj("id" to "Synchronize", "children" to ubjObj("line" to line))
        val d = Deflater(); d.setInput(root); d.finish()
        val out = ByteArray(4096); val n = d.deflate(out); d.end()
        return out.copyOf(n)
    }

    @Test fun captureDumpsFullTree() {
        val cap = ParamCapture()
        StateReducer(cap).apply(MixerState(), Packet("ZB", byteArrayOf(0, 0, 0, 0) + syncPayload()))
        assertEquals(listOf("line/ch1/mute = 1", "line/ch1/username = Kick", "line/ch2/mute = 0"), cap.dumpLines())
    }

    @Test fun syncViaZbParsesTree() {
        val s = StateReducer().apply(MixerState(), Packet("ZB", byteArrayOf(0, 0, 0, 0) + syncPayload()))
        assertEquals(true, s.mutes["line/ch1/mute"])
        assertEquals(false, s.mutes["line/ch2/mute"])
        assertEquals("Kick", s.nameOf("line", 1))
        assertEquals(2, s.counts["line"])
    }

    @Test fun syncViaChunksParsesTree() {
        val z = syncPayload()
        val half = z.size / 2
        fun ck(off: Int, part: ByteArray) = Packet("CK", ByteArray(4) +
            ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(off).putInt(z.size).putInt(part.size).array() + part)
        val r = StateReducer()
        var s = r.apply(MixerState(), ck(0, z.copyOfRange(0, half)))
        assertTrue(s.mutes.isEmpty())
        s = r.apply(s, ck(half, z.copyOfRange(half, z.size)))
        assertEquals(true, s.mutes["line/ch1/mute"])
    }

    @Test fun garbageNeverThrows() {
        val s = MixerState()
        assertSame(s, StateReducer().apply(s, Packet("ZB", ByteArray(50) { it.toByte() })))
    }

    @Test fun discoveryParse() {
        val payload = "StudioLive 32SC\u0000x\u0000SERIAL123\u0000Foh Desk\u0000".toByteArray()
        val pkt = Ucnet.encode("DA", ByteArray(8 + 0) ) // 12 prefix + 8 -> need 20 bytes before payload
        val full = pkt.copyOf(Ucnet.PREFIX_SIZE + 20) + payload
        val d = Discovery.parse(full, "10.0.0.5")
        assertEquals("SERIAL123", d?.serial); assertEquals("Foh Desk", d?.name); assertEquals("10.0.0.5", d?.host)
    }

    @Test fun channelSpec() {
        assertEquals(listOf(5, 15, 20, 21, 22, 23, 24, 25), ChannelSpec.parse("5, 15, 20-25"))
        assertEquals(listOf(3, 4), ChannelSpec.parse("4-3 ; x 3"))
        assertEquals(emptyList(), ChannelSpec.parse("0, abc"))
        val expected = listOf(1, 2, 3, 4, 5, 7)
        assertEquals(expected, ChannelSpec.parse("1,2-5,7"))
        assertEquals(expected, ChannelSpec.parse("1, 2 - 5, 7"))
        assertEquals(expected, ChannelSpec.parse("1 2–5 7"))
        assertEquals(listOf(1, 5), ChannelSpec.parse("1,5"))
    }

    private val group = DeckButton("g", "G", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1-2")))))

    @Test fun toggleMutesAllUnlessAllMuted() {
        val mixed = MixerState(mutes = mapOf("line/ch1/mute" to true, "line/ch2/mute" to false))
        assertTrue(ButtonLogic.plan(group.actions, mixed).all { it is Command.SetMute && it.muted })
        val all = MixerState(mutes = mapOf("line/ch1/mute" to true, "line/ch2/mute" to true))
        assertTrue(ButtonLogic.plan(group.actions, all).all { it is Command.SetMute && !it.muted })
    }

    @Test fun statusReflectsConsole() {
        assertEquals(ButtonStatus.UNKNOWN, ButtonLogic.status(group, MixerState()))
        assertEquals(ButtonStatus.PARTIAL, ButtonLogic.status(group, MixerState(mutes = mapOf("line/ch1/mute" to true, "line/ch2/mute" to false))))
        assertEquals(ButtonStatus.ON, ButtonLogic.status(group, MixerState(mutes = mapOf("line/ch1/mute" to true, "line/ch2/mute" to true))))
        val unmute = group.copy(actions = listOf(MuteAction(group.actions.filterIsInstance<MuteAction>().first().targets, MuteMode.UNMUTE)))
        assertEquals(ButtonStatus.ON, ButtonLogic.status(unmute, MixerState(mutes = mapOf("line/ch1/mute" to false, "line/ch2/mute" to false))))
        assertEquals(ButtonStatus.NEUTRAL, ButtonLogic.status(DeckButton("s", "S", actions = listOf(SceneAction("p", "s"))), MixerState()))
    }

    @Test fun repositoryRoundTripAndCorruptFallback() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val f = java.io.File(dir, "decks.json")
        val repo = DeckRepository(f)
        val cfg = DeckConfig(decks = listOf(Deck("d", "D", 3, listOf(group, DeckButton("s", "S", actions = listOf(SceneAction("p.proj", "s.scn")))))))
        repo.save(cfg)
        assertEquals(cfg, repo.load())
        f.writeText("{broken")
        assertEquals(DeckConfig.default(), repo.load())
        assertTrue(java.io.File(dir, "decks.json.bad").exists())
    }

    @Test fun reorderAndSpan() {
        val a = DeckButton("a", "A"); val b = DeckButton("b", "B", span = 2); val c = DeckButton("c", "C")
        val deck = Deck("d", "D", columns = 3, buttons = listOf(a, b, c))
        assertEquals(listOf("c", "a", "b"), deck.reordered(listOf("c", "a")).buttons.map { it.id }) // unlisted keep place at end
        assertEquals(listOf("b", "a", "c"), deck.reordered(listOf("b", "zzz", "a", "c", "b")).buttons.map { it.id })
        assertEquals(2, deck.spanOf(b)); assertEquals(1, deck.spanOf(a))
        assertEquals(3, deck.copy(columns = 3).spanOf(b.copy(span = 9))) // never wider than the grid
        assertEquals(1, deck.spanOf(b.copy(span = 0)))
    }

    @Test fun oldConfigWithoutSpanStillLoads() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val f = java.io.File(dir, "decks.json")
        f.writeText("""{"version":1,"decks":[{"id":"d","name":"D","columns":4,"buttons":[{"id":"b","label":"B","color":4280391411,"actions":[{"type":"mute","targets":[{"type":"LINE","spec":"1-2"}],"mode":"TOGGLE"}]}]}]}""")
        val cfg = DeckRepository(f).load()
        assertEquals("B", cfg.decks[0].buttons[0].label); assertEquals(1, cfg.decks[0].buttons[0].span)
    }
}
