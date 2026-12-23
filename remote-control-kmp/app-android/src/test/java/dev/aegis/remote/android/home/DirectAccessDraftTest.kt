package dev.aegis.remote.android.home

import dev.aegis.remote.android.pairing.LanHostSyncOutcome
import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.DevicePermissions
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.SshCredentialsRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DirectAccessDraftTest {
    private val profile =
        DeviceProfile(
            id = DeviceProfileId("pc"),
            displayName = "PC",
            localHost = HostAddress("192.168.1.2", 48291),
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            authorizedDeviceId = "local-phone",
            localProtocolTokenRef = SshCredentialsRef("paired-token"),
            localAgentCertificateFingerprint = "pin",
            permissions = DevicePermissions(visual = true, input = false),
        )

    @Test
    fun `bad replacement preserves previous address and stale pairing cannot overwrite a newer one`() {
        val saved = DirectAccessDraft("100.81.0.7").applyTo(profile)
        assertEquals(false, canReplaceDirectAccess(saved, LanHostSyncOutcome.Ignored))
        assertEquals(true, canReplaceDirectAccess(profile, LanHostSyncOutcome.Ignored))
        assertEquals(true, canReplaceDirectAccess(saved, LanHostSyncOutcome.HostReachable))
        assertEquals(false, sameDirectAccess(saved, saved.copy(localAgentCertificateFingerprint = "new")))
        assertEquals(false, sameDirectAccess(saved, saved.copy(remoteSshPort = 5500)))
        assertEquals(true, sameDirectAccess(saved, saved.copy(displayName = "Renamed")))
    }

    @Test
    fun `recognizes Tailscale addresses without matching unrelated domains`() {
        listOf("100.81.0.7", "pc.example.TS.net", "fd7a:115c:a1e0::1").forEach {
            assertEquals(true, DirectAccessDraft(it).applyTo(profile).hasTailscaleAddress())
        }
        listOf("100.10.0.7", "pc.ts.net.example.org", "192.168.0.2").forEach {
            assertEquals(false, DirectAccessDraft(it).applyTo(profile).hasTailscaleAddress())
        }
    }

    @Test
    fun `remote address keeps local pairing and permissions and separates ports`() {
        val updated = DirectAccessDraft(" home.example.com ", "50000", "50001").applyTo(profile)
        assertEquals(HostAddress("home.example.com", 50000), updated.vpnHost)
        assertEquals(50001, updated.remoteSshPort)
        assertEquals(profile, updated.copy(vpnHost = null, remoteSshPort = null))
    }

    @Test
    fun `ipv6 addresses are supported`() {
        assertEquals("2001:db8::1", DirectAccessDraft("[2001:db8::1]").applyTo(profile).vpnHost?.host)
    }

    @Test
    fun `editing restores the saved address and each original port`() {
        val saved = DirectAccessDraft("pc.example.com", "48290", "50001")
        assertEquals(saved, DirectAccessDraft.from(saved.applyTo(profile)))
        assertEquals("22", DirectAccessDraft.from(profile).filePort)
        assertEquals("2001:db8::2", DirectAccessDraft("2001:db8::2").validHost)
    }

    @Test
    fun `urls credentials and invalid ports are rejected`() {
        val invalid = listOf("", "https://example.com", "user@example.com", "example.com/path", "a b", "example.com:443", "a?b")
        (invalid + listOf("300.1.2.3", "127.1", "0177.0.0.1", "[::1", "::1]", "[pc]", "[::1]:443")).forEach { host ->
            assertEquals(false, DirectAccessDraft(host).isValid, host)
            assertFailsWith<IllegalArgumentException>(host) { DirectAccessDraft(host).applyTo(profile) }
        }
        listOf("0", "65536", "text", "-1", "+22", " 80", "").forEach { port ->
            assertFailsWith<IllegalStateException> { DirectAccessDraft("example.com", port).applyTo(profile) }
            assertFailsWith<IllegalStateException> { DirectAccessDraft("example.com", filePort = port).applyTo(profile) }
        }
    }
}
