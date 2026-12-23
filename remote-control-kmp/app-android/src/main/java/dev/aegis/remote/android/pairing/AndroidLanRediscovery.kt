package dev.aegis.remote.android.pairing

import android.content.Context
import android.net.wifi.WifiManager
import dev.aegis.remote.android.routing.cancellableProbe
import dev.aegis.remote.core.model.AdvertisedEndpointKind
import dev.aegis.remote.core.model.AegisLocalPorts
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.stableAdvertisedEndpoints
import dev.aegis.remote.core.pairing.LanAnnouncePayload
import dev.aegis.remote.core.pairing.LanAuthorizationStatus
import dev.aegis.remote.core.pairing.LanRediscoveryDecision
import dev.aegis.remote.core.pairing.LanRediscoveryPolicy
import dev.aegis.remote.core.pairing.LanRegisterRequest
import dev.aegis.remote.core.pairing.LanRegisterResponse
import dev.aegis.remote.core.pairing.marksHostUnlinked
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.atomic.AtomicReference

sealed interface LanHostSyncOutcome {
    data class HostUpdated(
        val profile: DeviceProfile,
    ) : LanHostSyncOutcome

    data object HostUnlinked : LanHostSyncOutcome

    /** The pinned host answered and still authorizes this phone; nothing to persist. */
    data object HostReachable : LanHostSyncOutcome

    data object Ignored : LanHostSyncOutcome
}

