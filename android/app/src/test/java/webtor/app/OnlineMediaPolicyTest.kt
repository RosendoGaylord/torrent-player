package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineMediaPolicyTest {
    @Test fun strictPageValidation() {
        assertEquals(OnlineService.YouTube, OnlineService.fromPage("https://www.youtube.com/watch?v=abc"))
        assertEquals(listOf("YouTube", "media.ccc.de"), OnlineService.entries.map { it.label })
        assertEquals(listOf(0, 2), OnlineService.entries.map { it.serviceId })
        assertEquals(OnlineService.MediaCCC, OnlineService.fromPage("https://media.ccc.de/v/test"))
        assertNull(OnlineService.fromPage("https://soundcloud.com/a/b"))
        assertNull(OnlineService.fromPage("https://artist.bandcamp.com/track/test"))
        assertTrue(isRetiredOnlinePage("https://soundcloud.com/a/b"))
        assertTrue(isRetiredOnlinePage("https://artist.bandcamp.com/track/test"))
        assertFalse(isRetiredOnlinePage("https://soundcloud.com.evil.test/a/b"))
        assertFalse(isRetiredOnlinePage("http://soundcloud.com/a/b"))
        assertNull(OnlineService.fromPage("https://youtube.com.evil.test/watch"))
        assertNull(OnlineService.fromPage("https://evil.test@youtube.com/watch"))
        assertNull(OnlineService.fromPage("http://youtube.com/watch"))
        assertNull(OnlineService.fromPage("https://youtube.com:8080/watch"))
        assertFalse(isOnlineMediaUrl("file:///tmp/x"))
    }
    @Test fun pairingAndQualityCap() {
        fun track(n: String, height: Int, codec: String = "") =
            OnlineTrack("https://cdn.example.com/$n", OnlineDelivery.Progressive, height, codec = codec)
        val high = track("4k", 2160)
        val hd = track("hd", 1080, "avc1")
        val low = track("low", 360)
        val audio = track("audio", 0, "mp4a")
        val chosen = onlineCandidates(listOf(low), listOf(high, hd), listOf(audio), emptyList(), false, false, 1080)
        assertEquals(hd, chosen.first().video)
        assertEquals(audio, chosen.first().audio)
        assertEquals(low, chosen.last().video)
        assertTrue(onlineCandidates(emptyList(), listOf(hd), emptyList(), emptyList(), false, false, 1080).isEmpty())
    }
    @Test fun manualQualityCatalogAndQueue() {
        fun track(n: String, h: Int) = OnlineTrack("https://cdn.example.com/$n", OnlineDelivery.Progressive, h)
        val low = track("360", 360)
        val high = track("2160", 2160)
        val manifest = OnlineTrack("https://cdn.example.com/master", OnlineDelivery.Hls)
        val initial = onlineCandidates(listOf(low, high), emptyList(), emptyList(), listOf(manifest), false, false, 1080)
        val catalog = onlineCandidates(listOf(low, high), emptyList(), emptyList(), listOf(manifest), false, false, Int.MAX_VALUE, limit = 64)
        val result = OnlineResolved("video", false, initial, catalog)
        assertFalse(initial.any { it.video == high })
        assertEquals(high, onlineQualityQueue(result, 2160).first().video)
        assertEquals(initial, onlineQualityQueue(result, 0))
        assertEquals(manifest, onlineQualityQueue(result, 720).first().video)
        assertTrue(onlineQualityQueue(OnlineResolved("video", false, listOf(OnlineCandidate(low))), 2160).isEmpty())
    }
    @Test fun manifestPreferredForLive() {
        val hls = OnlineTrack("https://cdn.example.com/live", OnlineDelivery.Hls)
        val file = OnlineTrack("https://cdn.example.com/video", OnlineDelivery.Progressive, 720)
        assertEquals(hls, onlineCandidates(listOf(file), emptyList(), emptyList(), listOf(hls), false, true, 1080).first().video)
    }
    @Test fun audioHlsAndLowerResolutionFallback() {
        val hls = OnlineTrack("https://cdn.example.com/audio.m3u8", OnlineDelivery.Hls)
        assertEquals(hls, onlineCandidates(emptyList(), emptyList(), listOf(hls), emptyList(), true, false, 1080).first().video)
        val high = (1..8).map { OnlineTrack("https://cdn.example.com/high$it", OnlineDelivery.Progressive, 1080) }
        val low = OnlineTrack("https://cdn.example.com/low", OnlineDelivery.Progressive, 360)
        assertTrue(onlineCandidates(high + low, emptyList(), emptyList(), emptyList(), false, false, 1080).any { it.video == low })
    }
}
