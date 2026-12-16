package webtor.app

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class StableUpdateTest {
    private val asset = StableUpdate.Asset("CineTor-v179.apk", 24_000_000, "sha256:" + "a".repeat(64),
        "https://github.com/RosendoGaylord/torrent-player/releases/download/v179/CineTor-v179.apk")

    @Test fun stableOnlyMovesForward() {
        assertEquals(179L, StableUpdate.newer("v179", 162, false, false))
        for (tag in listOf("v144", "v178", "v0179", "v179-beta", "v9999999999", "179"))
            assertNull(StableUpdate.newer(tag, 178, false, false))
        assertNull(StableUpdate.newer("v179", 179, false, false))
        assertNull(StableUpdate.newer("v179", 178, true, false))
        assertNull(StableUpdate.newer("v179", 178, false, true))
    }

    @Test fun exactAssetAndDigestRequired() {
        assertEquals(asset, StableUpdate.select(179, listOf(asset.copy(name = "SHA256SUMS"), asset)))
        assertNull(StableUpdate.select(179, listOf(asset, asset)))
        for (bad in listOf(asset.copy(bytes = 0), asset.copy(bytes = StableUpdate.MAX_BYTES + 1),
            asset.copy(name = "CineTor-v179-source.zip"), asset.copy(url = asset.url + "?other"),
            asset.copy(digest = ""), asset.copy(digest = asset.digest.dropLast(1))))
            assertNull(StableUpdate.select(179, listOf(bad)))
    }

    @Test fun restrictStableRedirects() {
        assertTrue(StableUpdate.allowed(URL(asset.url)))
        assertTrue(StableUpdate.allowed(URL("https://release-assets.githubusercontent.com/a?x=1")))
        for (url in listOf("http://github.com", "https://github.com.invalid", "https://x@github.com",
            "https://github.com:8000", "https://api.github.com"))
            assertFalse(StableUpdate.allowed(URL(url)))
    }
}
