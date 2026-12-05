package app.stagedeck.core.ucnet

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.Inflater

/**
 * Minimal UBJSON decoder (only what the console's "Synchronize" payload uses).
 * Objects become [Map], arrays [List], numbers [Long]/[Double], strings [String].
 */
object UbJson {
    fun decode(bytes: ByteArray): Any? {
        val r = Reader(bytes)
        return r.readValue()
    }

    fun inflate(data: ByteArray, offset: Int = 0): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data, offset, data.size - offset)
            val out = ByteArrayOutputStream(data.size * 6)
            val tmp = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(tmp)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(tmp, 0, n)
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private class Reader(val b: ByteArray) {
        var i = 0
        private val bb = ByteBuffer.wrap(b) // big endian by default

        fun readValue(): Any? = readValue(b[i++].toInt())

        private fun readValue(type: Int): Any? = when (type.toChar()) {
            '{' -> readObject()
            '[' -> readArray()
            'S' -> readString()
            'i' -> b[i++].toLong()
            'U' -> (b[i++].toInt() and 0xFF).toLong()
            'I' -> bb.getShort(i).also { i += 2 }.toLong()
            'l' -> bb.getInt(i).also { i += 4 }.toLong()
            'L' -> bb.getLong(i).also { i += 8 }
            'd' -> bb.getFloat(i).also { i += 4 }.toDouble()
            'D' -> bb.getDouble(i).also { i += 8 }
            'T' -> true
            'F' -> false
            'Z', 'N' -> null
            else -> error("Unknown UBJSON type 0x${type.toString(16)} at $i")
        }

        private fun readLength(): Int = when (val t = b[i++].toInt().toChar()) {
            'i' -> b[i++].toInt()
            'U' -> b[i++].toInt() and 0xFF
            'I' -> bb.getShort(i).also { i += 2 }.toInt()
            'l' -> bb.getInt(i).also { i += 4 }
            else -> error("Unexpected length type '$t' at $i")
        }

        private fun readString(): String {
            val len = readLength()
            val s = String(b, i, len, Charsets.UTF_8)
            i += len
            return s
        }

        private fun readObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            while (true) {
                if (b[i].toInt().toChar() == '}') { i++; return map }
                val key = readString()
                map[key] = readValue()
            }
        }

        private fun readArray(): List<Any?> {
            val list = ArrayList<Any?>()
            while (true) {
                if (b[i].toInt().toChar() == ']') { i++; return list }
                list.add(readValue())
            }
        }
    }
}
