package dev.aegis.remote.android.home

import dev.aegis.remote.android.routing.ipv4BytesOrNull
import dev.aegis.remote.core.model.AegisLocalPorts
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.HostAddress
import java.net.URI

data class DirectAccessDraft(
    val host: String = "",
    val connectionPort: String = AegisLocalPorts.VISUAL_PROTOCOL.toString(),
    val filePort: String = AegisLocalPorts.SSH.toString(),
) {
    internal val validHost = normalizedHostOrNull(host)
    internal val validConnectionPort = connectionPort.portOrNull()
    internal val validFilePort = filePort.portOrNull()
    internal val isValid get() = validHost != null && validConnectionPort != null && validFilePort != null

    fun applyTo(profile: DeviceProfile): DeviceProfile {
        val normalized = requireNotNull(validHost) { "Invalid address" }
        val port = checkNotNull(validConnectionPort) { "Invalid connection port" }
        val sshPort = checkNotNull(validFilePort) { "Invalid file port" }
        return profile.copy(vpnHost = HostAddress(normalized, port), remoteSshPort = sshPort, advertisedEndpoints = emptyList())
    }

    companion object {
        fun from(profile: DeviceProfile): DirectAccessDraft =
            DirectAccessDraft(
                host = profile.vpnHost?.host.orEmpty(),
                connectionPort = (profile.vpnHost?.port ?: AegisLocalPorts.VISUAL_PROTOCOL).toString(),
                filePort = (profile.remoteSshPort ?: profile.sshPort).toString(),
            )
    }
}

private fun String.portOrNull(): Int? = takeIf { length in 1..5 && all { it in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1..65535 }

private fun normalizedHostOrNull(raw: String): String? {
    val trimmed = raw.trim()
    val host = trimmed.removeSurrounding("[", "]")
    if (host != trimmed && ':' !in host) return null
    if (host.isEmpty() || host.any { it.isWhitespace() || it in "[]/\\@?#%" }) return null
    if (host.all { it in '0'..'9' || it == '.' }) return host.takeIf { it.ipv4BytesOrNull() != null }
    val authority = if (':' in host) "[$host]" else host
    val parsed = runCatching { URI("https://$authority").parseServerAuthority() }.getOrNull()
    return host.takeIf { parsed?.host != null }
}
