package webtor.app

import org.junit.Assert.*
import org.junit.Test

class DnsScopeTest {
    @Test fun defaultAndScopeGating() {
        assertEquals(DnsScope.Trackers, DnsScope.parse(null))
        assertFalse(DnsScope.Trackers.customHttp(TrackerDnsMode.Cloudflare))
        assertFalse(DnsScope.EntireApp.customHttp(TrackerDnsMode.System))
        assertTrue(DnsScope.EntireApp.customHttp(TrackerDnsMode.Google))
        assertTrue(DnsScope.EntireApp.customHttp(TrackerDnsMode.CustomDns))
    }
}
