package webtor.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import java.util.UUID
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.*
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import java.io.IOException
import java.util.concurrent.TimeUnit

internal interface OnlineMediaProvider {
    val version: String
    suspend fun search(service: OnlineService, query: String): List<OnlineResult>
    suspend fun resolve(page: String, maxHeight: Int): OnlineResolved
}

/** Exactly one versioned adapter; no downloaded executable or reflection API. */
internal object NewPipeMediaProvider : OnlineMediaProvider {
    override val version = BuildConfig.EXTRACTOR_VERSION
    private val mutex = Mutex()
    private val initializedExtractor by lazy { NewPipe.init(ExtractorDownloader()) }

    private data class PlaylistCursor(val service: OnlineService, val page: String, val title: String,
        val total: Long?, val next: Page, val seen: Set<String>, val loaded: Int,
        val expiresAt: Long)
    private val playlistCursors = LinkedHashMap<String, PlaylistCursor>()

    private fun pageFingerprint(page: Page): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        val fields = listOf(page.url, page.id, page.ids?.joinToString("\u0000"),
            page.cookies?.toSortedMap()?.entries?.joinToString("\u0000"))
        hash.update(fields.joinToString("\u0001").toByteArray(Charsets.UTF_8))
        page.body?.let { hash.update(it) }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun cursorExpiry() = android.os.SystemClock.elapsedRealtime() + 600_000L
    private fun expirePlaylistCursors() {
        val now = android.os.SystemClock.elapsedRealtime()
        playlistCursors.entries.removeAll { it.value.expiresAt <= now }
    }

    private fun nextCursor(cursor: PlaylistCursor, next: Page?, count: Int): String? {
        if (next == null || !Page.isValid(next) || count == 0 || cursor.loaded + count >= 500) return null
        val fingerprint = pageFingerprint(next)
        if (fingerprint in cursor.seen || cursor.seen.size >= 40) return null
        val key = UUID.randomUUID().toString()
        playlistCursors[key] = cursor.copy(next = next, seen = cursor.seen + fingerprint, loaded = cursor.loaded + count, expiresAt = cursorExpiry())
        while (playlistCursors.size > 8) playlistCursors.remove(playlistCursors.keys.first())
        return key
    }

    suspend fun loadPlaylist(page: String): OnlinePlaylistPage = withContext(Dispatchers.IO) {
        mutex.withLock {
            expirePlaylistCursors()
            val service = OnlineService.fromPage(page) ?: throw IOException("Unsupported playlist page")
            if (service == OnlineService.MediaCCC) throw IOException("This service does not support remote playlists")
            initializedExtractor
            val source = NewPipe.getService(service.serviceId)
            val requested = if (service == OnlineService.YouTube) OnlinePlaylistPolicy.youtubePlaylist(page) ?: page else page
            if (source.getLinkTypeByUrl(requested) != org.schabi.newpipe.extractor.StreamingService.LinkType.PLAYLIST)
                throw IOException("Paste a public playlist or album URL")
            val handler = source.playlistLHFactory?.fromUrl(requested) ?: throw IOException("Unsupported playlist page")
            val canonical = handler.url
            if (OnlineService.fromPage(canonical) != service) throw IOException("Unsupported playlist page")
            val info = PlaylistInfo.getInfo(source, canonical)
            val items = info.relatedItems.orEmpty().mapNotNull { resultItem(service, it) }.take(500)
            val total = info.streamCount.takeIf { it > 0 }
            val next = info.nextPage
            val token = if (next != null && Page.isValid(next) && items.size < 500 && items.isNotEmpty()) {
                val key = UUID.randomUUID().toString()
                playlistCursors[key] = PlaylistCursor(service, canonical, info.name.orEmpty().take(200).ifBlank { "Imported playlist" }, total, next,
                    setOf(pageFingerprint(next)), items.size, cursorExpiry())
                while (playlistCursors.size > 8) playlistCursors.remove(playlistCursors.keys.first())
                key
            } else null
            OnlinePlaylistPage(canonical, info.name.orEmpty().take(200).ifBlank { "Imported playlist" }, total, items, token)
        }
    }

