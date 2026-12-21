package net.kravos.adblock.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader

/** Downloads and parses blocklists. Uses ETag/Last-Modified so unchanged lists cost a few hundred bytes. */
object ListManager {
    /** Name of the list currently being updated, or null. */
    val busy = MutableStateFlow<String?>(null)
    val lastError = MutableStateFlow<String?>(null)

    data class Row(val id: String, val name: String, val desc: String, val url: String, val custom: Boolean)

    fun rows(prefs: Prefs): List<Row> =
        Catalog.builtin.map { Row(it.id, it.name, it.desc, it.url, false) } +
            prefs.customLists.value.map { Row(it.id, it.name, it.url, it.url, true) }

    suspend fun updateAll(ctx: Context, prefs: Prefs, force: Boolean): Int = withContext(Dispatchers.IO) {
        var changed = 0
        val all = rows(prefs).filter { it.id in prefs.enabledLists.value }
        for (r in all) {
            if (update(ctx, r, force)) changed++
        }
        Filter.reload(ctx, prefs)
        busy.value = null
        changed
    }

    suspend fun updateOne(ctx: Context, prefs: Prefs, id: String, force: Boolean = true) = withContext(Dispatchers.IO) {
        rows(prefs).firstOrNull { it.id == id }?.let { update(ctx, it, force) }
        Filter.reload(ctx, prefs)
        busy.value = null
    }

    private fun update(ctx: Context, r: Row, force: Boolean): Boolean {
        busy.value = r.name
        val meta = Filter.readMeta(ctx).optJSONObject(r.id)
        val have = Filter.count(ctx, r.id) > 0
        val rb = Request.Builder().url(r.url).header("User-Agent", "KravosStit/1.0")
        if (have && !force && meta != null) {
            meta.optString("etag").takeIf { it.isNotEmpty() }?.let { rb.header("If-None-Match", it) }
            meta.optString("lm").takeIf { it.isNotEmpty() }?.let { rb.header("If-Modified-Since", it) }
        }
        return try {
            Http.client().newBuilder().cache(null).build().newCall(rb.build()).execute().use { resp ->
                if (resp.code == 304) {
                    Filter.writeMeta(ctx, r.id, meta?.optInt("count") ?: 0, meta?.optString("etag"), meta?.optString("lm"))
                    return@use false
                }
                if (!resp.isSuccessful) {
                    lastError.value = "${r.name}: HTTP ${resp.code}"
                    return@use false
                }
                val body = resp.body ?: return@use false
                val data = BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8), 1 shl 16).use { Parser.parse(it) }
                if (data.block.isEmpty() && data.allow.isEmpty()) {
                    lastError.value = "${r.name}: prazna ili nepoznata lista"
                    return@use false
                }
                Filter.save(ctx, r.id, data)
                Filter.writeMeta(ctx, r.id, data.block.size, resp.header("ETag"), resp.header("Last-Modified"))
                lastError.value = null
                true
            }
        } catch (e: Exception) {
            Log.w(Http.TAG, "list ${r.id}: ${e.message}")
            lastError.value = "${r.name}: ${e.message}"
            false
        }
    }
}
