package webtor.app

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetAddress

// Test-only loopback adapter. No changes to production URL checks or TLS.
fun main(args: Array<String>) {
    val scheme = if (args.getOrNull(3) == "tls") "https" else "http"
    val base = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(request.newBuilder().url("$scheme://localhost:${args[0]}/fixture").build())
            .newBuilder().request(request).build()
    }.build()
    fun newClient() = base.newBuilder().dns(object : Dns {
        override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1"))
    }).build()
    val shared = newClient()
    val transport = OnlineDownloadHttpTransport({ if (args[1] == "fresh") newClient() else shared })
    val store = DownloadCheckpointStore(File(args[2]))
    OnlineDownloadTransfer(transport, args[1] != "single", ::println)
        .run("https://example.org/fixture", store, 512L shl 20) { n, _ ->
            if (args[1] == "kill" && n >= 5L shl 20) Runtime.getRuntime().halt(77)
        }
    if (scheme == "https") println(transport.javaClass.getMethod("summary").invoke(transport))
    base.connectionPool.evictAll()
}
