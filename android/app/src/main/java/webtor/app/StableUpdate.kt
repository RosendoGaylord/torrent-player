package webtor.app

import java.net.URL

internal object StableUpdate {
    const val REPO = "RosendoGaylord/torrent-player"
    const val MAX_BYTES = 128L * 1024 * 1024
    private val versionTag = Regex("v([1-9][0-9]{0,9})")
    private val sha256 = Regex("sha256:[0-9a-f]{64}")

    data class Asset(val name: String, val bytes: Long, val digest: String, val url: String)

    fun url(version: Long) = "https://github.com/$REPO/releases/download/v$version/CineTor-v$version.apk"

    fun newer(tag: String, installed: Long, draft: Boolean, prerelease: Boolean): Long? {
        if (draft || prerelease) return null
        val code = versionTag.matchEntire(tag)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return code.takeIf { it > installed && it <= 2_100_000_000L }
    }

    fun select(version: Long, assets: List<Asset>): Asset? =
        assets.singleOrNull { it.name == "CineTor-v$version.apk" }?.takeIf {
            it.url == url(version) && it.bytes in 1L..MAX_BYTES && sha256.matches(it.digest)
        }

    fun allowed(url: URL): Boolean = url.protocol == "https" && url.userInfo == null &&
        url.port in setOf(-1, 443) && url.host in setOf("github.com", "release-assets.githubusercontent.com",
            "objects.githubusercontent.com", "github-releases.githubusercontent.com")
}
