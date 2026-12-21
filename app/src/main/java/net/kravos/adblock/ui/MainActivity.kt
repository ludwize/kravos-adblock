package net.kravos.adblock.ui

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.kravos.adblock.App
import net.kravos.adblock.data.ThemeMode
import net.kravos.adblock.ui.components.LocalTv
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.ui.screens.AppsScreen
import net.kravos.adblock.ui.screens.FiltersScreen
import net.kravos.adblock.ui.screens.HomeScreen
import net.kravos.adblock.ui.screens.LogScreen
import net.kravos.adblock.ui.screens.SettingsScreen
import net.kravos.adblock.ui.screens.YouTubeScreen
import net.kravos.adblock.ui.theme.StitTheme
import net.kravos.adblock.update.Release
import net.kravos.adblock.update.Updater

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Zaštita", Icons.Filled.Home),
    LOG("Dnevnik", Icons.Filled.List),
    FILTERS("Filteri", Icons.Filled.FilterList),
    APPS("Aplikacije", Icons.Filled.Apps),
    YOUTUBE("YouTube", Icons.Filled.PlayCircle),
    SETTINGS("Podešavanja", Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        val ui = getSystemService(UiModeManager::class.java)
        val tv = ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature("android.software.leanback")
        setContent {
            val theme by app.prefs.theme.flow.collectAsState()
            StitTheme(runCatching { ThemeMode.valueOf(theme) }.getOrDefault(ThemeMode.DARK)) {
                CompositionLocalProvider(LocalTv provides tv) { Root(app) }
            }
        }
    }
}

@Composable
private fun Root(app: App) {
    val tv = LocalTv.current
    var tabName by rememberSaveable { mutableStateOf(Tab.HOME.name) }
    val tab = Tab.valueOf(tabName)
    var release by remember { mutableStateOf<Release?>(null) }
    var hidden by remember { mutableStateOf(false) }
    var ytBack by remember { mutableStateOf<(() -> Boolean)?>(null) }
    LaunchedEffect(Unit) { if (app.prefs.autoUpdateCheck.value) release = Updater.latest() }

    BackHandler(enabled = tab != Tab.HOME) {
        if (tab == Tab.YOUTUBE && ytBack?.invoke() == true) return@BackHandler
        tabName = Tab.HOME.name
    }

    val bottomTabs = Tab.entries.filter { it != Tab.SETTINGS }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxSize().statusBarsPadding()) {
            if (tv) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t, onClick = { tabName = t.name },
                            icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                            modifier = Modifier.focusRing(),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxSize()) {
                val r = release
                if (r != null && Updater.isNewer(r) && !hidden) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text("Nova verzija ${r.build}", Modifier.weight(1f).padding(top = 12.dp), color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { tabName = Tab.SETTINGS.name; hidden = true }, modifier = Modifier.focusRing()) { Text("Ažuriraj") }
                        TextButton(onClick = { hidden = true }, modifier = Modifier.focusRing()) { Text("Kasnije") }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        Tab.HOME -> HomeScreen(onSettings = { tabName = Tab.SETTINGS.name })
                        Tab.LOG -> LogScreen()
                        Tab.FILTERS -> FiltersScreen()
                        Tab.APPS -> AppsScreen()
                        Tab.YOUTUBE -> YouTubeScreen(registerBack = { ytBack = it })
                        Tab.SETTINGS -> SettingsScreen(onBack = { tabName = Tab.HOME.name })
                    }
                }
                if (!tv) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.navigationBarsPadding()) {
                        bottomTabs.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t, onClick = { tabName = t.name },
                                icon = { Icon(t.icon, t.label) }, label = { Text(t.label, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }
    }
}
