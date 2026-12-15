package com.orbssexp.phonecam.protocol

/** Wire framing: u32 BE length (type + payload) | u8 type | payload. */
object Frames {
    const val TYPE_CONTROL = 1
    const val TYPE_VIDEO = 3
    const val MAX_FRAME = 8 * 1024 * 1024

    class Frame(val type: Int, val payload: ByteArray)

    fun encode(type: Int, payload: ByteArray): ByteArray {
        val len = payload.size + 1
        val out = ByteArray(4 + len)
        out[0] = (len ushr 24).toByte()
        out[1] = (len ushr 16).toByte()
        out[2] = (len ushr 8).toByte()
        out[3] = len.toByte()
        out[4] = type.toByte()
        payload.copyInto(out, 5)
        return out
    }

    /** u64 BE pts_us | u8 flags (bit0 = keyframe) | u8 rot | Annex-B. */
    fun videoPayload(ptsUs: Long, keyframe: Boolean, rot: Int, annexB: ByteArray): ByteArray {
        val out = ByteArray(10 + annexB.size)
        for (i in 0 until 8) out[i] = (ptsUs ushr (56 - 8 * i)).toByte()
        out[8] = if (keyframe) 1 else 0
        out[9] = rot.toByte()
        annexB.copyInto(out, 10)
        return out
    }

    class Decoder {
        private var buf = ByteArray(4096)
        private var start = 0
        private var end = 0

        fun feed(bytes: ByteArray, len: Int) {
            if (len <= 0) return
            if (end + len > buf.size) {
                val pending = end - start
                if (pending + len > buf.size) {
                    buf = buf.copyOf(maxOf(buf.size * 2, pending + len))
                }
                buf.copyInto(buf, 0, start, end)
                start = 0
                end = pending
            }
            bytes.copyInto(buf, end, 0, len)
            end += len
        }

        /** Next complete frame, or null when incomplete. Throws [ProtocolError] on length 0 or above [MAX_FRAME]. */
        fun next(): Frame? {
            if (end - start < 4) return null
            val len = ((buf[start].toInt() and 0xff) shl 24) or
                ((buf[start + 1].toInt() and 0xff) shl 16) or
                ((buf[start + 2].toInt() and 0xff) shl 8) or
                (buf[start + 3].toInt() and 0xff)
            if (len <= 0 || len > MAX_FRAME) throw ProtocolError("bad frame length $len")
            if (end - start < 4 + len) return null
            val type = buf[start + 4].toInt() and 0xff
            val payload = buf.copyOfRange(start + 5, start + 4 + len)
            start += 4 + len
            if (start == end) {
                start = 0
                end = 0
            }
            return Frame(type, payload)
        }
    }
}