    suspend fun morePlaylist(token: String): OnlinePlaylistPage = withContext(Dispatchers.IO) {
        mutex.withLock {
            expirePlaylistCursors()
            val cursor = playlistCursors[token] ?: throw IOException("Playlist page expired. Reload the playlist.")
            val source = NewPipe.getService(cursor.service.serviceId)
            val result = PlaylistInfo.getMoreItems(source, cursor.page, cursor.next)
            val items = result.items.orEmpty().mapNotNull { resultItem(cursor.service, it) }
                .take((500 - cursor.loaded).coerceAtLeast(0))
            playlistCursors.remove(token)
            val next = nextCursor(cursor, result.nextPage, items.size)
            OnlinePlaylistPage(cursor.page, cursor.title, cursor.total, items, next)
        }
    }

    suspend fun closePlaylist(token: String) = withContext(Dispatchers.IO) {
        mutex.withLock { playlistCursors.remove(token); Unit }
    }

    suspend fun canonicalPlaylistItem(item: OnlineResult): OnlineResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            initializedExtractor
            val service = OnlineService.fromPage(item.page) ?: throw IOException("Unsupported media page")
            val source = NewPipe.getService(service.serviceId)
            if (source.getLinkTypeByUrl(item.page) != org.schabi.newpipe.extractor.StreamingService.LinkType.STREAM)
                throw IOException("Select an individual video or audio item")
            val canonical = source.streamLHFactory.fromUrl(item.page).url
            if (OnlineService.fromPage(canonical) != service) throw IOException("Unsupported media page")
            item.copy(page = canonical, title = item.title.take(500), uploader = item.uploader.take(250),
                duration = item.duration.coerceAtLeast(0), thumbnail = null)
        }
    }

    private fun resultItem(service: OnlineService, item: StreamInfoItem): OnlineResult? {
        if (OnlineService.fromPage(item.url) != service) return null
        val canonical = try {
            NewPipe.getService(service.serviceId).streamLHFactory.fromUrl(item.url).url
        } catch (_: Exception) { return null }
        if (OnlineService.fromPage(canonical) != service) return null
        return try { OnlineResult(canonical, item.name.orEmpty().take(500), item.uploaderName.orEmpty().take(250),
            item.duration, item.thumbnails.orEmpty().firstOrNull { isOnlineMediaUrl(it.url) }?.url) } catch (_: Exception) { null }
    }

    override suspend fun search(service: OnlineService, query: String): List<OnlineResult> = withContext(Dispatchers.IO) {
        mutex.withLock {
            initializedExtractor
            val source = NewPipe.getService(service.serviceId)
            val result = SearchInfo.getInfo(source, source.searchQHFactory.fromQuery(query.trim().take(300)))
            result.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { resultItem(service, it) }
                .distinctBy { it.page }.take(80)
        }
    }

    override suspend fun resolve(page: String, maxHeight: Int): OnlineResolved = withContext(Dispatchers.IO) {
        mutex.withLock {
            val service = OnlineService.fromPage(page) ?: throw IOException("Unsupported online media page")
            initializedExtractor
            val source = NewPipe.getService(service.serviceId)
            if (source.getLinkTypeByUrl(page) != org.schabi.newpipe.extractor.StreamingService.LinkType.STREAM)
                throw IOException("Open an individual video or audio page")
            val info = StreamInfo.getInfo(source, page)
            val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
            val audioOnly = info.streamType in setOf(StreamType.AUDIO_STREAM, StreamType.AUDIO_LIVE_STREAM, StreamType.POST_LIVE_AUDIO_STREAM)
            fun delivery(stream: Stream) = when (stream.deliveryMethod) {
                DeliveryMethod.PROGRESSIVE_HTTP -> OnlineDelivery.Progressive
                DeliveryMethod.HLS -> OnlineDelivery.Hls
                DeliveryMethod.DASH -> OnlineDelivery.Dash
                else -> null
            }
            // NewPipe's pinned extractor can describe seekable YouTube split progressive
            // tracks as static DASH manifests using their actual initialization/index ranges.
            // Keep the original URL/track identity for normal progressive fallback.
            fun segmented(stream: Stream): String? {
                if (service != OnlineService.YouTube || info.streamType != StreamType.VIDEO_STREAM ||
                    stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP || !stream.isUrl ||
                    !isOnlineMediaUrl(stream.content)) return null
                val itag = stream.itagItem ?: return null
                if (itag.initStart < 0 || itag.initEnd < itag.initStart ||
                    itag.indexStart < 0 || itag.indexEnd < itag.indexStart ||
                    itag.indexEnd.toLong() - itag.indexStart > 4_194_304L ||
                    itag.initEnd.toLong() - itag.initStart > 4_194_304L) return null
                return try {
                    YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(
                        stream.content, itag, info.duration).takeIf { it.length <= 128_000 }
                } catch (_: Exception) { null }
                catch (_: LinkageError) { null }
            }
            fun video(stream: VideoStream): OnlineTrack? {
                val method = delivery(stream) ?: return null
                if (!stream.isUrl || !isOnlineMediaUrl(stream.content)) return null
                val height = stream.height.takeIf { it > 0 }
                    ?: Regex("([0-9]+)p").find(stream.resolution)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                return OnlineTrack(stream.content, method, height, stream.bitrate, stream.codec.orEmpty(),
                    if (stream.isVideoOnly) segmented(stream) else null)
            }
            fun sound(stream: AudioStream): OnlineTrack? {
                val method = delivery(stream) ?: return null
                if (!stream.isUrl || !isOnlineMediaUrl(stream.content)) return null
                return OnlineTrack(stream.content, method, bitrate = stream.averageBitrate, codec = stream.codec.orEmpty(),
                    segmentedManifest = segmented(stream))
            }
            val manifests = listOfNotNull(
                info.hlsUrl?.takeIf(::isOnlineMediaUrl)?.let { OnlineTrack(it, OnlineDelivery.Hls) },
                info.dashMpdUrl?.takeIf(::isOnlineMediaUrl)?.let { OnlineTrack(it, OnlineDelivery.Dash) })
            val muxed = info.videoStreams.mapNotNull(::video)
            val videoOnly = info.videoOnlyStreams.mapNotNull(::video)
            val audio = info.audioStreams.mapNotNull(::sound)
            val candidates = onlineCandidates(muxed, videoOnly, audio, manifests, audioOnly, live, maxHeight)
            val catalog = onlineCandidates(muxed, videoOnly, audio, manifests, audioOnly, live, Int.MAX_VALUE, limit = 64)
            if (candidates.isEmpty()) throw IOException("No supported HTTPS stream is available")
            val related = info.relatedItems.orEmpty().filterIsInstance<StreamInfoItem>().asSequence()
                .filter { item -> (item.streamType in setOf(StreamType.AUDIO_STREAM, StreamType.AUDIO_LIVE_STREAM, StreamType.POST_LIVE_AUDIO_STREAM)) == audioOnly }
                .mapNotNull { resultItem(service, it) }.distinctBy { it.page }.take(20).toList()
            OnlineResolved(info.name, live, candidates, catalog, audioOnly, related, info.url)
        }
    }
}

