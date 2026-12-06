package app.stagedeck.core

import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.*
import kotlinx.coroutines.*
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.*

class LevelsTest {
    // ---- scale -----------------------------------------------------------------------------
    @Test fun unityIsAboutZeroDb() {
        assertEquals(0.7252f, FaderScale.positionAt(0.0), 0.001f)
        assertEquals(0.0, FaderScale.dbAt(0.7252f), 0.05)
        assertEquals("≈ 0 dB", FaderScale.label(0.7252f))
    }

    @Test fun stepsMoveInDbAndStayInBounds() {
        val unity = FaderScale.positionAt(0.0)
        val down = FaderScale.step(unity, -1f)
        assertTrue(down < unity); assertEquals(-1.0, FaderScale.dbAt(down), 0.05)
        assertEquals(3.0, FaderScale.dbAt(FaderScale.step(unity, 3f)), 0.05)
        assertEquals(1f, FaderScale.step(1f, 6f)); // top stays at top
        assertTrue(FaderScale.step(0f, -6f) >= 0f)
        assertEquals("≈ −∞", FaderScale.label(0f))
    }

    @Test fun scaleIsMonotonic() {
        var last = -1f
        for (db in -60..10) { val p = FaderScale.positionAt(db.toDouble()); assertTrue(p > last, "db=$db"); last = p }
    }

    // ---- reducer ---------------------------------------------------------------------------
    private fun pv(key: String, f: Float) = Packet("PV", key.toByteArray() + byteArrayOf(0, 0, 0) +
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(f).array())

    @Test fun faderViaParamValue() {
        val r = StateReducer()
        val s = r.apply(MixerState(), pv("main/ch1/volume", 0.5f))
        assertEquals(0.5f, s.faderOf("main/ch1"))
        assertSame(s, r.apply(s, pv("main/ch1/volume", 0.5f))) // unchanged -> same instance
        assertSame(s, r.apply(s, pv("line/ch1/dca/volume", 0.9f))) // not a master fader key
    }

    @Test fun faderViaFaderPacket() {
        // 3 line channels + 1 main; groups: line(offset 0,count 3), main(offset 3,count 1)
        val vals = intArrayOf(0, 32768, 65535, 47000)
        val bb = ByteBuffer.allocate(8 + vals.size * 2 + 1 + 12).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("fdrs".toByteArray()).putShort(0).putShort(vals.size.toShort())
        vals.forEach { bb.putShort(it.toShort()) }
        bb.put(2)
        bb.putShort(0).putShort(0).putShort(3)
        bb.putShort(7).putShort(3).putShort(1)
        val s = StateReducer().apply(MixerState(), Packet("MS", bb.array()))
        assertEquals(0f, s.faderOf("line/ch1")); assertEquals(1f, s.faderOf("line/ch3")!!, 0.0001f)
        assertEquals(0.5f, s.faderOf("line/ch2")!!, 0.001f); assertEquals(47000 / 65535f, s.faderOf("main/ch1")!!, 0.0001f)
    }

    // ---- logic -----------------------------------------------------------------------------
    private val levelA = LevelAction(ChannelType.LINE, 3, 0.8f)
    private val levelB = LevelAction(ChannelType.LINE, 3, 0.6f, fadeMs = 2000)

    @Test fun levelAndStepPlan() {
        val cmds = ButtonLogic.plan(listOf(levelB, StepAction(ChannelType.MAIN, 1, -1f)), MixerState())
        assertEquals(listOf(Command.SetLevel("line/ch3", 0.6f, 2000), Command.StepLevel("main/ch1", -1f)), cmds)
    }

    @Test fun levelButtonsActLikeRadioButtons() {
        val a = DeckButton("a", "Anna", actions = listOf(levelA))
        val b = DeckButton("b", "Ben", actions = listOf(levelB))
        val atA = MixerState(faders = mapOf("line/ch3/volume" to 0.8f))
        assertEquals(ButtonStatus.ON, ButtonLogic.status(a, atA)); assertEquals(ButtonStatus.OFF, ButtonLogic.status(b, atA))
        val near = MixerState(faders = mapOf("line/ch3/volume" to 0.805f)) // within tolerance
        assertEquals(ButtonStatus.ON, ButtonLogic.status(a, near))
        assertEquals(ButtonStatus.UNKNOWN, ButtonLogic.status(a, MixerState()))
    }

