package net.kravos.adblock.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Arrays

/** Growable long buffer; sorted+unique on finish. */
class LongBuf {
    private var a = LongArray(4096)
    private var n = 0
    fun add(v: Long) {
        if (n == a.size) a = a.copyOf(n * 2)
        a[n++] = v
    }
    fun finish(): LongArray {
        if (n == 0) return LongArray(0)
        Arrays.sort(a, 0, n)
        var w = 1
        for (i in 1 until n) if (a[i] != a[w - 1]) a[w++] = a[i]
        return a.copyOf(w)
    }
}

class ListData(val block: LongArray, val allow: LongArray)

object Hash {
    fun of(s: String, from: Int = 0, to: Int = s.length): Long {
        var h = -3750763034362895579L // FNV-1a 64 offset basis
        for (i in from until to) {
            h = h xor s[i].code.toLong()
            h *= 1099511628211L
        }
        return h
    }
}

object Parser {
    private val SKIP = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost", "ip6-loopback", "ip6-localnet", "ip6-mcastprefix", "ip6-allnodes", "ip6-allrouters", "ip6-allhosts", "0.0.0.0")
    private val BLOCK_IPS = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "0", "::0", "0:0:0:0:0:0:0:0")

    private fun validDomain(d: String): Boolean {
        if (d.length < 3 || d.length > 253 || !d.contains('.')) return false
        if (d in SKIP) return false
        for (c in d) {
            if (!(c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '-' || c == '_')) return false
        }
        return !d.startsWith(".") && !d.endsWith(".")
    }

    /** Parses a blocklist (hosts, domain list or AdGuard/ABP `||domain^` format). */
    fun parse(r: BufferedReader): ListData {
        val block = LongBuf()
        val allow = LongBuf()
        while (true) {
            val line = r.readLine() ?: break
            parseLine(line, block, allow)
        }
        return ListData(block.finish(), allow.finish())
    }

    fun parseLine(raw: String, block: LongBuf, allow: LongBuf) {
        var l = raw.trim()
        if (l.isEmpty()) return
        val c0 = l[0]
        if (c0 == '#' || c0 == '!' || c0 == '[') return
        val hash = l.indexOf(" #")
        if (hash > 0) l = l.substring(0, hash).trim()
        if (l.startsWith("@@||")) {
            adblockDomain(l.substring(4))?.let { allow.add(Hash.of(it)) }
            return
        }
        if (l.startsWith("||")) {
            adblockDomain(l.substring(2))?.let { block.add(Hash.of(it)) }
            return
        }
        if (l.startsWith("@@")) {
            val d = l.substring(2).lowercase()
            if (validDomain(d)) allow.add(Hash.of(d))
            return
        }
        val sp = l.indexOfFirst { it == ' ' || it == '\t' }
        if (sp > 0) {
            val ip = l.substring(0, sp)
            if (ip !in BLOCK_IPS) return
            val d = l.substring(sp).trim().substringBefore(' ').substringBefore('\t').lowercase()
            if (validDomain(d)) block.add(Hash.of(d))
            return
        }
        val d = l.lowercase()
        if (validDomain(d)) block.add(Hash.of(d))
    }

    /** `example.com^`, `example.com^$important`; anything with paths, wildcards or other options is skipped. */
    private fun adblockDomain(s: String): String? {
        var end = s.length
        for (i in s.indices) {
            val c = s[i]
            if (c == '^' || c == '$' || c == '/' || c == '*' || c == '|' || c == ':') { end = i; break }
        }
        val d = s.substring(0, end).lowercase()
        if (!validDomain(d)) return null
        val rest = s.substring(end)
        if (rest.isEmpty() || rest == "^" || rest == "^|") return d
        if (rest.startsWith("^$")) {
            val opts = rest.substring(2).split(',')
            if (opts.all { it == "important" || it == "all" }) return d
        }
        return null
    }
}

enum class Verdict { ALLOW, BLOCK, REWRITE }
class Match(val verdict: Verdict, val source: String, val addr: ByteArray? = null)

/** Persists parsed lists as sorted hash arrays and does the actual domain matching (binary search, ~8 bytes/domain). */
object Filter {
    private class Entry(val name: String, val block: LongArray, val allow: LongArray)
    private class Snap(
        val lists: List<Entry>,
        val uBlock: HashSet<Long>,
        val uAllow: HashSet<Long>,
        val rewrites: HashMap<Long, ByteArray>,
    )

    @Volatile private var snap = Snap(emptyList(), HashSet(), HashSet(), HashMap())
    val domainCount = MutableStateFlow(0)
    private const val MAGIC = 0x4B534831

    private fun dir(ctx: Context) = File(ctx.filesDir, "lists").apply { mkdirs() }

    fun save(ctx: Context, id: String, d: ListData) {
        val tmp = File(dir(ctx), "$id.tmp")
        DataOutputStream(BufferedOutputStream(tmp.outputStream(), 1 shl 16)).use { o ->
            o.writeInt(MAGIC)
            o.writeInt(d.block.size); for (v in d.block) o.writeLong(v)
            o.writeInt(d.allow.size); for (v in d.allow) o.writeLong(v)
        }
        tmp.renameTo(File(dir(ctx), "$id.bin"))
    }

