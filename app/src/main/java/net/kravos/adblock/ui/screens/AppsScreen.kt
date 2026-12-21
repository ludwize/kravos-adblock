package net.kravos.adblock.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.kravos.adblock.App
import net.kravos.adblock.data.AppRule
import net.kravos.adblock.data.Stats
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.vpn.ShieldService

private data class AppRow(val pkg: String, val label: String, val system: Boolean)

private fun loadApps(ctx: Context): List<AppRow> {
    val pm = ctx.packageManager
    val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet() +
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet()
    return pm.getInstalledApplications(0)
        .filter { it.packageName != ctx.packageName && (it.packageName in launchable || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0) }
        .map { AppRow(it.packageName, pm.getApplicationLabel(it).toString(), (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) }
}

@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    val rules by app.prefs.appRules.collectAsState()
    val ver by Stats.version.collectAsState()
    var apps by remember { mutableStateOf<List<AppRow>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<AppRow?>(null) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadApps(ctx) } }
    val counts = remember(ver) { Stats.topApps(2000).associate { it.first to it } }
    val list = remember(apps, q, counts, rules) {
        apps.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }
            .sortedWith(compareByDescending<AppRow> { rules.containsKey(it.pkg) }.thenByDescending { counts[it.pkg]?.second ?: 0 }.thenBy { it.label.lowercase() })
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Aplikacije", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        Text(
            "Pravila važe na nivou DNS-a: aplikacija bez razrešenih adresa ne može da se poveže. Izuzetak „Mimo štita“ potpuno izuzima aplikaciju iz VPN-a.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        OutlinedTextField(q, { q = it }, label = { Text("Pretraga") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.pkg }) { a ->
                val r = rules[a.pkg] ?: AppRule.FILTER
                val c = counts[a.pkg]
                Panel(Modifier.fillMaxWidth(), onClick = { sel = a }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val icon = remember(a.pkg) { runCatching { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
                        if (icon != null) Image(icon, null, Modifier.size(40.dp))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (c != null) "${c.third} blokirano od ${c.second}" else "bez upita") + if (r != AppRule.FILTER) " · ${r.label}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (r != AppRule.FILTER) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    sel?.let { a ->
        val cur = rules[a.pkg] ?: AppRule.FILTER
        AlertDialog(
            onDismissRequest = { sel = null },
            title = { Text(a.label) },
            text = {
                Column {
                    AppRule.entries.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().focusRing().clickable {
                                app.prefs.setAppRule(a.pkg, r)
                                if (r == AppRule.EXCLUDE || cur == AppRule.EXCLUDE) ShieldService.restart(ctx)
                                app.resolver?.clearCache()
                                sel = null
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = cur == r, onClick = null)
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(r.label)
                                Text(r.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sel = null }, modifier = Modifier.focusRing()) { Text("Zatvori") } },
        )
    }
}

