package net.kravos.adblock.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.kravos.adblock.App
import net.kravos.adblock.data.Filter
import net.kravos.adblock.data.Stats
import net.kravos.adblock.ui.components.AppInfo
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.SectionTitle
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.ui.components.fmtCount
import net.kravos.adblock.ui.theme.K
import net.kravos.adblock.vpn.ShieldService
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HomeScreen(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    val running by ShieldService.running.collectAsState()
    val paused by app.prefs.pausedUntil.flow.collectAsState()
    val ver by Stats.version.collectAsState()
    val domains by Filter.domainCount.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(paused) {
        while (paused > System.currentTimeMillis()) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(5000) }
        now = System.currentTimeMillis()
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) ShieldService.start(ctx)
        else msg = "Dozvola za VPN nije odobrena."
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) runCatching { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    fun toggle() {
        msg = null
        if (running) { ShieldService.stop(ctx); return }
        val i = VpnService.prepare(ctx)
        if (i == null) { ShieldService.start(ctx); return }
        try { vpnLauncher.launch(i) } catch (e: Exception) {
            msg = "Ovaj uređaj nema VPN dijalog. Podesi Private DNS ručno (pogledaj Podešavanja → Pomoć)."
        }
    }

    val isPaused = running && paused > now
    val today = remember(ver, running) { Stats.today() }
    val pct = if (today[0] > 0) (today[1] * 100f / today[0]).toInt() else 0
    val privateDns = remember(running) {
        runCatching { Settings.Global.getString(ctx.contentResolver, "private_dns_mode") }.getOrNull() == "hostname"
    }

    val tv = net.kravos.adblock.ui.components.LocalTv.current
    val powerFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { powerFocus.requestFocus() } }
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    val enterPower = Modifier
        .focusProperties { enter = { powerFocus } }
        .focusGroup()
    Column(enterPower.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Štit", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onSettings, modifier = Modifier.focusRing(CircleShape)) { Icon(Icons.Filled.Settings, "Podešavanja") }
        }
        Spacer(Modifier.height(12.dp))

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val ring = if (!running) MaterialTheme.colorScheme.outline else if (isPaused) K.Warn else K.Accent
            Box(
                Modifier.size(170.dp).focusRequester(powerFocus).focusRing(CircleShape).clip(CircleShape)
                    .background(ring.copy(alpha = 0.16f))
                    .clickable { toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) { drawCircle(ring, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 8.dp.toPx())) }
                Icon(Icons.Filled.PowerSettingsNew, "Uključi/isključi", Modifier.size(72.dp), tint = ring)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                if (!running) "Zaštita je isključena" else if (isPaused) "Pauzirano" else "Zaštita je uključena",
                fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (running) "Filtriram DNS upite · ${fmtCount(domains.toLong())} blokiranih domena" else "Dodirni dugme za uključivanje",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            if (running) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isPaused) {
                        Button(onClick = { ShieldService.resume(ctx) }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text("Nastavi zaštitu") }
                    } else {
                        OutlinedButton(onClick = { ShieldService.pause(ctx, 15) }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text("Pauza 15 min") }
                        OutlinedButton(onClick = { ShieldService.pause(ctx, 60) }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) { Text("Pauza 1 h") }
                    }
                }
            }
            msg?.let { Text(it, color = K.Danger, modifier = Modifier.padding(top = 10.dp), textAlign = TextAlign.Center) }
        }

        if (privateDns && running) {
            Spacer(Modifier.height(12.dp))
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    "Upozorenje: Private DNS je podešen na ručni hostname, pa sistem zaobilazi Štit. Podesi ga na „Automatski“ ili „Isključeno“.",
                    Modifier.padding(14.dp), color = K.Warn,
                )
            }
        }

        SectionTitle("Danas")
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(fmtCount(today[1].toLong()), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = K.Accent)
                    Text("blokirano", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    Text(fmtCount(today[0].toLong()), fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text("upita", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    Text("$pct%", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text("udeo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SectionTitle("Poslednjih 7 dana")
        Panel(Modifier.fillMaxWidth()) {
            val days = remember(ver) { Stats.lastDays(7) }
            val max = (days.maxOfOrNull { it.second[0] } ?: 0).coerceAtLeast(1)
            val accent = K.Accent
            val dim = MaterialTheme.colorScheme.surfaceContainerHighest
            val label = MaterialTheme.colorScheme.onSurfaceVariant
            Column(Modifier.padding(16.dp)) {
                Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                    val n = days.size
                    val gap = 10.dp.toPx()
                    val bw = (size.width - gap * (n - 1)) / n
                    days.forEachIndexed { i, (_, c) ->
                        val x = i * (bw + gap)
                        val hAll = size.height * c[0] / max
                        val hBlk = size.height * c[1] / max
                        drawRoundRect(dim, Offset(x, size.height - hAll.coerceAtLeast(4f)), Size(bw, hAll.coerceAtLeast(4f)), CornerRadius(6f))
                        if (hBlk > 0) drawRoundRect(accent, Offset(x, size.height - hBlk), Size(bw, hBlk), CornerRadius(6f))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    days.forEach { (d, _) ->
                        Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("sr", "RS")), fontSize = 11.sp, color = label)
                    }
                }
            }
        }

        val top = remember(ver) { Stats.topBlockedDomains(6) }
        if (top.isNotEmpty()) {
            SectionTitle("Najviše blokirano")
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    top.forEach { (d, c) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
                            Text(d, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        val apps = remember(ver) { Stats.topApps(6) }
        if (apps.isNotEmpty()) {
            SectionTitle("Najaktivnije aplikacije")
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    apps.forEach { (pkg, total, blocked) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
                            Text(AppInfo.label(ctx, pkg), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$blocked / $total", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