    @Test fun stepButtonsAreNeutral() {
        assertEquals(ButtonStatus.NEUTRAL, ButtonLogic.status(DeckButton("s", "+", actions = listOf(StepAction(ChannelType.MAIN, 1, 1f))), MixerState()))
    }

    @Test fun mixedMuteAndLevelCountsBoth() {
        val b = DeckButton("m", "M", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")), MuteMode.UNMUTE), levelA))
        val st = MixerState(mutes = mapOf("line/ch1/mute" to false), faders = mapOf("line/ch3/volume" to 0.1f))
        assertEquals(ButtonStatus.PARTIAL, ButtonLogic.status(b, st))
    }

    // ---- persistence -----------------------------------------------------------------------
    @Test fun newActionTypesSurviveExportImport() {
        val repo = DeckRepository(kotlin.io.path.createTempDirectory().toFile().resolve("d.json"))
        val btn = DeckButton("x", "X", actions = listOf(levelB, StepAction(ChannelType.MAIN, 1, 3f)),
            longActions = listOf(SceneAction("p.proj", "s.scn")), holdToFire = true, span = 2)
        val cfg = DeckConfig(decks = listOf(Deck("d", "D", 3, listOf(btn))))
        assertEquals(cfg, repo.decode(repo.encode(cfg)))
        assertNull(repo.decode("not json")); assertNull(repo.decode("""{"version":1,"decks":[]}"""))
    }

    // ---- client on the wire ----------------------------------------------------------------
    private fun levelOf(p: Packet): Pair<String, Float>? {
        if (p.code != "PV") return null
        val nul = p.data.indexOf(0)
        return String(p.data, 0, nul) to ByteBuffer.wrap(p.data, nul + 3, 4).order(ByteOrder.LITTLE_ENDIAN).float
    }

    private fun withFakeConsole(initial: Map<String, Float>, body: suspend (UcClient, LinkedBlockingQueue<Packet>) -> Unit) = runBlocking {
        val server = ServerSocket(0)
        val received = LinkedBlockingQueue<Packet>()
        val serverJob = launch(Dispatchers.IO) {
            server.accept().use { s ->
                val frames = FrameReader(); val buf = ByteArray(4096)
                while (isActive) {
                    val n = s.getInputStream().read(buf); if (n < 0) break
                    frames.feed(buf, n) { p -> received.add(p) }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val client = UcClient("127.0.0.1", server.localPort, scope)
        client.start()
        try { delay(200); body(client, received) } finally { client.stop(); scope.cancel(); server.close(); serverJob.cancel() }
    }

    private fun drainLevels(q: LinkedBlockingQueue<Packet>, ms: Long): List<Pair<String, Float>> {
        val out = mutableListOf<Pair<String, Float>>()
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) q.poll(50, TimeUnit.MILLISECONDS)?.let { p -> levelOf(p)?.let(out::add) }
        return out
    }

    @Test fun setLevelSendsFloatPacket() = withFakeConsole(emptyMap()) { client, q ->
        client.setLevel("line/ch3", 0.75f, 0)
        val sent = drainLevels(q, 800)
        assertEquals(listOf("line/ch3/volume" to 0.75f), sent)
        assertEquals(0.75f, client.state.value.faderOf("line/ch3"))
    }

    @Test fun fadeSendsRisingStepsEndingExactlyOnTarget() = withFakeConsole(emptyMap()) { client, q ->
        client.setLevel("line/ch3", 0.2f, 0); drainLevels(q, 300)
        client.setLevel("line/ch3", 0.8f, 400)
        val sent = drainLevels(q, 1500).map { it.second }
        assertTrue(sent.size in 5..15, "steps=${sent.size}")
        assertEquals(0.8f, sent.last())
        assertEquals(sent.sorted(), sent) // monotonic rise
    }

    @Test fun newFadeReplacesRunningFade() = withFakeConsole(emptyMap()) { client, q ->
        client.setLevel("line/ch3", 0.0f, 0); drainLevels(q, 300)
        client.setLevel("line/ch3", 1.0f, 2000)
        delay(250)
        client.setLevel("line/ch3", 0.5f, 0) // jump; the old fade must stop
        val sent = drainLevels(q, 800).map { it.second }
        assertEquals(0.5f, sent.last()); assertEquals(0.5f, client.state.value.faderOf("line/ch3"))
    }

    @Test fun stepNeedsKnownPositionThenMovesRelative() = withFakeConsole(emptyMap()) { client, q ->
        client.stepLevel("main/ch1", 1f) // unknown position: nothing sent
        assertTrue(drainLevels(q, 300).isEmpty())
        client.setLevel("main/ch1", FaderScale.positionAt(0.0), 0); drainLevels(q, 300)
        client.stepLevel("main/ch1", -3f); client.stepLevel("main/ch1", -3f) // repeated taps accumulate even before the echo
        val sent = drainLevels(q, 500).map { it.second }
        assertEquals(2, sent.size)
        assertEquals(-6.0, FaderScale.dbAt(sent.last()), 0.1)
    }
}

class DeckExtrasTest {
    @Test fun formatIsInverseOfParse() {
        assertEquals("1-3,5,7,8", ChannelSpec.format(listOf(8, 1, 2, 3, 5, 7)))
        assertEquals("1,2", ChannelSpec.format(listOf(1, 2))) // runs of two stay as a list
        assertEquals("", ChannelSpec.format(emptyList()))
        for (set in listOf(listOf(1), listOf(1, 2, 3, 4, 5, 7), listOf(2, 4, 6, 8), (1..32).toList(), listOf(5, 15, 20, 21, 22, 23, 24, 25)))
            assertEquals(set, ChannelSpec.parse(ChannelSpec.format(set)))
    }

    @Test fun duplicateGoesRightAfterTheOriginal() {
        val a = DeckButton("a", "A"); val b = DeckButton("b", "B", span = 2); val c = DeckButton("c", "C")
        val deck = Deck("d", "D", 4, listOf(a, b, c)).duplicated(b, "b2", "B (Kopie)")
        assertEquals(listOf("a", "b", "b2", "c"), deck.buttons.map { it.id })
        assertEquals("B (Kopie)", deck.buttons[2].label); assertEquals(2, deck.buttons[2].span)
    }

    @Test fun pageAndFaderActions() {
        val cmds = ButtonLogic.plan(listOf(PageAction("p2"), FaderAction(ChannelType.MAIN, 1)), MixerState())
        assertEquals(listOf<Command>(Command.GoToPage("p2")), cmds) // fader tiles send nothing on tap
        assertEquals(ButtonStatus.NEUTRAL, ButtonLogic.status(DeckButton("f", "F", actions = listOf(FaderAction(ChannelType.MAIN, 1))), MixerState()))
        val repo = DeckRepository(kotlin.io.path.createTempDirectory().toFile().resolve("d.json"))
        val cfg = DeckConfig(decks = listOf(Deck("d", "D", 4, listOf(DeckButton("x", "X", actions = listOf(PageAction("p2"), FaderAction(ChannelType.LINE, 3)))))))
        assertEquals(cfg, repo.decode(repo.encode(cfg)))
    }
}

class WaitActionTest {
    @Test fun planKeepsOrderAndClampsWait() {
        val cmds = ButtonLogic.plan(listOf(
            app.stagedeck.core.deck.LevelAction(app.stagedeck.core.deck.ChannelType.LINE, 1, 0.1f, 3000),
            app.stagedeck.core.deck.WaitAction(3000),
            app.stagedeck.core.deck.WaitAction(999_999),
            app.stagedeck.core.deck.MuteAction(listOf(app.stagedeck.core.deck.ChannelSet(app.stagedeck.core.deck.ChannelType.LINE, "1")), app.stagedeck.core.deck.MuteMode.MUTE),
        ), app.stagedeck.core.ucnet.MixerState())
        assertEquals(listOf("SetLevel", "Wait", "Wait", "SetMute"), cmds.map { it::class.simpleName })
        assertEquals(60_000, (cmds[2] as Command.Wait).ms)
    }

    @Test fun waitSurvivesSaveAndLoad() {
        val cfg = app.stagedeck.core.deck.DeckConfig(decks = listOf(app.stagedeck.core.deck.Deck("d", "D", 4, listOf(app.stagedeck.core.deck.DeckButton("b", "B", actions = listOf(app.stagedeck.core.deck.WaitAction(2000)))))))
        val repo = app.stagedeck.core.deck.DeckRepository(java.io.File.createTempFile("deck", ".json"))
        assertEquals(cfg, repo.decode(repo.encode(cfg)))
    }
}
