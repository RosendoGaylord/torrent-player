package webtor.app

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.Request

/** One transfer owner. Cancellation does not touch playback calls. */
internal class OnlineDownloadHttpTransport : DownloadTransport {
    private val cancelled = AtomicBoolean(false)
    private val current = AtomicReference<Call?>(null)

    fun cancel() {
        cancelled.set(true)
        current.get()?.cancel()
    }

    override fun open(url: String, range: OnlineDownloadPolicy.ByteRange?, etag: String?): DownloadResponse {
        require(isOnlineMediaUrl(url))
        if (cancelled.get()) throw DownloadPaused()
        val request = Request.Builder().url(url)
            .header("User-Agent", ONLINE_USER_AGENT)
            .header("Accept-Encoding", "identity")
            .apply {
                if (range != null) {
                    val tag = OnlineDownloadPolicy.strongEtag(etag) ?: throw IOException("Missing resume validator")
                    header("Range", "bytes=${range.first}-${range.last}")
                    header("If-Range", tag)
                }
            }.get().build()
        val call = AppDns.onlineClient().newCall(request)
        if (!current.compareAndSet(null, call)) throw IOException("Transfer already active")
        if (cancelled.get()) call.cancel()
        try {
            val response = call.execute()
            val responseBody = response.body
            if (responseBody == null) {
                response.close()
                throw IOException("Empty download response")
            }
            return object : DownloadResponse {
                override val code = response.code
                override val resource = response.request.url.toString()
                override val etag = response.header("ETag")
                override val contentRange = response.header("Content-Range")
                override val length = responseBody.contentLength().takeIf { it >= 0 }
                override val encoding = response.header("Content-Encoding")
                override val body: InputStream = responseBody.byteStream()
                override fun close() {
                    try { response.close() }
                    finally { current.compareAndSet(call, null) }
                }
            }
        } catch (e: IOException) {
            current.compareAndSet(call, null)
            if (cancelled.get()) throw DownloadPaused()
            throw e
        } catch (e: RuntimeException) {
            current.compareAndSet(call, null)
            throw e
        }
    }
}
