package io.github.ahmetdurmus1218.jarvis.gate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** D135: Kapı carries the phone ↔ PC link only to the phone's own local network. */
class GateLanTest {
    private val hotspot = listOf(GateLan.net("192.168.43.1", 24))

    @Test
    fun onlyAddressesOnThePhonesOwnNetwork() {
        assertEquals("192.168.43.17", GateLan.allowedHost("192.168.43.17", hotspot)?.hostAddress)
        assertNull(GateLan.allowedHost("192.168.43.1", hotspot), "not the phone itself")
        assertNull(GateLan.allowedHost("192.168.44.17", hotspot), "another network")
        assertNull(GateLan.allowedHost("10.0.0.2", hotspot))
        assertNull(GateLan.allowedHost("8.8.8.8", hotspot), "never the internet")
        assertNull(GateLan.allowedHost("huggingface.co", hotspot), "no names, so no lookups")
        assertNull(GateLan.allowedHost("192.168.43.17", emptyList()), "no network: nothing")
        // A very wide network (a /8 office or carrier network) only counts around the phone.
        val wide = listOf(GateLan.net("10.20.30.40", 8))
        assertEquals("10.20.99.1", GateLan.allowedHost("10.20.99.1", wide)?.hostAddress)
        assertNull(GateLan.allowedHost("10.99.0.1", wide))
    }
}
