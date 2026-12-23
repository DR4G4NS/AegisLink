package dev.aegis.remote.android.home

import dev.aegis.remote.android.R
import dev.aegis.remote.android.security.AndroidRemoteOperationException
import dev.aegis.remote.core.model.AegisFailureCodes
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.FailureCategory
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.session.ResolveSshRouteException
import dev.aegis.remote.core.session.SshRoutePlan
import java.net.URI

internal fun AndroidHomeUiState.afterPairingApproval(
    id: DeviceProfileId,
    phoneName: String,
    message: String,
): AndroidHomeUiState =
    copy(
        screen = AndroidHomeScreenMode.Detail,
        selectedProfileId = id,
        localPairingBusy = false,
        localPairingDraft = LocalPairingDraft(phoneName = phoneName),
        localPairingMessage = message,
        localPairingStage = LocalPairingStage.Approved,
        sshHealth = SshHealthUiState(),
        wakeOnLan = WolUiState(),
        routeTesting = false,
        routeDiagnostics = null,
        routeDiagnosticsVisible = false,
        errorMessage = null,
    )

internal fun AndroidHomeUiState.finishSshHealth(
    id: DeviceProfileId,
    pending: SshHealthUiState,
    result: SshHealthUiState,
): AndroidHomeUiState = if (selectedProfileId == id && sshHealth === pending) copy(sshHealth = result) else this

/** The verified QR host may be on Tailscale. A later retry resolves the current SSH route and its own port. */
internal suspend fun DeviceProfile.sshHealthEndpoint(
    verifiedPairingUrl: String?,
    resolveRoute: suspend (DeviceProfile) -> SshRoutePlan,
): HostAddress {
    if (verifiedPairingUrl == null) return resolveRoute(this).host
    val host = requireNotNull(URI(verifiedPairingUrl).host).removeSurrounding("[", "]")
    return HostAddress(host, sshPort)
}

internal fun sshHealthFailureResource(error: Throwable): Int {
    if (error is ResolveSshRouteException) return R.string.ssh_check_route
    val failure = (error as? AndroidRemoteOperationException)?.failure ?: return R.string.ssh_check_unavailable
    return when (failure.code) {
        AegisFailureCodes.SSH_HOST_KEY_CHANGED -> {
            R.string.ssh_check_changed
        }

        AegisFailureCodes.SSH_CREDENTIAL_MISSING,
        AegisFailureCodes.SSH_HOST_KEY_MISSING,
        AegisFailureCodes.SSH_USERNAME_MISSING,
        -> {
            R.string.ssh_health_need_key
        }

        AegisFailureCodes.SSH_AUTHENTICATION_FAILED -> {
            R.string.ssh_check_auth
        }

        AegisFailureCodes.SSH_OPERATION_TIMEOUT -> {
            R.string.ssh_check_timeout
        }

        AegisFailureCodes.SSH_CONNECTION_FAILED -> {
            if (failure.category == FailureCategory.NETWORK) R.string.ssh_check_route else R.string.ssh_check_negotiation
        }

        AegisFailureCodes.SSH_SHELL_FAILED -> {
            R.string.ssh_check_shell
        }

        AegisFailureCodes.SFTP_ROOT_DISCOVERY_FAILED,
        AegisFailureCodes.SFTP_OPERATION_FAILED,
        -> {
            R.string.ssh_check_files
        }

        else -> {
            R.string.ssh_check_unavailable
        }
    }
}
