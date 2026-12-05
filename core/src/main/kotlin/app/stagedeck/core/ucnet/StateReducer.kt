package app.stagedeck.core.ucnet

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns incoming packets into [MixerState] updates. Only the handful of values StageDeck
 * needs are kept (mute, name, fader, channel counts, loaded project/scene) so that a full
 * console sync stays cheap on a tablet.
 */
class StateReducer {
    private var chunks = java.io.ByteArrayOutputStream()

    /** Returns the new state, or the same instance when the packet changed nothing. */
    fun apply(state: MixerState, p: Packet): MixerState = try {
        when (p.code) {
            "PV" -> onParamValue(state, p.data)
            "PS" -> onParamString(state, p.data)
            "MS" -> onFaders(state, p.data)
            "ZB" -> onSync(state, p.data, skip = 4)
            "CK" -> onChunk(state, p.data)
            else -> state
        }
    } catch (e: RuntimeException) {
        state // a malformed/unknown packet must never take the connection down
    }

    fun reset() {
        chunks = java.io.ByteArrayOutputStream()
    }

    // ---- PV: key\0 xx xx <float32 LE> ------------------------------------------------------
    private fun onParamValue(state: MixerState, d: ByteArray): MixerState {
        val nul = d.indexOf(0)
        if (nul <= 0 || d.size < nul + 3 + 4) return state
        val key = String(d, 0, nul, Charsets.US_ASCII)
        val value = ByteBuffer.wrap(d, nul + 3, 4).order(ByteOrder.LITTLE_ENDIAN).float
        return when {
            !TRACKED_PV.matches(key) -> state
            key.endsWith("/mute") -> {
                val muted = value != 0f
                if (state.mutes[key] == muted) state else state.copy(mutes = state.mutes + (key to muted))
            }
            else -> state.copy(faders = state.faders + (key to value))
        }
    }

    // ---- PS: key\0 xx xx <string>\0 --------------------------------------------------------
    private fun onParamString(state: MixerState, d: ByteArray): MixerState {
        val nul = d.indexOf(0)
        if (nul <= 0 || d.size < nul + 3) return state
        val key = String(d, 0, nul, Charsets.US_ASCII)
        val end = if (d.last() == 0.toByte()) d.size - 1 else d.size
        val value = String(d, nul + 3, maxOf(0, end - (nul + 3)), Charsets.UTF_8)
        return when {
            key.endsWith("/username") -> state.copy(names = state.names + (key to value))
            key == LOADED_PROJECT -> state.copy(project = value.substringAfterLast('/').ifEmpty { null })
            key == LOADED_SCENE -> state.copy(scene = value.substringAfterLast('/').ifEmpty { null })
            else -> state
        }
    }

    // ---- MS: 'fdrs' .. fader positions as u16 -----------------------------------------------
    private fun onFaders(state: MixerState, d: ByteArray): MixerState {
        if (d.size < 9 || String(d, 0, 4, Charsets.US_ASCII) != "fdrs") return state
        val bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        val n = bb.getShort(6).toInt() and 0xFFFF
        val groupsAt = 8 + n * 2
        if (d.size <= groupsAt) return state
        val groups = d[groupsAt].toInt() and 0xFF
        val out = HashMap(state.faders)
        for (g in 0 until groups) {
            val at = groupsAt + 1 + g * 6
            if (at + 6 > d.size) break
            val type = MS_TYPES[bb.getShort(at).toInt() and 0xFFFF] ?: continue
            val offset = bb.getShort(at + 2).toInt() and 0xFFFF
            val count = bb.getShort(at + 4).toInt() and 0xFFFF
            for (c in 0 until count) {
                val idx = offset + c
                if (idx >= n) break
                out["$type/ch${c + 1}/volume"] = (bb.getShort(8 + idx * 2).toInt() and 0xFFFF) / 65535f
            }
        }
        return state.copy(faders = out)
    }

    // ---- ZB / CK: zlib-compressed UBJSON "Synchronize" tree ---------------------------------
    private fun onChunk(state: MixerState, d: ByteArray): MixerState {
        if (d.size < 16) return state
        val bb = ByteBuffer.wrap(d, 4, 12).order(ByteOrder.LITTLE_ENDIAN)
        val offset = bb.getInt(4).toLong() and 0xFFFFFFFFL
        val total = bb.getInt(8).toLong() and 0xFFFFFFFFL
        val size = bb.getInt(12).toLong() and 0xFFFFFFFFL
        if (offset == 0L) chunks.reset()
        chunks.write(d, 16, d.size - 16)
        if (offset + size < total) return state
        val full = chunks.toByteArray()
        chunks.reset()
        return onSync(state, full, skip = 0)
    }

    private fun onSync(state: MixerState, d: ByteArray, skip: Int): MixerState {
        val root = UbJson.decode(UbJson.inflate(d, skip)) as? Map<*, *> ?: return state
        if (root["id"] != "Synchronize") return state

        val mutes = HashMap<String, Boolean>()
        val names = HashMap<String, String>()
        val faders = HashMap<String, Float>()
        var project: String? = state.project
        var scene: String? = state.scene

        fun walk(node: Map<*, *>, path: String) {
            (node["values"] as? Map<*, *>)?.forEach { (k, v) ->
                val key = if (path.isEmpty()) k as String else "$path/$k"
                when {
                    !TRACKED_PV.matches(key) && !key.endsWith("/username") && !key.startsWith("presets/loaded_") -> {}
                    key.endsWith("/mute") -> (v as? Number)?.let { mutes[key] = it.toDouble() != 0.0 }
                    key.endsWith("/volume") -> (v as? Number)?.let { faders[key] = it.toFloat() }
                    key.endsWith("/username") -> (v as? String)?.let { names[key] = it }
                    key == LOADED_PROJECT -> project = (v as? String)?.substringAfterLast('/')?.ifEmpty { null }
                    key == LOADED_SCENE -> scene = (v as? String)?.substringAfterLast('/')?.ifEmpty { null }
                }
            }
            (node["children"] as? Map<*, *>)?.forEach { (k, child) ->
                if (child is Map<*, *>) walk(child, if (path.isEmpty()) k as String else "$path/$k")
            }
        }
        walk(root, "")

        val counts = HashMap<String, Int>()
        (root["children"] as? Map<*, *>)?.forEach { (type, node) ->
            val n = ((node as? Map<*, *>)?.get("children") as? Map<*, *>)?.keys?.count { CH.matches(it as String) } ?: 0
            if (n > 0) counts[type as String] = n
        }
        return MixerState(mutes, names, faders, counts, project, scene)
    }

    companion object {
        const val LOADED_PROJECT = "presets/loaded_project_name"
        const val LOADED_SCENE = "presets/loaded_scene_name"
        private val CH = Regex("ch\\d+")
        private val TRACKED_PV = Regex("^[a-z]+/ch\\d+/(mute|volume)$")
        private val MS_TYPES = mapOf(
            0 to "line", 1 to "return", 2 to "fxreturn", 3 to "talkback",
            4 to "aux", 5 to "fxbus", 6 to "sub", 7 to "main",
        )
    }
}
