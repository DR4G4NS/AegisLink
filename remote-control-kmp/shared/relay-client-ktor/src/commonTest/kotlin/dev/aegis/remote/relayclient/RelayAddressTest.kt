package dev.aegis.remote.relayclient

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelayAddressTest {
    @Test
    fun acceptsHttpsAndLocalDevelopment() {
        for (url in listOf("https://relay.example.test/edge", "http://localhost:18080", "http://127.0.0.1", "http://[::1]:18080")) {
            assertTrue(isAllowedRelayUrl(url), url)
        }
    }

    @Test
    fun rejectsCleartextOffDeviceAndAmbiguousOrigins() {
        val urls =
            listOf(
                "http://relay.example.test",
                "http://localhost.evil.test",
                "http://127.0.0.1@host",
                "http://127.0.0.1:0",
                "https://host:65536",
                "https://u:p@host",
                "https://host?a",
                "https://host#f",
                "https:///missing",
                "https://bad host",
            )
        for (url in urls) assertFalse(isAllowedRelayUrl(url), url)
    }
}
