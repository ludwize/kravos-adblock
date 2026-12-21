package net.kravos.adblock.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import net.kravos.adblock.data.Prefs
import okhttp3.Dns as OkDns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class Provider(val id: String, val name: String, val doh: String, val dotHost: String, val ips: List<String>)

object Providers {
    val all = listOf(
        Provider("cloudflare", "Cloudflare 1.1.1.1", "https://cloudflare-dns.com/dns-query", "one.one.one.one", listOf("1.1.1.1", "1.0.0.1")),
        Provider("quad9", "Quad9 (malver filter)", "https://dns.quad9.net/dns-query", "dns.quad9.net", listOf("9.9.9.9", "149.112.112.112")),
        Provider("google", "Google Public DNS", "https://dns.google/dns-query", "dns.google", listOf("8.8.8.8", "8.8.4.4")),
        Provider("adguard", "AdGuard (nefiltrirani)", "https://unfiltered.adguard-dns.com/dns-query", "unfiltered.adguard-dns.com", listOf("94.140.14.140", "94.140.14.141")),
        Provider("mullvad", "Mullvad", "https://dns.mullvad.net/dns-query", "dns.mullvad.net", listOf("194.242.2.2")),
    )
    fun find(id: String) = all.firstOrNull { it.id == id }
}

/** Tracks the real (non-VPN) network: is it mobile data, and which DNS servers does it use. */
class NetTracker(ctx: Context) {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val caps = ConcurrentHashMap<Network, NetworkCapabilities>()
    private val dnsByNet = ConcurrentHashMap<Network, List<InetAddress>>()

    @Volatile var isMobile = false
    @Volatile var systemDns: List<InetAddress> = emptyList()

    private val cb = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { caps[n] = c; recompute() }
        override fun onLinkPropertiesChanged(n: Network, lp: android.net.LinkProperties) { dnsByNet[n] = lp.dnsServers; recompute() }
        override fun onLost(n: Network) { caps.remove(n); dnsByNet.remove(n); recompute() }
    }

    fun start() {
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(),
                cb,
            )
        }
    }

    fun stop() { runCatching { cm.unregisterNetworkCallback(cb) } }

    private fun score(c: NetworkCapabilities): Int {
        var s = 0
        if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) s += 4
        if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) s += 2
        return s
    }

    private fun recompute() {
        val best = caps.entries.maxByOrNull { score(it.value) } ?: return
        isMobile = best.value.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !best.value.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !best.value.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        systemDns = dnsByNet[best.key].orEmpty().filter { !it.isAnyLocalAddress }
    }
}

