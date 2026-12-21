package net.kravos.adblock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.kravos.adblock.App
import net.kravos.adblock.data.CustomList
import net.kravos.adblock.data.Filter
import net.kravos.adblock.data.ListManager
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.SectionTitle
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.ui.components.fmtCount
import java.text.DateFormat
import java.util.Date

@Composable
fun FiltersScreen() {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Filteri", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Liste") }, modifier = Modifier.focusRing())
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Moja pravila") }, modifier = Modifier.focusRing())
        }
        if (tab == 0) ListsTab() else RulesTab()
    }
}

@Composable
private fun ListsTab() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    val scope = rememberCoroutineScope()
    val enabled by app.prefs.enabledLists.collectAsState()
    val custom by app.prefs.customLists.collectAsState()
    val busy by ListManager.busy.collectAsState()
    val err by ListManager.lastError.collectAsState()
    val domains by Filter.domainCount.collectAsState()
    var meta by remember { mutableStateOf(Filter.readMeta(ctx)) }
    LaunchedEffect(busy, domains) { meta = Filter.readMeta(ctx) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${fmtCount(domains.toLong())} domena aktivno", style = MaterialTheme.typography.titleMedium)
                    Text(
                        busy?.let { "Preuzimam: $it…" } ?: err ?: "Liste se same osvežavaju jednom dnevno (samo promene).",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (busy == null && err != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = { scope.launch { ListManager.updateAll(ctx, app.prefs, force = true) } },
                    enabled = busy == null, modifier = Modifier.focusRing(),
                ) { Text("Ažuriraj") }
            }
        }

        SectionTitle("Liste")
        ListManager.rows(app.prefs).forEach { r ->
            val on = r.id in enabled
            val m = meta.optJSONObject(r.id)
            val sub = buildString {
                append(if (r.custom) r.url else r.desc)
                if (m != null) append("\n${fmtCount(m.optLong("count"))} domena · ${df.format(Date(m.optLong("ts")))}")
                else if (on) append("\nJoš nije preuzeta")
            }
            Panel(Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick = {
                app.prefs.setListEnabled(r.id, !on)
                if (!on && m == null) scope.launch { ListManager.updateOne(ctx, app.prefs, r.id) } else Filter.reload(ctx, app.prefs)
            }) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.bodyLarge)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r.custom) {
                        IconButton(onClick = {
                            app.prefs.setCustomLists(custom.filter { it.id != r.id })
                            app.prefs.setListEnabled(r.id, false)
                            Filter.delete(ctx, r.id)
                            Filter.reload(ctx, app.prefs)
                        }, modifier = Modifier.focusRing()) { Icon(Icons.Filled.Delete, "Obriši") }
                    }
                    Switch(checked = on, onCheckedChange = null)
                }
            }
        }

        SectionTitle("Dodaj svoju listu")
        OutlinedTextField(newName, { newName = it }, label = { Text("Naziv") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            newUrl, { newUrl = it }, label = { Text("URL liste (hosts, domeni ili AdGuard format)") },
            singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val u = newUrl.trim()
                if (u.startsWith("https://")) {
                    val id = "c" + Integer.toHexString(u.hashCode())
                    app.prefs.setCustomLists(custom + CustomList(id, newName.ifBlank { u.substringAfter("://").substringBefore('/') }, u))
                    app.prefs.setListEnabled(id, true)
                    scope.launch { ListManager.updateOne(ctx, app.prefs, id) }
                    newName = ""; newUrl = ""
                }
            },
            enabled = newUrl.trim().startsWith("https://"), modifier = Modifier.focusRing(),
        ) { Text("Dodaj i preuzmi") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RulesTab() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    var text by remember { mutableStateOf(app.prefs.userRules.value) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "Jedno pravilo po redu:\n" +
                "• ||primer.com^  ili  primer.com  — blokiraj domen i poddomene\n" +
                "• @@||primer.com^  — uvek dozvoli\n" +
                "• 1.2.3.4 primer.lan  — DNS preusmeravanje na adresu\n" +
                "• # komentar",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            text, { text = it; saved = false }, modifier = Modifier.fillMaxWidth().height(260.dp),
            placeholder = { Text("||reklame.example^") },
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                app.prefs.userRules.value = text
                Filter.reload(ctx, app.prefs)
                app.resolver?.clearCache()
                saved = true
            }, modifier = Modifier.focusRing()) { Text("Sačuvaj") }
            if (saved) Text("  Sačuvano i primenjeno", color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(24.dp))
    }
}
