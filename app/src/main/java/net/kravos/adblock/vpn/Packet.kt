package net.kravos.adblock.vpn

/** IPv4/IPv6 + UDP framing for DNS packets that arrive on the TUN device. */
class UdpPacket(
    val v6: Boolean,
    val src: ByteArray,
    val dst: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val data: ByteArray,
    val dnsOff: Int,
    val dnsLen: Int,
)

object Packet {
    /** Returns the UDP packet if [b] holds an IPv4/IPv6 UDP datagram, else null. */
    fun parse(b: ByteArray, n: Int): UdpPacket? {
        if (n < 28) return null
        val ver = (b[0].toInt() and 0xFF) shr 4
        if (ver == 4) {
            val ihl = (b[0].toInt() and 0x0F) * 4
            if (b[9].toInt() != 17 || n < ihl + 8) return null
            // fragments are not supported
            val frag = ((b[6].toInt() and 0x1F) shl 8) or (b[7].toInt() and 0xFF)
            if (frag != 0) return null
            val src = b.copyOfRange(12, 16)
            val dst = b.copyOfRange(16, 20)
            val sp = Dns.u16(b, ihl)
            val dp = Dns.u16(b, ihl + 2)
            val ulen = Dns.u16(b, ihl + 4)
            val dlen = minOf(ulen - 8, n - ihl - 8)
            if (dlen <= 0) return null
            return UdpPacket(false, src, dst, sp, dp, b, ihl + 8, dlen)
        }
        if (ver == 6) {
            if (n < 48 || b[6].toInt() != 17) return null
            val src = b.copyOfRange(8, 24)
            val dst = b.copyOfRange(24, 40)
            val sp = Dns.u16(b, 40)
            val dp = Dns.u16(b, 42)
            val ulen = Dns.u16(b, 44)
            val dlen = minOf(ulen - 8, n - 48)
            if (dlen <= 0) return null
            return UdpPacket(true, src, dst, sp, dp, b, 48, dlen)
        }
        return null
    }

    /** Builds the reply datagram (swapped addresses/ports) carrying [payload]. */
    fun reply(p: UdpPacket, payload: ByteArray): ByteArray {
        val ulen = 8 + payload.size
        return if (!p.v6) {
            val total = 20 + ulen
            val o = ByteArray(total)
            o[0] = 0x45
            o[2] = (total shr 8).toByte(); o[3] = total.toByte()
            o[6] = 0x40 // DF
            o[8] = 64
            o[9] = 17
            System.arraycopy(p.dst, 0, o, 12, 4)
            System.arraycopy(p.src, 0, o, 16, 4)
            val ck = checksum(o, 0, 20, 0)
            o[10] = (ck shr 8).toByte(); o[11] = ck.toByte()
            o[20] = (p.dstPort shr 8).toByte(); o[21] = p.dstPort.toByte()
            o[22] = (p.srcPort shr 8).toByte(); o[23] = p.srcPort.toByte()
            o[24] = (ulen shr 8).toByte(); o[25] = ulen.toByte()
            System.arraycopy(payload, 0, o, 28, payload.size)
            o // UDP checksum 0 = not used (allowed for IPv4)
        } else {
            val total = 40 + ulen
            val o = ByteArray(total)
            o[0] = 0x60
            o[4] = (ulen shr 8).toByte(); o[5] = ulen.toByte()
            o[6] = 17
            o[7] = 64
            System.arraycopy(p.dst, 0, o, 8, 16)
            System.arraycopy(p.src, 0, o, 24, 16)
            o[40] = (p.dstPort shr 8).toByte(); o[41] = p.dstPort.toByte()
            o[42] = (p.srcPort shr 8).toByte(); o[43] = p.srcPort.toByte()
            o[44] = (ulen shr 8).toByte(); o[45] = ulen.toByte()
            System.arraycopy(payload, 0, o, 48, payload.size)
            // pseudo header: src(16) dst(16) length(4) zero(3) next(1)
            var sum = 0L
            sum = add(o, 8, 32, sum)
            sum += ulen.toLong()
            sum += 17
            sum = add(o, 40, ulen, sum)
            var ck = fold(sum).inv() and 0xFFFF
            if (ck == 0) ck = 0xFFFF
            o[46] = (ck shr 8).toByte(); o[47] = ck.toByte()
            o
        }
    }

    private fun add(b: ByteArray, off: Int, len: Int, start: Long): Long {
        var s = start
        var i = off
        val end = off + len
        while (i + 1 < end) { s += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF); i += 2 }
        if (i < end) s += (b[i].toInt() and 0xFF) shl 8
        return s
    }

    private fun fold(s0: Long): Int {
        var s = s0
        while (s shr 16 != 0L) s = (s and 0xFFFF) + (s shr 16)
        return s.toInt()
    }

    private fun checksum(b: ByteArray, off: Int, len: Int, init: Long): Int = fold(add(b, off, len, init)).inv() and 0xFFFF
}
