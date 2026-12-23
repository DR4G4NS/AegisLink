package dev.aegis.remote.android.home

import dev.aegis.remote.android.R
import dev.aegis.remote.android.security.remoteOperationFailure
import dev.aegis.remote.core.model.AegisFailureCodes
import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.ConnectionRoute
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.FailureCategory
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.SshCredentialsRef
import dev.aegis.remote.core.session.SshRoutePlan
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class SshHealthTest {
    private val profile =
        DeviceProfile(
            id = DeviceProfileId("workstation"),
            displayName = "PC",
            localHost = HostAddress("192.168.1.90"),
            sshPort = 48222,
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            credentialsRef = SshCredentialsRef("enrolled"),
        )

    @Test
    fun approvalTransfersTheKeyBeforeAnIndependentSshFailure() {
        val initial =
            AndroidHomeUiState(
                localPairingDraft = LocalPairingDraft(sshCredentialRef = profile.credentialsRef, requestId = "request"),
                localPairingBusy = true,
                localPairingStage = LocalPairingStage.AwaitingApproval,
            )
        val approved = initial.afterPairingApproval(profile.id, "phone", "Approved")
        assertNull(approved.localPairingDraft.sshCredentialRef)
        assertNull(approved.localPairingDraft.requestId)
        assertFalse(approved.localPairingBusy)

        val pending = SshHealthUiState(checking = true)
        val failed = SshHealthUiState(healthy = false, message = "offline")
        val finished = approved.copy(sshHealth = pending).finishSshHealth(profile.id, pending, failed)
        assertEquals(approved.copy(sshHealth = failed), finished)
        assertEquals(LocalPairingStage.Approved, finished.localPairingStage)
        assertNull(finished.errorMessage)
    }

    @Test
    fun lateResultsDoNotOverwriteAnotherProfileOrNewerCheck() {
        val pending = SshHealthUiState(checking = true)
        val current = AndroidHomeUiState(selectedProfileId = profile.id, sshHealth = pending)
        val result = SshHealthUiState(healthy = true)
        assertSame(current, current.finishSshHealth(DeviceProfileId("other"), pending, result))
        assertSame(current, current.finishSshHealth(profile.id, pending.copy(), result))
    }

    @Test
    fun approvalUsesVerifiedHostButRetryResolvesCurrentSshPort() =
        runTest {
            val viaQr = profile.sshHealthEndpoint("https://100.80.20.10:48291") { error("QR host is already verified") }
            assertEquals(HostAddress("100.80.20.10", 48222), viaQr)
            val updated = HostAddress("desk.example.com", 49999)
            val retry = profile.sshHealthEndpoint(null) { SshRoutePlan(ConnectionRoute.VpnRoute(updated), updated) }
            assertEquals(updated, retry)
        }

    @Test
    fun specificCausesUseLocalResourcesWithoutRemoteExceptionText() {
        val changed =
            remoteOperationFailure(
                code = AegisFailureCodes.SSH_HOST_KEY_CHANGED,
                component = "ssh",
                operation = "check",
                stage = "pin",
                category = FailureCategory.CRYPTOGRAPHY,
                summary = "remote data",
                retryable = false,
            )
        assertEquals(R.string.ssh_check_changed, sshHealthFailureResource(changed))
        assertEquals(R.string.ssh_check_unavailable, sshHealthFailureResource(IllegalStateException("remote data")))
    }
}
