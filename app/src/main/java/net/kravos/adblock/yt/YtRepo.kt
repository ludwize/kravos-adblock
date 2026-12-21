package net.kravos.adblock.yt

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.kravos.adblock.data.Http
import okhttp3.Request
import org.json.JSONArray
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.security.MessageDigest

data class Vid(
    val url: String,
    val title: String,
    val uploader: String,
    val duration: Long,
    val views: Long,
    val thumb: String?,
    val date: String?,
)

data class Segment(val start: Long, val end: Long, val category: String)

object YtRepo {
    private var inited = false

    @Synchronized private fun init() {
        if (inited) return
        NewPipe.init(NpDownloader(Http.client()), Localization("sr", "RS"), ContentCountry("RS"))
        inited = true
    }

    private fun toVid(i: StreamInfoItem) = Vid(
        url = i.url, title = i.name, uploader = i.uploaderName ?: "", duration = i.duration, views = i.viewCount,
        thumb = i.thumbnails.maxByOrNull { it.height }?.url ?: i.thumbnails.lastOrNull()?.url, date = i.textualUploadDate,
    )

    private fun items(list: List<InfoItem>): List<Vid> = list.filterIsInstance<StreamInfoItem>().map(::toVid)

    /** YouTube removed the Trending page, so the kiosk often fails; fall back to a plain search. */
    suspend fun trending(): List<Vid> = withContext(Dispatchers.IO) {
        init()
        val kiosk = runCatching {
            val ex = ServiceList.YouTube.kioskList.getExtractorById("Trending", null)
            ex.fetchPage()
            KioskInfo.getInfo(ex).relatedItems.map(::toVid)
        }.getOrNull()
        if (!kiosk.isNullOrEmpty()) return@withContext kiosk
        val qh = ServiceList.YouTube.searchQHFactory.fromQuery("popularno danas", listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        items(SearchInfo.getInfo(ServiceList.YouTube, qh).relatedItems)
    }

    suspend fun search(q: String): List<Vid> = withContext(Dispatchers.IO) {
        init()
        val qh = ServiceList.YouTube.searchQHFactory.fromQuery(q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        items(SearchInfo.getInfo(ServiceList.YouTube, qh).relatedItems)
    }

    suspend fun stream(url: String): StreamInfo = withContext(Dispatchers.IO) {
        init()
        StreamInfo.getInfo(url)
    }

    /** Turns extractor failures into something readable. */
    fun friendlyError(e: Throwable): String {
        val name = e.javaClass.simpleName
        val m = e.message ?: ""
        return when {
            name.contains("NotBot") || m.contains("not a bot", true) ->
                "YouTube trenutno traži prijavu sa ove mreže (privremena blokada IP adrese). Probaj kasnije ili preko druge mreže (npr. mobilni podaci)."
            name.contains("AgeRestricted") -> "Video je ograničen po godinama i ne može bez prijave."
            name.contains("Geographic") -> "Video nije dostupan u ovoj zemlji."
            name.contains("Private") -> "Video je privatan."
            name.contains("Paid") || name.contains("Premium") -> "Video je samo za pretplatnike."
            name.contains("ContentNotAvailable") -> "Video nije dostupan."
            e is java.io.IOException -> "Nema veze sa YouTube-om. Proveri internet."
            else -> m.take(200).ifBlank { name }
        }
    }

    fun videoId(url: String): String? {
        val u = Uri.parse(url)
        return u.getQueryParameter("v") ?: u.lastPathSegment
    }

    /** SponsorBlock segments via the privacy-preserving hash-prefix endpoint. */
    suspend fun sponsorSegments(url: String): List<Segment> = withContext(Dispatchers.IO) {
        val id = videoId(url) ?: return@withContext emptyList()
        runCatching {
            val prefix = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(4)
            val cats = Uri.encode("[\"sponsor\",\"selfpromo\",\"interaction\",\"intro\",\"outro\"]")
            val req = Request.Builder().url("https://sponsor.ajay.app/api/skipSegments/$prefix?categories=$cats&actionTypes=%5B%22skip%22%5D").build()
            Http.client().newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use emptyList<Segment>()
                val arr = JSONArray(r.body!!.string())
                val out = ArrayList<Segment>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.getString("videoID") != id) continue
                    val segs = o.getJSONArray("segments")
                    for (j in 0 until segs.length()) {
                        val s = segs.getJSONObject(j)
                        val t = s.getJSONArray("segment")
                        out.add(Segment((t.getDouble(0) * 1000).toLong(), (t.getDouble(1) * 1000).toLong(), s.optString("category")))
                    }
                }
                out.sortedBy { it.start }
            }
        }.getOrDefault(emptyList())
    }

    /** Picks the best playable combination for the chosen quality cap. Video-only + audio are merged, muxed/HLS/DASH are fallbacks. */
    fun buildSource(info: StreamInfo, maxHeight: Int, factory: DataSource.Factory): MediaSource? {
        val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        if (live && !info.hlsUrl.isNullOrEmpty()) return hls(info.hlsUrl, factory)

        val video = info.videoOnlyStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.height in 1..maxHeight }
            .sortedWith(compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> { it.height }.thenByDescending { it.format == MediaFormat.MPEG_4 })
            .firstOrNull()
        val audios = info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
        val audio = if (video?.format == MediaFormat.MPEG_4) {
            audios.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate } ?: audios.maxByOrNull { it.averageBitrate }
        } else {
            audios.filter { it.format == MediaFormat.WEBMA || it.format == MediaFormat.WEBMA_OPUS }.maxByOrNull { it.averageBitrate } ?: audios.maxByOrNull { it.averageBitrate }
        }
        if (video != null && audio != null) {
            val pf = ProgressiveMediaSource.Factory(factory)
            return MergingMediaSource(pf.createMediaSource(MediaItem.fromUri(video.content)), pf.createMediaSource(MediaItem.fromUri(audio.content)))
        }
        val muxed = info.videoStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            .maxByOrNull { it.height }
        if (muxed != null) return ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(muxed.content))
        if (!info.hlsUrl.isNullOrEmpty()) return hls(info.hlsUrl, factory)
        if (!info.dashMpdUrl.isNullOrEmpty()) return DashMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(info.dashMpdUrl))
        return null
    }

    private fun hls(url: String, f: DataSource.Factory): MediaSource = HlsMediaSource.Factory(f).createMediaSource(MediaItem.fromUri(url))
}