private class ExtractorDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val url = request.url()
        if (!isOnlineMediaUrl(url)) throw IOException("HTTPS required")
        val method = request.httpMethod().uppercase(java.util.Locale.ROOT)
        if (method !in setOf("GET", "HEAD", "POST")) throw IOException("Unsupported extraction request")
        val headers = request.headers()
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }
            ?.value?.firstOrNull()?.toMediaTypeOrNull()
        val body = if (method == "POST") (request.dataToSend() ?: ByteArray(0)).toRequestBody(contentType) else null
        val req = okhttp3.Request.Builder().url(url).apply {
            headers.forEach { (name, values) ->
                if (!name.equals("Host", true) && !name.equals("Content-Length", true))
                    values.forEach { addHeader(name, it) }
            }
            if (headers.keys.none { it.equals("User-Agent", true) })
                header("User-Agent", ONLINE_USER_AGENT)
        }.method(method, body).build()
        val client = AppDns.onlineClient().newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
        client.newCall(req).execute().use { result ->
            if (result.code == 429) throw ReCaptchaException("Service rate limit", url)
            val source = result.body?.source()
            val cap = 16L * 1024 * 1024
            if (source?.request(cap + 1) == true) throw IOException("Extraction response too large")
            return Response(result.code, result.message, result.headers.toMultimap(),
                source?.readUtf8().orEmpty(), result.request.url.toString())
        }
    }
}

internal const val ONLINE_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"

internal fun onlineError(error: Throwable): String = when (error) {
    is ReCaptchaException -> "The service is rate limiting requests. Try again later."
    is ContentNotAvailableException -> "This content is not available to the extractor."
    is IOException -> "Could not load online media. Check network access or try another video."
    else -> "Online extraction failed. This service may have changed; check for a CineTor update."
}