/** Sends DNS queries to the chosen upstream (DoH / DoT / plain UDP) and caches answers. */
class Resolver(private val prefs: Prefs, private val nets: NetTracker) {
    private val bootstrap: Map<String, List<InetAddress>> =
        Providers.all.flatMap { p ->
            val ips = p.ips.map { InetAddress.getByName(it) }
            listOf(java.net.URI(p.doh).host to ips, p.dotHost to ips)
        }.toMap()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(2, 3, TimeUnit.MINUTES))
        .dns(object : OkDns {
            override fun lookup(hostname: String): List<InetAddress> = bootstrap[hostname] ?: OkDns.SYSTEM.lookup(hostname)
        })
        .build()

    // --- cache (LRU, TTL based) ---
    private class Cached(val data: ByteArray, val expires: Long)
    private val cache = object : LinkedHashMap<String, Cached>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 3000
    }

    fun cached(key: String, id0: Int, id1: Int): ByteArray? {
        val c = synchronized(cache) { cache[key] } ?: return null
        if (System.currentTimeMillis() > c.expires) { synchronized(cache) { cache.remove(key) }; return null }
        val r = c.data.copyOf()
        r[0] = id0.toByte(); r[1] = id1.toByte()
        return r
    }

    fun store(key: String, resp: ByteArray) {
        if (Dns.rcode(resp) == 2) return // SERVFAIL: never cache
        val ttl = Dns.minTtl(resp, 60).coerceIn(30, 3600)
        synchronized(cache) { cache[key] = Cached(resp, System.currentTimeMillis() + ttl * 1000L) }
    }

    fun clearCache() = synchronized(cache) { cache.clear() }

    // --- resolution ---
    /** [wire] is the query in DNS wire format. Returns the response, or null if every upstream failed. */
    fun resolve(wire: ByteArray): ByteArray? {
        val primary = runCatching { viaPrimary(wire) }.getOrNull()
        if (primary != null) return primary
        if (prefs.fallbackUdp.value) return runCatching { viaUdp(wire, fallbackServers()) }.getOrNull()
        return null
    }

    private fun fallbackServers(): List<InetAddress> {
        val p = Providers.find(prefs.upstream.value) ?: Providers.all[0]
        return p.ips.map { InetAddress.getByName(it) }
    }

    private fun viaPrimary(wire: ByteArray): ByteArray? {
        val proto = prefs.protocol.value
        val custom = prefs.customUpstream.value.trim()
        if (prefs.upstream.value == "system") return viaUdp(wire, nets.systemDns.ifEmpty { fallbackServers() })
        if (prefs.upstream.value == "custom" && custom.isNotEmpty()) {
            return when {
                custom.startsWith("https://") -> doh(custom, wire)
                custom.startsWith("tls://") -> dot(custom.removePrefix("tls://"), emptyList(), wire)
                else -> viaUdp(wire, listOf(InetAddress.getByName(custom)))
            }
        }
        val p = Providers.find(prefs.upstream.value) ?: Providers.all[0]
        return when (proto) {
            "dot" -> dot(p.dotHost, bootstrap[p.dotHost].orEmpty(), wire)
            "udp" -> viaUdp(wire, p.ips.map { InetAddress.getByName(it) })
            else -> doh(p.doh, wire)
        }
    }

    private fun doh(url: String, wire: ByteArray): ByteArray? {
        val req = Request.Builder().url(url)
            .header("Accept", "application/dns-message")
            .post(wire.toRequestBody("application/dns-message".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val b = r.body?.bytes() ?: return null
            return if (b.size >= 12) b else null
        }
    }

    private fun viaUdp(wire: ByteArray, servers: List<InetAddress>): ByteArray? {
        for (s in servers.take(2)) {
            try {
                DatagramSocket().use { sock ->
                    sock.soTimeout = 2500
                    sock.connect(InetSocketAddress(s, 53))
                    sock.send(DatagramPacket(wire, wire.size))
                    val buf = ByteArray(4096)
                    val rp = DatagramPacket(buf, buf.size)
                    sock.receive(rp)
                    return buf.copyOf(rp.length)
                }
            } catch (_: Exception) { }
        }
        return null
    }

    // --- DNS over TLS (one persistent connection) ---
    private var dotSock: SSLSocket? = null
    private var dotHostCur: String? = null
    private val dotLock = Any()

    private fun dot(spec: String, ips: List<InetAddress>, wire: ByteArray): ByteArray? = synchronized(dotLock) {
        val host = spec.substringBefore(':')
        val port = spec.substringAfter(':', "853").toIntOrNull() ?: 853
        repeat(2) {
            try {
                var s = dotSock
                if (s == null || s.isClosed || dotHostCur != host) {
                    runCatching { s?.close() }
                    val addr = ips.firstOrNull() ?: InetAddress.getByName(host)
                    val raw = Socket()
                    raw.connect(InetSocketAddress(addr, port), 4000)
                    s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
                    s.soTimeout = 5000
                    s.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) { s.close(); return null }
                    dotSock = s
                    dotHostCur = host
                }
                val o = DataOutputStream(s.outputStream)
                o.writeShort(wire.size); o.write(wire); o.flush()
                val i = DataInputStream(s.inputStream)
                val n = i.readUnsignedShort()
                val b = ByteArray(n)
                i.readFully(b)
                return b
            } catch (_: Exception) {
                runCatching { dotSock?.close() }
                dotSock = null
            }
        }
        null
    }
}
