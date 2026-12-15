package webtor.app

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** HEAD-only, cancellable and bounded. Never downloads a media body for size discovery. */
internal object OnlineDownloadSizeProbe {
    fun client(): OkHttpClient = AppDns.onlineClient().newBuilder()
        .callTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun read(client: OkHttpClient, track: DownloadTrack): OnlineTransferSize? {
        if (!isOnlineMediaUrl(track.url)) return null
        val request = Request.Builder().url(track.url).head()
            .header("User-Agent", ONLINE_USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(null)
                }
                override fun onResponse(call: Call, response: Response) {
                    val size = response.use {
                        OnlineSizePolicy.head(it.code, it.headers.values("Content-Length"),
                            it.header("Content-Encoding"), it.header("Content-Type"), it.header("Content-Range"))
                    }
                    continuation.resume(size)
                }
            })
        }
    }
}
