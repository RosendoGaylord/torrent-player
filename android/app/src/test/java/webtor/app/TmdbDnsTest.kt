package webtor.app

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class TmdbDnsTest {
    @Test fun defaultModeAndExactHttpsScope() {
        assertEquals(TmdbResolver.Cloudflare, TmdbResolver.parse(null))
        assertEquals(TmdbResolver.Cloudflare, TmdbResolver.parse("invalid"))
        assertEquals(TmdbResolver.System, TmdbResolver.parse("System"))
        assertTrue(TmdbDns.allows(URL("https://api.themoviedb.org/3/configuration")))
        assertTrue(TmdbDns.allows(URL("https://image.tmdb.org/t/p/w342/image.jpg")))
        assertFalse(TmdbDns.allows(URL("http://api.themoviedb.org/3/configuration")))
        assertFalse(TmdbDns.allows(URL("https://api.themoviedb.org.example.com/")))
        assertFalse(TmdbDns.allows(URL("https://user@api.themoviedb.org/")))
        assertFalse(TmdbDns.allows(URL("https://api.themoviedb.org:444/")))
        assertFalse(TmdbDns.allows(URL("https://www.youtube.com/")))
        assertFalse(TmdbDns.allows(URL("https://github.com/")))
    }
    @Test fun addressParsingDoesNotResolveArbitraryNamesAndRejectsPrivateAnswers() {
        assertNull(TmdbDns.numericAddress("example.com", 1))
        assertNull(TmdbDns.numericAddress("1.2.3.256", 1))
        assertNull(TmdbDns.numericAddress("1.2.3", 1))
        assertNull(TmdbDns.numericAddress("example.com", 28))
        assertTrue(TmdbDns.publicAddress(requireNotNull(TmdbDns.numericAddress("8.8.8.8", 1))))
        assertTrue(TmdbDns.publicAddress(requireNotNull(TmdbDns.numericAddress("2606:4700::1111", 28))))
        for (ip in listOf("127.0.0.1", "10.0.0.1", "169.254.1.1", "100.64.1.2", "192.168.1.1", "0.0.0.0"))
            assertFalse(TmdbDns.publicAddress(requireNotNull(TmdbDns.numericAddress(ip, 1))))
        assertFalse(TmdbDns.publicAddress(requireNotNull(TmdbDns.numericAddress("fc00::1", 28))))
    }
}