    fun delete(ctx: Context, id: String) { File(dir(ctx), "$id.bin").delete() }

    private fun load(ctx: Context, id: String): ListData? {
        val f = File(dir(ctx), "$id.bin")
        if (!f.exists()) return null
        return runCatching {
            DataInputStream(BufferedInputStream(f.inputStream(), 1 shl 16)).use { i ->
                if (i.readInt() != MAGIC) return null
                val b = LongArray(i.readInt()); for (k in b.indices) b[k] = i.readLong()
                val a = LongArray(i.readInt()); for (k in a.indices) a[k] = i.readLong()
                ListData(b, a)
            }
        }.getOrNull()
    }

    fun count(ctx: Context, id: String): Int = load(ctx, id)?.block?.size ?: 0

    fun reload(ctx: Context, prefs: Prefs) {
        val entries = ArrayList<Entry>()
        val enabled = prefs.enabledLists.value
        val names = Catalog.builtin.associate { it.id to it.name } + prefs.customLists.value.associate { it.id to it.name }
        for (id in enabled) {
            val d = load(ctx, id) ?: continue
            entries.add(Entry(names[id] ?: id, d.block, d.allow))
        }
        val bb = LongBuf()
        BuiltinDomains.list.forEach { bb.add(Hash.of(it)) }
        entries.add(Entry("Ugrađena lista", bb.finish(), LongArray(0)))

        val uBlock = HashSet<Long>()
        val uAllow = HashSet<Long>()
        val rewrites = HashMap<Long, ByteArray>()
        for (raw in prefs.userRules.value.lineSequence()) parseUser(raw, uBlock, uAllow, rewrites)
        snap = Snap(entries, uBlock, uAllow, rewrites)
        domainCount.value = entries.sumOf { it.block.size }
    }

    private fun parseUser(raw: String, ub: HashSet<Long>, ua: HashSet<Long>, rw: HashMap<Long, ByteArray>) {
        val l = raw.trim()
        if (l.isEmpty() || l[0] == '#' || l[0] == '!') return
        val parts = l.split(Regex("\\s+"))
        if (parts.size >= 2 && !l.startsWith("@@") && !l.startsWith("||")) {
            val ip = parts[0]
            val dom = parts[1].lowercase()
            if (ip in setOf("0.0.0.0", "127.0.0.1", "::", "::1")) { ub.add(Hash.of(dom)); return }
            val bytes = parseIp(ip) ?: return
            rw[Hash.of(dom)] = bytes
            return
        }
        // plain domains (also without a dot, e.g. "ads") are accepted in the user list
        val d = l.removePrefix("@@").removePrefix("||").substringBefore('^').substringBefore('$').lowercase()
        if (d.isEmpty() || d.any { it == '/' || it == '*' || it == ' ' }) return
        if (l.startsWith("@@")) ua.add(Hash.of(d)) else ub.add(Hash.of(d))
    }

    private fun parseIp(s: String): ByteArray? = runCatching {
        if (!s.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' }) return null
        java.net.InetAddress.getByName(s).address
    }.getOrNull()

    fun match(domain: String): Match? {
        val s = snap
        val hs = suffixes(domain)
        if (s.uAllow.isNotEmpty()) for (h in hs) if (s.uAllow.contains(h)) return Match(Verdict.ALLOW, "Moja pravila")
        if (s.uBlock.isNotEmpty()) for (h in hs) if (s.uBlock.contains(h)) return Match(Verdict.BLOCK, "Moja pravila")
        if (s.rewrites.isNotEmpty()) for (h in hs) s.rewrites[h]?.let { return Match(Verdict.REWRITE, "Moja pravila", it) }
        for (e in s.lists) if (e.allow.isNotEmpty()) for (h in hs) if (Arrays.binarySearch(e.allow, h) >= 0) return Match(Verdict.ALLOW, e.name)
        for (e in s.lists) for (h in hs) if (Arrays.binarySearch(e.block, h) >= 0) return Match(Verdict.BLOCK, e.name)
        return null
    }

    /** Hashes of the domain and all its parent domains (without the bare TLD). */
    private fun suffixes(d: String): LongArray {
        val out = LongArray(16)
        var n = 0
        var start = 0
        while (n < out.size) {
            out[n++] = Hash.of(d, start, d.length)
            val dot = d.indexOf('.', start)
            if (dot < 0) break
            val next = dot + 1
            if (d.indexOf('.', next) < 0) break
            start = next
        }
        return out.copyOf(n)
    }

    // ---- list metadata (counts, update time, validators) ----
    private fun metaFile(ctx: Context) = File(ctx.filesDir, "lists_meta.json")

    @Synchronized fun readMeta(ctx: Context): JSONObject =
        runCatching { JSONObject(metaFile(ctx).readText()) }.getOrDefault(JSONObject())

    @Synchronized fun writeMeta(ctx: Context, id: String, count: Int, etag: String?, lastModified: String?) {
        val m = readMeta(ctx)
        m.put(id, JSONObject().put("count", count).put("ts", System.currentTimeMillis()).put("etag", etag ?: "").put("lm", lastModified ?: ""))
        metaFile(ctx).writeText(m.toString())
    }
}
