package app.stagedeck.core

import app.stagedeck.core.ucnet.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*

class CaptureTest {
    private fun pv(key: String, v: Float): Packet {
        val b = ByteBuffer.allocate(key.length + 1 + 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put(key.toByteArray()).put(0).put(0).put(0).putFloat(v)
        return Packet("PV", b.array())
    }

    @Test fun recordsChangesOnlyWhileRecording() {
        val cap = ParamCapture(); val r = StateReducer(cap)
        r.apply(MixerState(), pv("line/ch1/eq/eqgain1", 0.5f))
        assertTrue(cap.liveLines().isEmpty())
        cap.recording = true
        r.apply(MixerState(), pv("line/ch1/eq/eqgain1", 0.5f))
        assertEquals(listOf("line/ch1/eq/eqgain1 = 0.5"), cap.liveLines())
    }

    @Test fun ringBufferIsBounded() {
        val cap = ParamCapture().also { it.recording = true }
        repeat(5000) { cap.onChange("k$it", "1") }
        assertEquals(3000, cap.liveLines().size)
        assertEquals("k2000 = 1", cap.liveLines().first())
    }
}
