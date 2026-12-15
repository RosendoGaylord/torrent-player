package webtor.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Proxy
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient

internal data class OnlineDownloadOptions(val wifiOnly: Boolean = false,
    val limitKiB: Int = 0, val prioritizePlayback: Boolean = true,
    val simultaneous: Int = DownloadConcurrency.DEFAULT) {
    fun save(context: Context) {
        context.getSharedPreferences("online_download_options", Context.MODE_PRIVATE).edit()
            .putBoolean("wifi", wifiOnly).putInt("limit", OnlineDownloadRate.normalize(limitKiB))
            .putBoolean("priority", prioritizePlayback)
            .putInt("simultaneous", DownloadConcurrency.normalize(simultaneous)).apply()
    }
    companion object {
        fun read(context: Context): OnlineDownloadOptions {
            val prefs = context.getSharedPreferences("online_download_options", Context.MODE_PRIVATE)
            return OnlineDownloadOptions(prefs.getBoolean("wifi", false),
                OnlineDownloadRate.normalize(prefs.getInt("limit", 0)), prefs.getBoolean("priority", true),
                DownloadConcurrency.normalize(prefs.getInt("simultaneous", DownloadConcurrency.DEFAULT)))
        }
    }
}

/** Bind only download media sockets, never the whole app. Do not bypass VPN or proxy routes. */
internal class OnlineDownloadWifi(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    fun current(): Network? = cm.activeNetwork?.takeIf { isAllowed(it) }
    fun isAllowed(network: Network): Boolean {
        if (cm.activeNetwork != network || cm.defaultProxy != null) return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    fun client(network: Network): OkHttpClient {
        if (!isAllowed(network)) throw DownloadPaused()
        return AppDns.onlineClient().newBuilder()
            .socketFactory(network.socketFactory).connectionPool(ConnectionPool())
            .proxy(Proxy.NO_PROXY).build()
    }
}
