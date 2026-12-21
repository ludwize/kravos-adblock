package net.kravos.adblock.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.TreeMap

data class LogEntry(
    val ts: Long,
    val domain: String,
    val type: Int,
    val blocked: Boolean,
    val pkg: String?,
    val ms: Int,
    val source: String,
)

/** In-memory counters + a small ring buffer; persisted to one JSON file at most once a minute. */
object Stats {
    /** Bumped (throttled) whenever something changed so the UI can refresh. */
    val version = MutableStateFlow(0)

    private val lock = Any()
    private val log = ArrayDeque<LogEntry>()
    private val topBlocked = HashMap<String, Int>()
    private val topAppsBlocked = HashMap<String, Int>()
    private val topAppsTotal = HashMap<String, Int>()
    private val days = TreeMap<String, IntArray>() // yyyy-MM-dd -> [total, blocked]
    private var lastBump = 0L
    private var lastSave = 0L
    private var dirty = false
    private const val MAX_LOG = 600

    @Volatile var sessionTotal = 0L
    @Volatile var sessionBlocked = 0L

    fun record(e: LogEntry, keepLog: Boolean) {
        synchronized(lock) {
            val day = LocalDate.now().toString()
            val c = days.getOrPut(day) { IntArray(2) }
            c[0]++
            sessionTotal++
            if (e.pkg != null) topAppsTotal.merge(e.pkg, 1, Int::plus)
            if (e.blocked) {
                c[1]++
                sessionBlocked++
                topBlocked.merge(e.domain, 1, Int::plus)
                if (e.pkg != null) topAppsBlocked.merge(e.pkg, 1, Int::plus)
                if (topBlocked.size > 3000) prune(topBlocked)
            }
            if (keepLog) {
                log.addFirst(e)
                while (log.size > MAX_LOG) log.removeLast()
            }
            dirty = true
            val now = e.ts
            if (now - lastBump > 700) { lastBump = now; version.value = version.value + 1 }
            while (days.size > 45) days.remove(days.firstKey())
        }
    }

    private fun prune(m: HashMap<String, Int>) {
        val it = m.entries.iterator()
        while (it.hasNext()) if (it.next().value <= 1) it.remove()
    }

    fun today(): IntArray = synchronized(lock) { days[LocalDate.now().toString()]?.copyOf() ?: IntArray(2) }

    fun lastDays(n: Int): List<Pair<LocalDate, IntArray>> = synchronized(lock) {
        val today = LocalDate.now()
        (n - 1 downTo 0).map { off ->
            val d = today.minusDays(off.toLong())
            d to (days[d.toString()]?.copyOf() ?: IntArray(2))
        }
    }

    fun totalBlocked(): Long = synchronized(lock) { days.values.sumOf { it[1].toLong() } }
    fun totalQueries(): Long = synchronized(lock) { days.values.sumOf { it[0].toLong() } }

    fun topBlockedDomains(n: Int): List<Pair<String, Int>> = synchronized(lock) {
        topBlocked.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    }

    fun topApps(n: Int): List<Triple<String, Int, Int>> = synchronized(lock) {
        topAppsTotal.entries.sortedByDescending { it.value }.take(n)
            .map { Triple(it.key, it.value, topAppsBlocked[it.key] ?: 0) }
    }

    fun logSnapshot(): List<LogEntry> = synchronized(lock) { log.toList() }

    fun clearLog() = synchronized(lock) { log.clear(); version.value = version.value + 1 }

    fun clearAll(ctx: Context) = synchronized(lock) {
        log.clear(); topBlocked.clear(); topAppsBlocked.clear(); topAppsTotal.clear(); days.clear()
        sessionTotal = 0; sessionBlocked = 0
        File(ctx.filesDir, "stats.json").delete()
        version.value = version.value + 1
    }

    fun maybeSave(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (!dirty || (!force && now - lastSave < 60_000)) return
            lastSave = now
            dirty = false
            runCatching {
                val o = JSONObject()
                val d = JSONObject(); days.forEach { (k, v) -> d.put(k, JSONArray().put(v[0]).put(v[1])) }
                o.put("days", d)
                val tb = JSONObject(); topBlocked.entries.sortedByDescending { it.value }.take(400).forEach { tb.put(it.key, it.value) }
                o.put("topBlocked", tb)
                val ta = JSONObject(); topAppsTotal.forEach { (k, v) -> ta.put(k, v) }
                o.put("topAppsTotal", ta)
                val tab = JSONObject(); topAppsBlocked.forEach { (k, v) -> tab.put(k, v) }
                o.put("topAppsBlocked", tab)
                File(ctx.filesDir, "stats.json").writeText(o.toString())
            }
        }
    }

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "stats.json")
        if (!f.exists()) return
        runCatching {
            val o = JSONObject(f.readText())
            synchronized(lock) {
                o.optJSONObject("days")?.let { d -> d.keys().forEach { k -> val a = d.getJSONArray(k); days[k] = intArrayOf(a.getInt(0), a.getInt(1)) } }
                o.optJSONObject("topBlocked")?.let { d -> d.keys().forEach { k -> topBlocked[k] = d.getInt(k) } }
                o.optJSONObject("topAppsTotal")?.let { d -> d.keys().forEach { k -> topAppsTotal[k] = d.getInt(k) } }
                o.optJSONObject("topAppsBlocked")?.let { d -> d.keys().forEach { k -> topAppsBlocked[k] = d.getInt(k) } }
            }
        }
    }
}
