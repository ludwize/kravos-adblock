package net.kravos.adblock.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.kravos.adblock.App
import net.kravos.adblock.data.Filter
import net.kravos.adblock.data.LogEntry
import net.kravos.adblock.data.Stats
import net.kravos.adblock.ui.components.AppInfo
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.ui.theme.K
import net.kravos.adblock.vpn.ShieldService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun typeName(t: Int) = when (t) {
    1 -> "A"; 28 -> "AAAA"; 5 -> "CNAME"; 15 -> "MX"; 16 -> "TXT"; 12 -> "PTR"; 33 -> "SRV"; 64 -> "SVCB"; 65 -> "HTTPS"; else -> "T$t"
}

@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    val ver by Stats.version.collectAsState()
    val enabled by app.prefs.logEnabled.flow.collectAsState()
    var filter by remember { mutableStateOf(0) } // 0 all, 1 blocked, 2 allowed
    var sel by remember { mutableStateOf<LogEntry?>(null) }
    val all = remember(ver) { Stats.logSnapshot() }
    val list = remember(all, filter) {
        when (filter) { 1 -> all.filter { it.blocked }; 2 -> all.filter { !it.blocked }; else -> all }
    }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Dnevnik", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { Stats.clearLog() }, modifier = Modifier.focusRing()) { Text("Obriši") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("Sve", "Blokirano", "Dozvoljeno").forEachIndexed { i, l ->
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(l) }, modifier = Modifier.focusRing())
            }
        }
        if (!enabled) {
            Text("Dnevnik je isključen u Podešavanjima (štedi resurse).", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        } else if (list.isEmpty()) {
            Text("Još nema upita. Uključi zaštitu i koristi telefon.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.ts.toString() + it.domain + it.type }) { e ->
                Panel(Modifier.fillMaxWidth(), onClick = { sel = e }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(if (e.blocked) K.Danger else K.Accent, CircleShape))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(e.domain, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val who = e.pkg?.let { AppInfo.label(ctx, it) } ?: "nepoznata aplikacija"
                            Text(
                                "$who · ${typeName(e.type)} · ${e.source.ifEmpty { "dozvoljeno" }}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(fmt.format(Date(e.ts)) + if (!e.blocked) " · ${e.ms} ms" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    sel?.let { e ->
        fun addRule(line: String) {
            val cur = app.prefs.userRules.value
            app.prefs.userRules.value = (if (cur.isBlank()) "" else cur.trimEnd() + "\n") + line + "\n"
            Filter.reload(ctx, app.prefs)
            app.resolver?.clearCache()
            sel = null
        }
        AlertDialog(
            onDismissRequest = { sel = null },
            title = { Text(e.domain) },
            text = { Text(if (e.blocked) "Blokirano: ${e.source}" else "Dozvoljen upit. Možeš ga dodati u svoja pravila.") },
            confirmButton = {
                if (e.blocked) TextButton(onClick = { addRule("@@||${e.domain}^") }, modifier = Modifier.focusRing()) { Text("Dozvoli domen") }
                else TextButton(onClick = { addRule("||${e.domain}^") }, modifier = Modifier.focusRing()) { Text("Blokiraj domen") }
            },
            dismissButton = { TextButton(onClick = { sel = null }, modifier = Modifier.focusRing()) { Text("Zatvori") } },
        )
    }
}
