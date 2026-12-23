package dev.aegis.remote.desktop

import dev.aegis.remote.desktop.agent.DesktopAgentState
import dev.aegis.remote.desktop.agent.DesktopWakeOnLanAdapter
import dev.aegis.remote.desktop.agent.RelayConfigurationMessageCode
import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkSettingsTest {
    @Test
    fun statusDistinguishesPauseFromOutageAndUnconfiguredServer() {
        val initial = DesktopAgentState()
        val configured = initial.copy(relayUrl = "https://relay.example.test")
        assertEquals("relay.not_configured", relayStatusKey(initial))
        assertEquals("relay.not_connected", relayStatusKey(configured))
        assertEquals("network.paused", relayStatusKey(configured.copy(relayPaused = true)))
        assertEquals("network.reconnecting", relayStatusKey(configured.copy(relayConfigurationMessageCode = RelayConfigurationMessageCode.Reconnecting)))
    }

    @Test
    fun wakeStatusDistinguishesUnpluggedFromDriverDisabled() {
        val ethernet = DesktopWakeOnLanAdapter("Ethernet", connected = false, hasIpv4 = false, magicPacketEnabled = true, unsupported = false, ready = false)
        assertEquals("network.wake.unplugged", wakeStatusKey(ethernet))
        assertEquals("network.wake.disabled", wakeStatusKey(ethernet.copy(connected = true, hasIpv4 = true, magicPacketEnabled = false)))
    }
}