class AndroidLanRediscovery(
    private val pairingClient: AndroidLocalPairingClient,
    private val context: Context? = null,
    private val json: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        },
) {
    suspend fun decideAndMaybeUpdate(
        profile: DeviceProfile,
        announce: LanAnnouncePayload,
        localFingerprint: String?,
    ): DeviceProfile? =
        when (val outcome = syncAnnouncedHost(profile, announce, localFingerprint)) {
            is LanHostSyncOutcome.HostUpdated -> outcome.profile

            LanHostSyncOutcome.HostUnlinked,
            LanHostSyncOutcome.HostReachable,
            LanHostSyncOutcome.Ignored,
            -> null
        }

    suspend fun syncAnnouncedHost(
        profile: DeviceProfile,
        announce: LanAnnouncePayload,
        localFingerprint: String?,
    ): LanHostSyncOutcome {
        val expectedPin = profile.localAgentCertificateFingerprint
        val preliminary =
            LanRediscoveryPolicy.decide(
                profile = profile,
                announce = announce,
                localFingerprint = localFingerprint,
                expectedTlsPin = expectedPin,
                tlsPinVerified = false,
            )
        if (preliminary.blocksRediscovery()) {
            return LanHostSyncOutcome.Ignored
        }
        val response = registerWithPinnedHost(profile, announce.pairingUrl, expectedPin) ?: return LanHostSyncOutcome.Ignored
        if (response.authorizationStatus.marksHostUnlinked()) {
            return LanHostSyncOutcome.HostUnlinked
        }
        return when (
            val decision =
                LanRediscoveryPolicy.decide(
                    profile = profile,
                    announce = announce,
                    localFingerprint = localFingerprint,
                    expectedTlsPin = expectedPin,
                    tlsPinVerified = true,
                )
        ) {
            is LanRediscoveryDecision.UpdateLocalHost -> {
                val updated = profile.copy(localHost = decision.host, permissions = response.permissions ?: profile.permissions)
                LanHostSyncOutcome.HostUpdated(updated.copy(advertisedEndpoints = updated.stableAdvertisedEndpoints()))
            }

            LanRediscoveryDecision.HostUnlinked -> {
                LanHostSyncOutcome.HostUnlinked
            }

            else -> {
                if (response.permissions != null && response.permissions != profile.permissions) {
                    LanHostSyncOutcome.HostUpdated(profile.copy(permissions = requireNotNull(response.permissions)))
                } else {
                    LanHostSyncOutcome.HostReachable
                }
            }
        }
    }

    suspend fun probeAuthorization(
        profile: DeviceProfile,
        remoteOnly: Boolean = false,
        preferRemote: Boolean = false,
    ): LanHostSyncOutcome {
        val pin = profile.localAgentCertificateFingerprint
        if (pin.isNullOrBlank() || profile.pairedHostIdentity?.fingerprint.isNullOrBlank()) return LanHostSyncOutcome.Ignored
        val deviceId = profile.authorizedDeviceId
        if (deviceId.isNullOrBlank() || deviceId.equals("unknown", ignoreCase = true)) return LanHostSyncOutcome.Ignored
        val urls = if (remoteOnly) listOfNotNull(profile.remoteAuthorizationUrl()) else profile.authorizationUrls(preferRemote)
        val response =
            firstLanAuthorization(urls) { registerWithPinnedHost(profile, it, pin) } ?: return LanHostSyncOutcome.Ignored
        if (response.authorizationStatus.marksHostUnlinked()) return LanHostSyncOutcome.HostUnlinked
        return if (response.permissions != null && response.permissions != profile.permissions) {
            LanHostSyncOutcome.HostUpdated(profile.copy(permissions = requireNotNull(response.permissions)))
        } else {
            LanHostSyncOutcome.HostReachable
        }
    }

    private suspend fun registerWithPinnedHost(
        profile: DeviceProfile,
        pairingUrl: String,
        expectedPin: String?,
    ): LanRegisterResponse? {
        if (expectedPin.isNullOrBlank()) return null
        val deviceId = profile.authorizedDeviceId?.takeIf { it.isNotBlank() } ?: return null
        val fingerprint = profile.pairedHostIdentity?.fingerprint?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            pairingClient.registerLan(
                pairingUrl,
                LanRegisterRequest(
                    fingerprint = fingerprint,
                    authorizedDeviceId = deviceId,
                ),
                expectedPin = expectedPin,
            )
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    suspend fun receiveAnnounce(timeoutMillis: Int = 1_200): LanAnnouncePayload? =
        withContext(Dispatchers.IO) {
            val group = InetAddress.getByName(LanRediscoveryPolicy.MULTICAST_GROUP)
            val multicastLock =
                runCatching {
                    val wifi = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    wifi?.createMulticastLock("aegis-lan-rediscovery")?.apply {
                        setReferenceCounted(true)
                        acquire()
                    }
                }.getOrNull()
            try {
                MulticastSocket(null).use { socket ->
                    socket.reuseAddress = true
                    socket.soTimeout = timeoutMillis
                    socket.bind(InetSocketAddress(LanRediscoveryPolicy.PORT))
                    NetworkInterface
                        .getNetworkInterfaces()
                        .toList()
                        .filter { network -> network.isUp && !network.isLoopback && network.supportsMulticast() }
                        .forEach { network ->
                            runCatching {
                                socket.joinGroup(InetSocketAddress(group, LanRediscoveryPolicy.PORT), network)
                            }
                        }
                    val buffer = ByteArray(2_048)
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.cancellableProbe { socket.receive(packet) }
                    val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    json.decodeFromString(LanAnnouncePayload.serializer(), payload)
                }
            } catch (_: SocketTimeoutException) {
                null
            } finally {
                runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
            }
        }
}

// Prefer only the configured overlay, keeping LAN and every other advertised fallback available.
internal fun DeviceProfile.authorizationUrls(preferRemote: Boolean): List<String> {
    val remote = vpnHost?.takeIf { preferRemote }
    val preferred = remote?.copy(port = remote.port ?: localHost.port ?: AegisLocalPorts.VISUAL_PROTOCOL)
    return (stableAdvertisedEndpoints() + advertisedEndpoints)
        .sortedBy {
            when {
                it.host == preferred -> 0
                it.kind == AdvertisedEndpointKind.Lan -> 1
                else -> 2
            }
        }.map { it.pairingUrl.trim().trimEnd('/') }
        .filter { it.isNotBlank() }
        .distinct()
}

// An advertised LAN entry can share the host but point to a different port.
private fun DeviceProfile.remoteAuthorizationUrl(): String? {
    val remote = vpnHost ?: return null
    val host = remote.host.trim().removeSurrounding("[", "]")
    val port = remote.port ?: AegisLocalPorts.VISUAL_PROTOCOL
    if (host.isBlank() || port !in 1..65_535) return null
    val uri = runCatching { URI("https", null, host, port, null, null, null) }.getOrNull() ?: return null
    return uri.takeIf { it.host?.removeSurrounding("[", "]") == host && it.port == port }?.toString()
}

internal const val AUTHORIZATION_FALLBACK_DELAY_MS = 120L

internal suspend fun firstLanAuthorization(
    urls: List<String>,
    register: suspend (String) -> LanRegisterResponse?,
): LanRegisterResponse? {
    if (urls.isEmpty()) return null
    if (urls.size == 1) {
        return runCatching { register(urls.single()) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
            ?.takeUnless { it.authorizationStatus == LanAuthorizationStatus.UNKNOWN }
    }
    // A revocation may already be queued behind a positive answer when the collector wakes up.
    val revoked = AtomicReference<LanRegisterResponse?>()
    val probes =
        channelFlow {
            val fallback = CompletableDeferred<Unit>()
            val timer =
                launch {
                    delay(AUTHORIZATION_FALLBACK_DELAY_MS)
                    fallback.complete(Unit)
                }
            urls.forEachIndexed { index, url ->
                launch {
                    if (index > 0) fallback.await()
                    val result = runCatching { register(url) }
                    val response = result.getOrNull()
                    if (response != null && response.authorizationStatus.marksHostUnlinked()) revoked.set(response)
                    if (index == 0 && result.needsFallback()) {
                        timer.cancel()
                        fallback.complete(Unit)
                    }
                    send(result)
                }
            }
        }
    val first =
        probes.firstOrNull { result ->
            val failure = result.exceptionOrNull()
            if (failure is CancellationException) throw failure
            val response = result.getOrNull()
            response != null && response.authorizationStatus != LanAuthorizationStatus.UNKNOWN
        }
    return revoked.get() ?: first?.getOrNull()
}

private fun Result<LanRegisterResponse?>.needsFallback(): Boolean {
    if (exceptionOrNull() is CancellationException) return false
    val status = getOrNull()?.authorizationStatus
    return status == null || status == LanAuthorizationStatus.UNKNOWN
}

/**
 * A rediscovery announce is dropped outright when it is our own echo, an
 * uninteresting host, or a pin mismatch that is final (anything other than
 * "the pin was not verified yet", which the pinned re-register resolves).
 */
private fun LanRediscoveryDecision.blocksRediscovery(): Boolean =
    when (this) {
        is LanRediscoveryDecision.PinMismatch -> !reason.contains("was not verified")

        is LanRediscoveryDecision.DropSelf,
        is LanRediscoveryDecision.Ignore,
        -> true

        else -> false
    }
