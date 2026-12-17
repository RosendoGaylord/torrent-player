package webtor.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.MediaFormat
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
// Only background discovery may be preempted. NewPipe itself remains serialized.
// This token is bound to the synchronous search thread, never to playback/downloads.
private object DiscoveryTraffic {
    val waiting = java.util.concurrent.atomic.AtomicInteger()
    val active = java.util.concurrent.atomic.AtomicReference<okhttp3.Call?>()
    val background = ThreadLocal<Boolean>()
}

internal object NewPipeMediaProvider : OnlineMediaProvider {
    override val version = BuildConfig.EXTRACTOR_VERSION
    private val mutex = Mutex()
    private val initializedExtractor by lazy { NewPipe.init(ExtractorDownloader()) }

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

    private fun searchLocked(service: OnlineService, query: String): List<OnlineResult> {
        initializedExtractor
        val source = NewPipe.getService(service.serviceId)
        val result = SearchInfo.getInfo(source, source.searchQHFactory.fromQuery(query.trim().take(300)))
        return result.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { resultItem(service, it) }
            .distinctBy { it.page }.take(80)
    }

    override suspend fun search(service: OnlineService, query: String): List<OnlineResult> =
        withContext(Dispatchers.IO) { mutex.withLock { searchLocked(service, query) } }

