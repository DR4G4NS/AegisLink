package dev.aegis.remote.android.home

import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.DevicePermissions
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.HostKeyFingerprint
import dev.aegis.remote.core.model.SshCredentialsRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class EditProfileDraftValidationTest {
    private val credentials = SshCredentialsRef("saved-key")
    private val profile =
        DeviceProfile(
            id = DeviceProfileId("paired-host"),
            displayName = "Office",
            localHost = HostAddress("192.168.1.2", 48291),
            vpnHost = HostAddress("100.99.0.1", 50000),
            remoteSshPort = 50001,
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            credentialsRef = credentials,
            hostKeyFingerprint = HostKeyFingerprint("SHA256", "A".repeat(43)),
            localProtocolTokenRef = SshCredentialsRef("paired-token"),
            localAgentCertificateFingerprint = "pin",
            authorizedDeviceId = "paired-phone",
            permissions = DevicePermissions(visual = true, input = false),
        )

    @Test
    fun `editing a saved computer preserves identity routes and permissions`() {
        val draft = profile.toEditDraft().copy(displayName = "Desk")
        assertNull(draft.validationError())
        assertEquals(profile.copy(displayName = "Desk"), draft.toProfile(credentials, profile))
    }

    @Test
    fun `an edit cannot be applied to another computer`() {
        val other = profile.copy(id = DeviceProfileId("other"))
        assertFailsWith<IllegalArgumentException> { profile.toEditDraft().toProfile(credentials, other) }
    }

    @Test
    fun `rejects blank and malformed host pins before saving credentials`() {
        assertEquals("SSH host key fingerprint is required", validDraft("").validationError())
        assertEquals(
            "SSH host key fingerprint must be an OpenSSH SHA256 fingerprint",
            validDraft("SHA256:not-a-real-pin").validationError(),
        )
    }

    @Test
    fun `accepts canonical OpenSSH SHA256 pin`() {
        assertNull(validDraft("SHA256:${"A".repeat(43)}").validationError())
    }

    private fun validDraft(fingerprint: String) =
        EditProfileDraft(
            editingProfileId = profile.id,
            displayName = "Windows PC",
            localHost = "127.0.0.1",
            sshPort = "22",
            username = "aegis-test",
            sshPassword = "test-only-password",
            hostKeyFingerprint = fingerprint,
        )
}
