package net.kravos.adblock.vpn

/** Minimal DNS wire-format helpers: enough to filter queries and synthesize answers. */
object Dns {
    const val A = 1
    const val AAAA = 28

    class Question(val name: String, val type: Int, val qclass: Int, val end: Int)

    /** Parses the single question of a query starting at [off] (the DNS payload start inside [b]). */
    fun parseQuestion(b: ByteArray, off: Int, len: Int): Question? {
        if (len < 17) return null
        val flags = u16(b, off + 2)
        if (flags and 0x8000 != 0) return null // is a response
        if ((flags shr 11) and 0xF != 0) return null // not a standard query
        if (u16(b, off + 4) != 1) return null
        var p = off + 12
        val end = off + len
        val sb = StringBuilder()
        while (true) {
            if (p >= end) return null
            val l = b[p].toInt() and 0xFF
            if (l == 0) { p++; break }
            if (l and 0xC0 != 0 || p + 1 + l > end) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 0 until l) {
                val c = b[p + 1 + i].toInt().toChar()
                sb.append(if (c in 'A'..'Z') c + 32 else c)
            }
            p += 1 + l
        }
        if (p + 4 > end) return null
        return Question(sb.toString(), u16(b, p), u16(b, p + 2), p + 4)
    }

    fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun header(q: ByteArray, off: Int, rcode: Int, an: Int): ByteArray {
        val h = ByteArray(12)
        h[0] = q[off]; h[1] = q[off + 1]
        val rd = q[off + 2].toInt() and 0x01
        h[2] = (0x80 or rd).toByte()          // QR, RD copied
        h[3] = (0x80 or rcode).toByte()       // RA + rcode
        h[5] = 1                              // QDCOUNT
        h[7] = an.toByte()                    // ANCOUNT
        return h
    }

    /** Answer for a blocked name: 0.0.0.0 / :: for A and AAAA, NODATA for the rest, or NXDOMAIN. */
    fun blocked(q: ByteArray, off: Int, qu: Question, nxdomain: Boolean): ByteArray {
        if (nxdomain) return build(q, off, qu, 3, null)
        return when (qu.type) {
            A -> build(q, off, qu, 0, ByteArray(4))
            AAAA -> build(q, off, qu, 0, ByteArray(16))
            else -> build(q, off, qu, 0, null)
        }
    }

    /** Custom DNS rewrite answer (A or AAAA depending on the address family). */
    fun rewrite(q: ByteArray, off: Int, qu: Question, addr: ByteArray): ByteArray = when {
        qu.type == A && addr.size == 4 -> build(q, off, qu, 0, addr)
        qu.type == AAAA && addr.size == 16 -> build(q, off, qu, 0, addr)
        else -> build(q, off, qu, 0, null)
    }

    fun servfail(q: ByteArray, off: Int, qu: Question?): ByteArray {
        if (qu == null) {
            val h = ByteArray(12)
            h[0] = q[off]; h[1] = q[off + 1]; h[2] = 0x81.toByte(); h[3] = 0x82.toByte()
            return h
        }
        return build(q, off, qu, 2, null)
    }

    private fun build(q: ByteArray, off: Int, qu: Question, rcode: Int, rdata: ByteArray?): ByteArray {
        val qlen = qu.end - (off + 12)
        val alen = if (rdata != null) 12 + rdata.size else 0
        val out = ByteArray(12 + qlen + alen)
        val h = header(q, off, rcode, if (rdata != null) 1 else 0)
        System.arraycopy(h, 0, out, 0, 12)
        System.arraycopy(q, off + 12, out, 12, qlen)
        if (rdata != null) {
            var p = 12 + qlen
            out[p++] = 0xC0.toByte(); out[p++] = 0x0C
            out[p++] = (qu.type shr 8).toByte(); out[p++] = qu.type.toByte()
            out[p++] = 0; out[p++] = 1                       // class IN
            out[p++] = 0; out[p++] = 0; out[p++] = 0; out[p++] = 30 // TTL 30 s
            out[p++] = 0; out[p++] = rdata.size.toByte()
            System.arraycopy(rdata, 0, out, p, rdata.size)
        }
        return out
    }

    /** Smallest TTL among all records of a response (seconds), or [def] if it can't be parsed. */
    fun minTtl(r: ByteArray, def: Int): Int {
        try {
            if (r.size < 12) return def
            val qd = u16(r, 4)
            val total = u16(r, 6) + u16(r, 8) + u16(r, 10)
            var p = 12
            repeat(qd) { p = skipName(r, p) + 4 }
            var min = Int.MAX_VALUE
            repeat(total) {
                p = skipName(r, p)
                if (p + 10 > r.size) return def
                val type = u16(r, p)
                val ttl = ((r[p + 4].toInt() and 0xFF) shl 24) or ((r[p + 5].toInt() and 0xFF) shl 16) or
                    ((r[p + 6].toInt() and 0xFF) shl 8) or (r[p + 7].toInt() and 0xFF)
                val rdl = u16(r, p + 8)
                if (type != 41 && ttl >= 0 && ttl < min) min = ttl // skip EDNS OPT
                p += 10 + rdl
            }
            return if (min == Int.MAX_VALUE) def else min
        } catch (_: Exception) {
            return def
        }
    }

    private fun skipName(r: ByteArray, start: Int): Int {
        var p = start
        while (true) {
            val l = r[p].toInt() and 0xFF
            if (l == 0) return p + 1
            if (l and 0xC0 == 0xC0) return p + 2
            p += 1 + l
        }
    }

    fun rcode(r: ByteArray): Int = if (r.size >= 4) r[3].toInt() and 0x0F else 2
    fun truncated(r: ByteArray): Boolean = r.size >= 3 && (r[2].toInt() and 0x02) != 0
}