    suspend fun discovery(query: String): List<OnlineResult>? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (DiscoveryTraffic.waiting.get() > 0) return@withLock null
            DiscoveryTraffic.background.set(true)
            try {
                searchLocked(OnlineService.YouTube, query)
            } catch (e: Exception) {
                if (DiscoveryTraffic.waiting.get() > 0 && e !is kotlinx.coroutines.CancellationException) null
                else throw e
            } finally {
                DiscoveryTraffic.background.remove()
            }
        }
    }

    /** Download-only catalog; the existing playback resolver and selection remain unchanged. */
    suspend fun downloadCatalog(page: String): OnlineDownloadCatalog = withContext(Dispatchers.IO) {
        mutex.withLock {
            val service = OnlineService.fromPage(page) ?: throw IOException("Unsupported online media page")
            initializedExtractor
            val source = NewPipe.getService(service.serviceId)
            if (source.getLinkTypeByUrl(page) != org.schabi.newpipe.extractor.StreamingService.LinkType.STREAM)
                throw IOException("Open an individual media page")
            val info = StreamInfo.getInfo(source, page)
            if (info.streamType !in setOf(StreamType.VIDEO_STREAM, StreamType.AUDIO_STREAM))
                throw IOException("Download is unavailable for this stream type")
            val canonical = source.streamLHFactory.fromUrl(page).url
            if (OnlineService.fromPage(canonical) != service) throw IOException("Unsupported media page")
            fun usable(stream: Stream) = stream.isUrl && stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                isOnlineMediaUrl(stream.content)
            val tracks = ArrayList<DownloadTrack>()
            for (v in info.videoStreams + info.videoOnlyStreams) {
                if (!usable(v)) continue
                val format = when (v.format) {
                    MediaFormat.MPEG_4 -> DownloadFormat.MP4
                    MediaFormat.WEBM -> DownloadFormat.WEBM
                    else -> continue
                }
                val height = v.height.takeIf { it > 0 } ?: Regex("([0-9]+)p").find(v.resolution)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                tracks.add(DownloadTrack(DownloadTrackKey(v.id.orEmpty(), if (v.isVideoOnly) DownloadTrackKind.VIDEO else DownloadTrackKind.MUXED,
                    format, v.codec.orEmpty(), height, v.fps.coerceAtLeast(0), v.bitrate.coerceAtLeast(0)), v.content, v.itagItem?.contentLength?.takeIf { it in 1L..(32L * 1024 * 1024 * 1024) }))
            }
            for (a in info.audioStreams) {
                if (!usable(a)) continue
                val format = when (a.format) {
                    MediaFormat.M4A -> DownloadFormat.M4A
                    MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> DownloadFormat.WEBM_AUDIO
                    MediaFormat.MP3 -> DownloadFormat.MP3
                    MediaFormat.OGG -> DownloadFormat.OGG
                    MediaFormat.OPUS -> DownloadFormat.OPUS
                    else -> continue
                }
                tracks.add(DownloadTrack(DownloadTrackKey(a.id.orEmpty(), DownloadTrackKind.AUDIO, format,
                    a.codec.orEmpty(), bitrate = a.averageBitrate.coerceAtLeast(0), audioId = a.audioTrackId.orEmpty(),
                    language = a.audioLocale?.toLanguageTag().orEmpty(), audioType = a.audioTrackType?.toString().orEmpty()), a.content, a.itagItem?.contentLength?.takeIf { it in 1L..(32L * 1024 * 1024 * 1024) }))
            }
            OnlineDownloadCatalog(canonical, info.name, tracks)
        }
    }

    override suspend fun resolve(page: String, maxHeight: Int): OnlineResolved {
        DiscoveryTraffic.waiting.incrementAndGet()
        try {
            DiscoveryTraffic.active.get()?.cancel()
            return resolvePlayback(page, maxHeight)
        } finally {
            DiscoveryTraffic.waiting.decrementAndGet()
        }
    }

    private suspend fun resolvePlayback(page: String, maxHeight: Int): OnlineResolved = withContext(Dispatchers.IO) {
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
            // Only choose a dedicated source if extractor identifies one audio language/track.
            // Preserve muxed/manifest and alternate-audio behavior when identity is ambiguous.
            val audioIdentities = info.audioStreams.map { stream ->
                Triple(stream.audioTrackId, stream.audioLocale?.toLanguageTag(), stream.audioTrackType)
            }.distinct()
            val identity = audioIdentities.singleOrNull()
            val singleAudioIdentity = identity != null && (info.audioStreams.size == 1 ||
                !identity.first.isNullOrBlank() || !identity.second.isNullOrBlank())
            val backgroundAudio = if (!live && service == OnlineService.YouTube && singleAudioIdentity) {
                audio.filter { it.delivery == OnlineDelivery.Progressive && it.codec.startsWith("mp4a", true) }
                    .maxByOrNull { it.bitrate }
            } else null
            val candidates = onlineCandidates(muxed, videoOnly, audio, manifests, audioOnly, live, maxHeight)
            val catalog = onlineCandidates(muxed, videoOnly, audio, manifests, audioOnly, live, Int.MAX_VALUE, limit = 64)
            if (candidates.isEmpty()) throw IOException("No supported HTTPS stream is available")
            val related = info.relatedItems.orEmpty().filterIsInstance<StreamInfoItem>().asSequence()
                .filter { item -> (item.streamType in setOf(StreamType.AUDIO_STREAM, StreamType.AUDIO_LIVE_STREAM, StreamType.POST_LIVE_AUDIO_STREAM)) == audioOnly }
                .mapNotNull { resultItem(service, it) }.distinctBy { it.page }.take(20).toList()
            OnlineResolved(info.name, live, candidates, catalog, audioOnly, related, info.url, backgroundAudio)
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
        val call = client.newCall(req)
        val background = DiscoveryTraffic.background.get() == true
        if (background) DiscoveryTraffic.active.set(call)
        try {
            if (background && DiscoveryTraffic.waiting.get() > 0) throw IOException("Playback pending")
            call.execute().use { result ->
                if (result.code == 429) throw ReCaptchaException("Service rate limit", url)
                val source = result.body?.source()
                val cap = 16L * 1024 * 1024
                if (source?.request(cap + 1) == true) throw IOException("Extraction response too large")
                return Response(result.code, result.message, result.headers.toMultimap(),
                    source?.readUtf8().orEmpty(), result.request.url.toString())
            }
        } finally {
            if (background) DiscoveryTraffic.active.compareAndSet(call, null)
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
