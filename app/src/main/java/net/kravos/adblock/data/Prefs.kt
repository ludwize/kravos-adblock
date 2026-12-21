package net.kravos.adblock.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Per-app DNS rule. */
enum class AppRule(val label: String, val desc: String) {
    FILTER("Filtriraj", "Podrazumevano: blokiraj reklame i trackere"),
    ALLOW("Ne filtriraj", "Ova aplikacija dobija sve adrese, bez blokiranja"),
    EXCLUDE("Mimo štita", "Njen saobraćaj uopšte ne ide kroz VPN"),
    BLOCK_ALL("Blokiraj mrežu", "Aplikacija ne može da razreši nijednu adresu"),
    BLOCK_WIFI("Blokiraj na Wi-Fi", "Bez mreže dok si na Wi-Fi/Ethernet"),
    BLOCK_MOBILE("Blokiraj na mobilnim", "Bez mreže dok si na mobilnim podacima"),
}

class BoolPref(private val sp: SharedPreferences, private val key: String, def: Boolean) {
    val flow = MutableStateFlow(sp.getBoolean(key, def))
    var value: Boolean
        get() = flow.value
        set(v) { flow.value = v; sp.edit().putBoolean(key, v).apply() }
}

class StrPref(private val sp: SharedPreferences, private val key: String, def: String) {
    val flow = MutableStateFlow(sp.getString(key, def) ?: def)
    var value: String
        get() = flow.value
        set(v) { flow.value = v; sp.edit().putString(key, v).apply() }
}

class LongPref(private val sp: SharedPreferences, private val key: String, def: Long) {
    val flow = MutableStateFlow(sp.getLong(key, def))
    var value: Long
        get() = flow.value
        set(v) { flow.value = v; sp.edit().putLong(key, v).apply() }
}

data class CustomList(val id: String, val name: String, val url: String)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("adblock", Context.MODE_PRIVATE)

    val theme = StrPref(sp, "theme", ThemeMode.DARK.name)
    val upstream = StrPref(sp, "upstream", "cloudflare")
    /** doh | dot | udp */
    val protocol = StrPref(sp, "protocol", "doh")
    val customUpstream = StrPref(sp, "customUpstream", "")
    /** zero (0.0.0.0) | nx (NXDOMAIN) */
    val blockMode = StrPref(sp, "blockMode", "zero")
    val ipv6 = BoolPref(sp, "ipv6", true)
    val logEnabled = BoolPref(sp, "logEnabled", true)
    val autoStart = BoolPref(sp, "autoStart", true)
    val wifiOnlyUpdates = BoolPref(sp, "wifiOnlyUpdates", true)
    val autoUpdateCheck = BoolPref(sp, "autoUpdateCheck", true)
    val fallbackUdp = BoolPref(sp, "fallbackUdp", true)
    val vpnWanted = BoolPref(sp, "vpnWanted", false)
    val pausedUntil = LongPref(sp, "pausedUntil", 0L)
    val userRules = StrPref(sp, "userRules", "")
    val ytSponsorBlock = BoolPref(sp, "ytSponsorBlock", true)
    val ytMaxHeight = StrPref(sp, "ytMaxHeight", "1080")

    val enabledLists = MutableStateFlow(
        sp.getStringSet("enabledLists", null)?.toSet() ?: Catalog.builtin.filter { it.defaultOn }.map { it.id }.toSet(),
    )
    fun setListEnabled(id: String, on: Boolean) {
        val n = if (on) enabledLists.value + id else enabledLists.value - id
        enabledLists.value = n
        sp.edit().putStringSet("enabledLists", n).apply()
    }

    val customLists = MutableStateFlow(readCustom())
    private fun readCustom(): List<CustomList> = runCatching {
        val a = JSONArray(sp.getString("customLists", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); CustomList(o.getString("id"), o.getString("name"), o.getString("url")) }
    }.getOrDefault(emptyList())
    fun setCustomLists(l: List<CustomList>) {
        customLists.value = l
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)) }
        sp.edit().putString("customLists", a.toString()).apply()
    }

    val appRules = MutableStateFlow(readRules())
    private fun readRules(): Map<String, AppRule> = runCatching {
        val o = JSONObject(sp.getString("appRules", "{}"))
        o.keys().asSequence().mapNotNull { k -> runCatching { k to AppRule.valueOf(o.getString(k)) }.getOrNull() }.toMap()
    }.getOrDefault(emptyMap())
    fun setAppRule(pkg: String, r: AppRule) {
        val n = if (r == AppRule.FILTER) appRules.value - pkg else appRules.value + (pkg to r)
        appRules.value = n
        val o = JSONObject()
        n.forEach { (k, v) -> o.put(k, v.name) }
        sp.edit().putString("appRules", o.toString()).apply()
    }

    fun themeMode(): ThemeMode = runCatching { ThemeMode.valueOf(theme.value) }.getOrDefault(ThemeMode.DARK)
}
