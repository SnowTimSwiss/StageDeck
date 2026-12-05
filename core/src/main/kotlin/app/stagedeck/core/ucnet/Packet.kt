package app.stagedeck.core.ucnet

/**
 * UCNET wire format (reverse-engineered by the community, see README):
 *
 *   55 43 00 01 | len (u16 LE) | code (2 ASCII) | 68 00 65 00 | data...
 *
 * `len` covers everything after the length field (code + 4 id bytes + data).
 */
object Ucnet {
    const val TCP_PORT = 53000
    const val DISCOVERY_PORT = 47809

    val HEADER = byteArrayOf(0x55, 0x43, 0x00, 0x01)
    private val CONN_ID = byteArrayOf(0x68, 0x00, 0x65, 0x00)
    const val HEADER_SIZE = 6 // magic + length
    const val PREFIX_SIZE = 12 // magic + length + code + conn id

    fun encode(code: String, data: ByteArray = ByteArray(0)): ByteArray {
        require(code.length == 2) { "Message code must be 2 chars" }
        val len = 2 + CONN_ID.size + data.size
        require(len <= 0xFFFF) { "Packet too large" }
        val out = ByteArray(HEADER_SIZE + len)
        HEADER.copyInto(out, 0)
        out[4] = (len and 0xFF).toByte()
        out[5] = (len shr 8).toByte()
        out[6] = code[0].code.toByte()
        out[7] = code[1].code.toByte()
        CONN_ID.copyInto(out, 8)
        data.copyInto(out, PREFIX_SIZE)
        return out
    }
}

/** A decoded packet: 2-letter [code] and the [data] following the 12 byte prefix. */
class Packet(val code: String, val data: ByteArray) {
    override fun toString() = "Packet($code, ${data.size}B)"
}

/**
 * Reassembles packets from an arbitrary TCP byte stream. Resynchronises on the magic
 * header instead of failing when garbage shows up.
 */
class FrameReader {
    private var buf = ByteArray(8192)
    private var size = 0

    fun feed(bytes: ByteArray, length: Int = bytes.size, onPacket: (Packet) -> Unit) {
        if (size + length > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + length))
        bytes.copyInto(buf, size, 0, length)
        size += length

        var pos = 0
        while (size - pos >= Ucnet.HEADER_SIZE) {
            if (!matchesHeader(pos)) {
                pos++
                continue
            }
            val len = (buf[pos + 4].toInt() and 0xFF) or ((buf[pos + 5].toInt() and 0xFF) shl 8)
            if (len < 6) { // cannot even hold code + conn id -> bogus, skip one byte
                pos++
                continue
            }
            val total = Ucnet.HEADER_SIZE + len
            if (size - pos < total) break // wait for more bytes
            val code = String(charArrayOf((buf[pos + 6].toInt() and 0xFF).toChar(), (buf[pos + 7].toInt() and 0xFF).toChar()))
            onPacket(Packet(code, buf.copyOfRange(pos + Ucnet.PREFIX_SIZE, pos + total)))
            pos += total
        }
        if (pos > 0) {
            buf.copyInto(buf, 0, pos, size)
            size -= pos
        }
    }

    private fun matchesHeader(p: Int): Boolean {
        val h = Ucnet.HEADER
        return buf[p] == h[0] && buf[p + 1] == h[1] && buf[p + 2] == h[2] && buf[p + 3] == h[3]
    }
}
