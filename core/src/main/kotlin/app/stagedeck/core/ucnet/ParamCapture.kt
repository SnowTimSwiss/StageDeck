package app.stagedeck.core.ucnet

/**
 * Diagnostics: keeps the console's last full parameter tree (still compressed, so it costs
 * almost nothing) and, while [recording], the latest parameter changes. Used to find the real
 * parameter names for EQ/FX/aux sends on a given console. Never touches the normal state flow.
 */
class ParamCapture {
    @Volatile var recording = false
    @Volatile private var sync: ByteArray? = null
    @Volatile private var syncSkip = 0
    private val live = ArrayDeque<String>()

    fun onSync(data: ByteArray, skip: Int) { sync = data; syncSkip = skip }

    fun onChange(key: String, value: String) {
        if (!recording) return
        synchronized(live) { if (live.size >= MAX_LIVE) live.removeFirst(); live.addLast("$key = $value") }
    }

    fun clear() = synchronized(live) { live.clear() }
    fun liveLines(): List<String> = synchronized(live) { live.toList() }

    /** Every `path = value` of the last console sync, sorted. Empty when nothing was received yet. */
    fun dumpLines(): List<String> {
        val raw = sync ?: return emptyList()
        val root = runCatching { UbJson.decode(UbJson.inflate(raw, syncSkip)) as? Map<*, *> }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>()
        fun walk(node: Map<*, *>, path: String) {
            (node["values"] as? Map<*, *>)?.forEach { (k, v) -> out += "${if (path.isEmpty()) k else "$path/$k"} = $v" }
            (node["children"] as? Map<*, *>)?.forEach { (k, c) -> if (c is Map<*, *>) walk(c, if (path.isEmpty()) "$k" else "$path/$k") }
        }
        walk(root, "")
        out.sort()
        return out
    }

    private companion object { const val MAX_LIVE = 3000 }
}
