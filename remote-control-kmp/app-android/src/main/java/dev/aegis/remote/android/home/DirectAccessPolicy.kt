package dev.aegis.remote.android.home

import android.content.Context
import dev.aegis.remote.android.pairing.LanHostSyncOutcome
import dev.aegis.remote.core.model.AdvertisedEndpointKind
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.classifyAdvertisedHost

internal fun sameDirectAccess(
    current: DeviceProfile,
    previous: DeviceProfile,
): Boolean =
    current.id == previous.id &&
        current.authorizedDeviceId == previous.authorizedDeviceId &&
        current.localAgentCertificateFingerprint == previous.localAgentCertificateFingerprint &&
        current.localProtocolTokenRef == previous.localProtocolTokenRef &&
        DirectAccessDraft.from(current) == DirectAccessDraft.from(previous)

internal fun canReplaceDirectAccess(
    profile: DeviceProfile,
    outcome: LanHostSyncOutcome,
): Boolean = profile.vpnHost == null || outcome != LanHostSyncOutcome.Ignored

internal fun DeviceProfile.hasTailscaleAddress(): Boolean {
    val host = vpnHost?.host?.trimEnd('.') ?: return false
    return classifyAdvertisedHost(host) == AdvertisedEndpointKind.Tailscale || host.endsWith(".ts.net", ignoreCase = true)
}

private const val PREFERENCES = "direct-route"

internal fun prefersTailscale(
    context: Context,
    profile: DeviceProfile,
): Boolean =
    profile.hasTailscaleAddress() &&
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(profile.id.value, false)

internal fun setPreferredTailscale(
    context: Context,
    profile: DeviceProfile,
    preferred: Boolean,
) {
    val editor = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
    if (preferred) editor.putBoolean(profile.id.value, true) else editor.remove(profile.id.value)
    editor.apply()
}
