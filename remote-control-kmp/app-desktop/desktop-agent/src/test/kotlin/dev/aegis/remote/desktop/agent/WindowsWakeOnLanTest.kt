package dev.aegis.remote.desktop.agent

import dev.aegis.remote.core.model.MacAddress
import dev.aegis.remote.core.model.WakeOnLanCapability
import dev.aegis.remote.core.model.WakeOnLanConfig
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsWakeOnLanTest {
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private val adapter =
        WakeOnLanConfig(
            macAddress = MacAddress("00:11:22:33:44:55"),
            ipAddress = "192.168.1.90",
            prefixLength = 24,
            broadcastAddress = "192.168.1.255",
            adapterId = "{$id}",
            adapterName = "Ethernet",
            adapterStatus = "Up",
            capabilityReason = "WOL-7203 CAPABILITY_QUERY_UNAVAILABLE: CimException",
        )

    @Test
    fun legacyInspectorLooksUpOnlyTheMatchingAdapterOnce() {
        var reads = 0
        val other = adapter.copy(adapterId = "22222222-2222-3333-4444-555555555555")
        val result =
            listOf(adapter, other).withWindowsWakeStatus {
                reads++
                mapOf(id to true)
            }
        assertEquals(1, reads)
        assertEquals(WakeOnLanCapability.Supported, result.first().capability)
        assertTrue(result.first().desktopWakeAdapter().ready)
        assertEquals(other, result.last())
        assertNull(result.last().desktopWakeAdapter().magicPacketEnabled)
    }

    @Test
    fun explicitDriverObservationsAreNeverOverridden() {
        val disabled = adapter.copy(capabilityReason = "WOL-7204 MAGIC_PACKET_WAKE_DISABLED")
        val unsupported = adapter.copy(capability = WakeOnLanCapability.Unsupported, capabilityReason = "WOL-7201 ADAPTER_NOT_WAKE_CAPABLE")
        val enabled = adapter.copy(capability = WakeOnLanCapability.Supported, capabilityReason = null)
        val original = listOf(disabled, unsupported, enabled)
        var read = false
        val result =
            original.withWindowsWakeStatus {
                read = true
                mapOf(id to true)
            }
        assertEquals(original, result)
        assertFalse(read)
        assertEquals(false, disabled.desktopWakeAdapter().magicPacketEnabled)
        assertTrue(unsupported.desktopWakeAdapter().unsupported)
    }

    @Test
    fun disconnectedOrUnaddressedAdaptersAreNeverReportedReady() {
        val disconnected = adapter.copy(adapterStatus = "Disconnected")
        val noAddress = adapter.copy(ipAddress = null, prefixLength = null, capability = WakeOnLanCapability.Supported)
        val linkLocal = adapter.copy(ipAddress = "169.254.0.1")
        val observations = listOf(disconnected, noAddress, linkLocal).withWindowsWakeStatus { mapOf(id to true) }
        observations.forEach { observation ->
            assertEquals(WakeOnLanCapability.Unknown, observation.capability)
            assertEquals(true, observation.desktopWakeAdapter().magicPacketEnabled)
            assertFalse(observation.desktopWakeAdapter().ready)
        }
    }

    @Test
    fun failedDriverReadRemainsUnknownAndDisabledStaysUnavailable() {
        val unknown = listOf(adapter).withWindowsWakeStatus { error("registry unavailable") }.single()
        assertEquals(adapter, unknown)
        val disabled = listOf(adapter).withWindowsWakeStatus { mapOf(id to false) }.single()
        assertEquals(false, disabled.desktopWakeAdapter().magicPacketEnabled)
        assertFalse(disabled.desktopWakeAdapter().ready)
    }
}
