package net.kravos.adblock.ui.screens

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.kravos.adblock.App
import net.kravos.adblock.data.Http
import net.kravos.adblock.ui.components.Panel
import net.kravos.adblock.ui.components.focusRing
import net.kravos.adblock.ui.components.fmtCount
import net.kravos.adblock.yt.Segment
import net.kravos.adblock.yt.Vid
import net.kravos.adblock.yt.YtRepo
import org.schabi.newpipe.extractor.stream.StreamInfo

private fun dur(s: Long): String {
    if (s <= 0) return "UŽIVO"
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun YouTubeScreen(registerBack: ((() -> Boolean)?) -> Unit) {
    var playing by remember { mutableStateOf<Vid?>(null) }
    DisposableEffect(Unit) {
        registerBack { if (playing != null) { playing = null; true } else false }
        onDispose { registerBack(null) }
    }
    val p = playing
    if (p != null) YtPlayer(p, onClose = { playing = null }) else YtBrowse(onPlay = { playing = it })
}

@Composable
private fun YtBrowse(onPlay: (Vid) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("Popularno") }
    var items by remember { mutableStateOf<List<Vid>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load(q: String?) {
        loading = true; error = null
        scope.launch {
            try {
                items = if (q.isNullOrBlank()) YtRepo.trending() else YtRepo.search(q.trim())
                title = if (q.isNullOrBlank()) "Popularno" else "Rezultati: ${q.trim()}"
            } catch (e: Exception) {
                error = e.message?.take(200) ?: e.javaClass.simpleName
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("YouTube bez reklama", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Pretraži") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { load(query) }),
            )
            IconButton(onClick = { load(query) }, modifier = Modifier.focusRing(RoundedCornerShape(24.dp))) { Icon(Icons.Filled.Search, "Traži") }
        }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            error != null -> Column {
                Text("Greška: $error", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { load(query.ifBlank { null }) }, modifier = Modifier.focusRing()) { Text("Pokušaj ponovo") }
            }
            items.isEmpty() -> Text("Nema rezultata.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyVerticalGrid(
                GridCells.Adaptive(260.dp), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.url }) { v ->
                    Panel(Modifier.fillMaxWidth(), onClick = { onPlay(v) }) {
                        Column {
                            Box {
                                AsyncImage(v.thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
                                Text(
                                    dur(v.duration), color = Color.White, fontSize = 11.sp,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            Column(Modifier.padding(10.dp)) {
                                Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    listOfNotNull(v.uploader.ifBlank { null }, if (v.views > 0) "${fmtCount(v.views)} pregleda" else null, v.date).joinToString(" · "),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YtPlayer(v: Vid, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as App
    BackHandler { onClose() }
    var info by remember(v.url) { mutableStateOf<StreamInfo?>(null) }
    var error by remember(v.url) { mutableStateOf<String?>(null) }
    var segments by remember(v.url) { mutableStateOf<List<Segment>>(emptyList()) }
    var skipped by remember(v.url) { mutableStateOf<String?>(null) }

    val factory = remember {
        val upstream = OkHttpDataSource.Factory(Http.client()).setUserAgent(net.kravos.adblock.yt.NpDownloader.UA)
        ResolvingDataSource.Factory(upstream) { spec: DataSpec ->
            val c = spec.uri.getQueryParameter("c")
            val ua = when (c) {
                "ANDROID" -> "com.google.android.youtube/19.28.35 (Linux; U; Android 14) gzip"
                "IOS" -> "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)"
                else -> net.kravos.adblock.yt.NpDownloader.UA
            }
            spec.withAdditionalHeaders(mapOf("User-Agent" to ua))
        }
    }
    val player = remember {
        ExoPlayer.Builder(ctx)
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).setUsage(C.USAGE_MEDIA).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build().also { it.playWhenReady = true }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    LaunchedEffect(v.url) {
        try {
            val si = YtRepo.stream(v.url)
            info = si
            android.util.Log.i("StitYT", "extracted '${si.name}' videoOnly=${si.videoOnlyStreams.size} audio=${si.audioStreams.size} muxed=${si.videoStreams.size} hls=${!si.hlsUrl.isNullOrEmpty()} dash=${!si.dashMpdUrl.isNullOrEmpty()}")
            val src = YtRepo.buildSource(si, app.prefs.ytMaxHeight.value.toIntOrNull() ?: 1080, factory)
            if (src == null) { error = "Nema reproduktivnog toka za ovaj video."; return@LaunchedEffect }
            player.setMediaSource(src)
            player.prepare()
            if (app.prefs.ytSponsorBlock.value) segments = YtRepo.sponsorSegments(v.url)
            android.util.Log.i("StitYT", "sponsorblock segments=${segments.size}")
        } catch (e: Exception) {
            android.util.Log.e("StitYT", "extract failed", e)
            error = e.message?.take(300) ?: e.javaClass.simpleName
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                android.util.Log.e("StitYT", "player error ${e.errorCodeName}", e)
                error = "Reprodukcija: ${e.errorCodeName}"
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            android.util.Log.i("StitYT", "state=${player.playbackState} playing=${player.isPlaying} pos=${player.currentPosition} size=${player.videoSize.width}x${player.videoSize.height}")
        }
    }
    LaunchedEffect(segments) {
        if (segments.isEmpty()) return@LaunchedEffect
        while (true) {
            val pos = player.currentPosition
            val seg = segments.firstOrNull { pos >= it.start && pos < it.end - 400 }
            if (seg != null) { android.util.Log.i("StitYT", "skip ${seg.category} ${seg.start}->${seg.end}"); player.seekTo(seg.end); skipped = "Preskočeno: ${seg.category}" }
            delay(400)
            if (skipped != null && pos > 0) { delay(1800); skipped = null }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val wide = maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            Box(if (wide) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            this.player = player
                            useController = true
                            isFocusable = true
                            requestFocus()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (info == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                skipped?.let {
                    Text(it, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).background(Color(0xAA000000), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            if (!wide) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(v.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(v.uploader, color = Color(0xFF9EA4AD), modifier = Modifier.padding(top = 4.dp))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp)) }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onClose, modifier = Modifier.focusRing()) { Text("Nazad") }
                }
            }
        }
        if (wide && error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))
        }
    }
}
