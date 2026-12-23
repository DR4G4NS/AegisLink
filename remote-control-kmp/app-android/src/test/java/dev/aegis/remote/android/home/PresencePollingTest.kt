package dev.aegis.remote.android.home

import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.DeviceId
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.DevicePublicIdentity
import dev.aegis.remote.core.model.HostAddress
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PresencePollingTest {
    private val profile =
        DeviceProfile(
            id = DeviceProfileId("profile"),
            displayName = "PC",
            localHost = HostAddress("127.0.0.1", 48291),
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            pairedHostIdentity = DevicePublicIdentity(DeviceId("pc"), byteArrayOf(1)),
            authorizedDeviceId = "phone",
            localAgentCertificateFingerprint = "pin",
        )
    private val state = AndroidHomeUiState(profiles = listOf(profile))

    @Test
    fun idleBackgroundAndUnpairedProfilesDoNotPoll() {
        assertFalse(AndroidHomeUiState().shouldMonitorHosts(true))
        assertFalse(state.copy(profiles = listOf(profile.copy(authorizedDeviceId = null))).shouldMonitorHosts(true))
        assertTrue(state.shouldMonitorHosts(true))
        assertFalse(state.shouldMonitorHosts(false))
    }

    @Test
    fun activeSessionsAndWakeRequestsStillCheckPermissionsInBackground() {
        assertTrue(state.copy(terminal = TerminalUiState(connected = true)).shouldMonitorHosts(false))
        assertTrue(state.copy(sftp = SftpUiState(transferBusy = true)).shouldMonitorHosts(false))
        assertTrue(state.copy(visual = VisualUiState(streaming = true)).shouldMonitorHosts(false))
        assertTrue(state.copy(wakeOnLan = WolUiState(sending = true)).shouldMonitorHosts(false))
    }

    @Test
    fun onlyRecentChecksOfUnselectedHostsCanSkipTheDuplicateProbe() {
        val recent = state.copy(hostPresence = HostPresenceTracker.markSeen(emptyMap(), profile.id, 1_000L))
        assertTrue(recent.hasRecentHostCheck(profile.id, 1_100L))
        assertFalse(recent.hasRecentHostCheck(profile.id, 2_000L))
        assertFalse(recent.hasRecentHostCheck(profile.id, 999L))
        assertFalse(recent.copy(selectedProfileId = profile.id).hasRecentHostCheck(profile.id, 1_100L))
        assertFalse(recent.copy(visual = VisualUiState(streaming = true)).hasRecentHostCheck(profile.id, 1_100L))
    }
}
