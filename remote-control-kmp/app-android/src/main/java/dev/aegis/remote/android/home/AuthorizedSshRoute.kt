package dev.aegis.remote.android.home

import dev.aegis.remote.android.pairing.LanHostSyncOutcome
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.session.SshRoutePlan
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope

// Only TCP reachability runs ahead. Authorization errors take precedence over any socket failure.
internal suspend fun authorizedSshRoute(
    profile: DeviceProfile,
    probe: suspend (DeviceProfile) -> SshRoutePlan,
    authorize: suspend () -> LanHostSyncOutcome,
    applyOutcome: suspend (LanHostSyncOutcome) -> Unit,
    latest: suspend () -> DeviceProfile?,
    unavailable: () -> String,
    denied: () -> String,
): SshRoutePlan =
    supervisorScope {
        val pending = if (profile.permissions.terminal || profile.permissions.sftp) async { probe(profile) } else null
        val outcome = authorize()
        if (outcome == LanHostSyncOutcome.HostUnlinked) pending?.cancel()
        if (outcome != LanHostSyncOutcome.HostReachable) applyOutcome(outcome)
        check(outcome != LanHostSyncOutcome.Ignored && outcome != LanHostSyncOutcome.HostUnlinked, unavailable)
        val refreshed = (outcome as? LanHostSyncOutcome.HostUpdated)?.profile ?: profile
        check(refreshed.permissions.terminal && refreshed.permissions.sftp, denied)
        val route = runCatching { pending?.await() ?: probe(refreshed) }.rethrowCancellation()
        // A re-pair, permission change or route edit while either request was in flight invalidates this plan.
        val current = latest()
        currentCoroutineContext().ensureActive()
        check(current != null && current.matchesSshProfile(profile), unavailable)
        check(current.permissions.terminal && current.permissions.sftp, denied)
        if (outcome == LanHostSyncOutcome.HostReachable) applyOutcome(outcome)
        route.getOrThrow()
    }

private fun DeviceProfile.matchesSshProfile(previous: DeviceProfile): Boolean {
    val identity = pairedHostIdentity ?: return false
    val original = previous.pairedHostIdentity ?: return false
    return identity.matches(original) &&
        identity.fingerprint == original.fingerprint &&
        sameDirectAccess(this, previous) &&
        localHost == previous.localHost &&
        vpnHost == previous.vpnHost &&
        sshPort == previous.sshPort &&
        remoteSshPort == previous.remoteSshPort &&
        username == previous.username &&
        authMethod == previous.authMethod &&
        credentialsRef == previous.credentialsRef &&
        hostKeyFingerprint == previous.hostKeyFingerprint
}
