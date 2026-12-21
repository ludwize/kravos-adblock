package net.kravos.adblock.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.kravos.adblock.App
import net.kravos.adblock.BuildConfig
import net.kravos.adblock.data.Stats
import net.kravos.adblock.data.ThemeMode
import net.kravos.adblock.ui.components.ChoiceDialog
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.SectionTitle
import net.kravos.adblock.ui.components.SwitchRow
import net.kravos.adblock.ui.components.ValueRow
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.update.Release
import net.kravos.adblock.update.Updater
import net.kravos.adblock.vpn.Providers
import net.kravos.adblock.vpn.ShieldService
import net.kravos.adblock.work.ListWorker

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    val p = app.prefs
    val scope = rememberCoroutineScope()
    val upstream by p.upstream.flow.collectAsState()
    val protocol by p.protocol.flow.collectAsState()
    val custom by p.customUpstream.flow.collectAsState()
    val blockMode by p.blockMode.flow.collectAsState()
    val ipv6 by p.ipv6.flow.collectAsState()
    val logOn by p.logEnabled.flow.collectAsState()
    val autoStart by p.autoStart.flow.collectAsState()
    val wifiOnly by p.wifiOnlyUpdates.flow.collectAsState()
    val fallback by p.fallbackUdp.flow.collectAsState()
    val autoCheck by p.autoUpdateCheck.flow.collectAsState()
    val theme by p.theme.flow.collectAsState()
    val sb by p.ytSponsorBlock.flow.collectAsState()
    val maxH by p.ytMaxHeight.flow.collectAsState()
    var dlg by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<Release?>(null) }
    var checked by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var customText by remember { mutableStateOf(custom) }
    val ignoringBattery = remember { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("Podešavanja", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))

        SectionTitle("DNS server (upstream)")
        val provName = when (upstream) { "system" -> "Sistemski DNS"; "custom" -> "Moj server"; else -> Providers.find(upstream)?.name ?: upstream }
        ValueRow("Provajder", provName) { dlg = "upstream" }
        if (upstream != "system" && upstream != "custom") {
            ValueRow("Protokol", when (protocol) { "dot" -> "DNS over TLS"; "udp" -> "Obični UDP"; else -> "DNS over HTTPS" }) { dlg = "protocol" }
        }
        if (upstream == "custom") {
            OutlinedTextField(
                customText, { customText = it; p.customUpstream.value = it.trim() },
                label = { Text("https://…/dns-query, tls://host ili IP") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        SwitchRow("Rezervni obični DNS", "Ako šifrovani upit ne uspe, probaj običan UDP umesto prekida mreže", fallback) { p.fallbackUdp.value = it }

        SectionTitle("Blokiranje")
        ValueRow("Odgovor za blokirane", if (blockMode == "nx") "NXDOMAIN" else "0.0.0.0 / ::") { dlg = "block" }
        SwitchRow("IPv6 DNS", "Presreći i IPv6 upite (ponovo pokreće zaštitu)", ipv6) {
            p.ipv6.value = it
            if (ShieldService.running.value) ShieldService.restart(ctx)
        }
        SwitchRow("Dnevnik upita", "Isključi za još manje potrošnje; statistika ostaje", logOn) { p.logEnabled.value = it; if (!it) Stats.clearLog() }

        SectionTitle("Pokretanje i resursi")
        SwitchRow("Pokreni pri paljenju uređaja", "Ako je zaštita bila uključena", autoStart) { p.autoStart.value = it }
        if (!ignoringBattery) {
            ValueRow("Optimizacija baterije", "Isključi za Štit") {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        ValueRow("Uvek uključen VPN", "Sistemska podešavanja") {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        SwitchRow("Liste samo preko Wi-Fi/Etherneta", "Dnevno osvežavanje listi ne troši mobilni saobraćaj", wifiOnly) {
            p.wifiOnlyUpdates.value = it
            ListWorker.schedule(ctx, it)
        }

        SectionTitle("YouTube")
        SwitchRow("SponsorBlock", "Automatski preskoči sponzorisane delove u videu", sb) { p.ytSponsorBlock.value = it }
        ValueRow("Najviši kvalitet", "${maxH}p") { dlg = "ytq" }

        SectionTitle("Izgled")
        ValueRow("Tema", when (theme) { "SYSTEM" -> "Sistemska"; "LIGHT" -> "Svetla"; else -> "Tamna" }) { dlg = "theme" }

        SectionTitle("Podaci")
        ValueRow("Obriši statistiku i dnevnik", "") { Stats.clearAll(ctx) }
        ValueRow("Očisti DNS keš", "") { app.resolver?.clearCache() }

        SectionTitle("Ažuriranje aplikacije")
        SwitchRow("Proveri nove verzije", "Pri otvaranju aplikacije", autoCheck) { p.autoUpdateCheck.value = it }
        Panel(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Verzija 1.0.${BuildConfig.BUILD_NUMBER}", style = MaterialTheme.typography.bodyLarge)
                val r = release
                Text(
                    when {
                        progress != null -> "Preuzimam…"
                        r != null && Updater.isNewer(r) -> "Dostupna verzija ${r.build}"
                        checked -> "Imaš najnoviju verziju"
                        else -> "Proveri ručno"
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) }
                Spacer(Modifier.height(8.dp))
                Row {
                    if (r != null && Updater.isNewer(r)) {
                        Button(onClick = {
                            scope.launch {
                                runCatching {
                                    progress = 0f
                                    val f = Updater.download(ctx, r) { progress = it }
                                    progress = null
                                    Updater.install(ctx, f)
                                }.onFailure { progress = null }
                            }
                        }, modifier = Modifier.focusRing()) { Text("Preuzmi i instaliraj") }
                    } else {
                        Button(onClick = { scope.launch { release = Updater.latest(); checked = true } }, modifier = Modifier.focusRing()) { Text("Proveri") }
                    }
                }
            }
        }

        SectionTitle("Pomoć")
        Panel(Modifier.fillMaxWidth()) {
            Text(
                "• Štit pravi lokalni VPN samo za DNS: ostali saobraćaj ne prolazi kroz aplikaciju, pa je potrošnja minimalna.\n" +
                    "• Aplikacije sa sopstvenim šifrovanim DNS-om (npr. Chrome „Secure DNS“) zaobilaze filter; isključi to u njihovim podešavanjima.\n" +
                    "• Reklame u zvaničnoj YouTube aplikaciji dolaze sa istih adresa kao i video, pa ih DNS ne može odvojiti. Zato koristi YouTube karticu u ovoj aplikaciji.\n" +
                    "• Android TV bez VPN dijaloga: u Podešavanja → Mreža → Private DNS upiši dns.adguard-dns.com.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(28.dp))
    }

    when (dlg) {
        "upstream" -> ChoiceDialog(
            "DNS provajder",
            Providers.all.map { it.id to it.name } + listOf("system" to "Sistemski DNS (mrežni)", "custom" to "Moj server…"),
            upstream, { p.upstream.value = it; app.resolver?.clearCache() }, { dlg = null },
        )
        "protocol" -> ChoiceDialog(
            "Protokol", listOf("doh" to "DNS over HTTPS (preporučeno)", "dot" to "DNS over TLS", "udp" to "Obični UDP (nešifrovan)"),
            protocol, { p.protocol.value = it; app.resolver?.clearCache() }, { dlg = null },
        )
        "block" -> ChoiceDialog(
            "Odgovor za blokirane domene", listOf("zero" to "0.0.0.0 / :: (brzo, preporučeno)", "nx" to "NXDOMAIN (domen ne postoji)"),
            blockMode, { p.blockMode.value = it; app.resolver?.clearCache() }, { dlg = null },
        )
        "theme" -> ChoiceDialog(
            "Tema", listOf(ThemeMode.DARK.name to "Tamna", ThemeMode.LIGHT.name to "Svetla", ThemeMode.SYSTEM.name to "Sistemska"),
            theme, { p.theme.value = it }, { dlg = null },
        )
        "ytq" -> ChoiceDialog(
            "Najviši kvalitet videa", listOf("480", "720", "1080", "1440", "2160").map { it to "${it}p" },
            maxH, { p.ytMaxHeight.value = it }, { dlg = null },
        )
    }
}
