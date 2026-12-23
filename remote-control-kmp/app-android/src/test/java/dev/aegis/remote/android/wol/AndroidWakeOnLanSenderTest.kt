package dev.aegis.remote.android.wol

import dev.aegis.remote.core.model.MacAddress
import dev.aegis.remote.core.model.WakeOnLanCapability
import dev.aegis.remote.core.model.WakeOnLanConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidWakeOnLanSenderTest {
    private val adapter =
        WakeOnLanConfig(
            macAddress = MacAddress("00:11:22:33:44:55"),
            capability = WakeOnLanCapability.Supported,
            ipAddress = "192.168.1.90",
            prefixLength = 26,
            broadcastAddress = "192.168.1.127",
        )

    @Test
    fun acceptsDirectedAndLimitedBroadcastWithoutSending() {
        assertEquals("192.168.1.127", adapter.wakeDestinationOrNull()?.hostAddress)
        val fallback = adapter.copy(ipAddress = null, prefixLength = null, broadcastAddress = "255.255.255.255")
        assertEquals("255.255.255.255", fallback.wakeDestinationOrNull()?.hostAddress)
    }

    @Test
    fun rejectsUnrelatedAddressesAndInvalidAdapters() {
        listOf("localhost", "127.0.0.1", "192.168.1.1", "192.168.1.255", "192.168.1.0127", "::1").forEach {
            assertNull(adapter.copy(broadcastAddress = it).wakeDestinationOrNull())
        }
        assertNull(adapter.copy(port = 0).wakeDestinationOrNull())
        assertNull(adapter.copy(port = 65536).wakeDestinationOrNull())
        assertNull(adapter.copy(prefixLength = 31).wakeDestinationOrNull())
        assertNull(adapter.copy(macAddress = MacAddress("invalid")).wakeDestinationOrNull())
        assertNull(adapter.copy(capability = WakeOnLanCapability.Unknown).wakeDestinationOrNull())
        assertNull(adapter.copy(capability = WakeOnLanCapability.Unsupported).wakeDestinationOrNull())
    }
}
