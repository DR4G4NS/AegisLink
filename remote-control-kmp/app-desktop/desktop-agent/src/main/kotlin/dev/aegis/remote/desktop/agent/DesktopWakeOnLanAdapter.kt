package dev.aegis.remote.desktop.agent

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import dev.aegis.remote.core.model.WakeOnLanCapability
import dev.aegis.remote.core.model.WakeOnLanConfig
import kotlinx.serialization.Serializable
import java.util.UUID

/** Local presentation only. Neither adapter identifiers nor network addresses belong in UI state. */
@Serializable
data class DesktopWakeOnLanAdapter(
    val name: String,
    val connected: Boolean,
    val hasIpv4: Boolean,
    val magicPacketEnabled: Boolean?,
    val unsupported: Boolean,
    val ready: Boolean,
)

private const val NETWORK_CLASS = """SYSTEM\CurrentControlSet\Control\Class\{4D36E972-E325-11CE-BFC1-08002BE10318}"""
private const val DISABLED = "WOL-7204 MAGIC_PACKET_WAKE_DISABLED"
private const val NO_LINK = "WOL-7206 MAGIC_PACKET_ENABLED_NO_LINK"
private const val NO_ADDRESS = "WOL-7205 MAGIC_PACKET_ENABLED_NO_IPV4"

internal fun WakeOnLanConfig.desktopWakeAdapter(): DesktopWakeOnLanAdapter {
    val connected = adapterStatus.equals("Up", ignoreCase = true)
    val hasIpv4 = !ipAddress.isNullOrBlank() && ipAddress?.startsWith("169.254.") != true && prefixLength in 1..30
    val reason = capabilityReason.orEmpty()
    val enabled =
        when {
            capability == WakeOnLanCapability.Supported || reason == NO_LINK || reason == NO_ADDRESS -> true
            reason.startsWith(DISABLED) -> false
            else -> null
        }
    return DesktopWakeOnLanAdapter(
        name = adapterName.orEmpty(),
        connected = connected,
        hasIpv4 = hasIpv4,
        magicPacketEnabled = enabled,
        unsupported = capability == WakeOnLanCapability.Unsupported,
        ready = connected && hasIpv4 && capability == WakeOnLanCapability.Supported,
    )
}

/**
 * Portable builds can be using an older installed inspector. Only supplement failed observations,
 * never an explicit disabled/unsupported result. Never infer support from a vendor-specific flag.
 */
internal fun List<WakeOnLanConfig>.withWindowsWakeStatus(
    readDriverSettings: () -> Map<UUID, Boolean> = ::readWindowsMagicPacketSettings,
): List<WakeOnLanConfig> {
    val fallback by lazy { runCatching(readDriverSettings).getOrDefault(emptyMap()) }
    return map { adapter ->
        val observation = adapter.desktopWakeAdapter()
        val enabled =
            if (adapter.capability == WakeOnLanCapability.Unknown && adapter.capabilityReason?.startsWith("WOL-7203 ") == true) {
                adapter.adapterId?.adapterUuid()?.let { fallback[it] }
            } else {
                observation.magicPacketEnabled
            }
        when {
            enabled == null || observation.magicPacketEnabled == false -> adapter
            !enabled -> adapter.copy(capability = WakeOnLanCapability.Unknown, capabilityReason = DISABLED)
            !observation.connected -> adapter.copy(capability = WakeOnLanCapability.Unknown, capabilityReason = NO_LINK)
            !observation.hasIpv4 -> adapter.copy(capability = WakeOnLanCapability.Unknown, capabilityReason = NO_ADDRESS)
            else -> adapter.copy(capability = WakeOnLanCapability.Supported, capabilityReason = null)
        }
    }
}

private fun String.adapterUuid(): UUID? = runCatching { UUID.fromString(removeSurrounding("{", "}")) }.getOrNull()

private fun readWindowsMagicPacketSettings(): Map<UUID, Boolean> {
    val machine = WinReg.HKEY_LOCAL_MACHINE
    return Advapi32Util
        .registryGetKeys(machine, NETWORK_CLASS)
        .filter { it.length == 4 && it.all(Char::isDigit) }
        .mapNotNull { subkey ->
            val key = "$NETWORK_CLASS\\$subkey"
            runCatching {
                val id = Advapi32Util.registryGetStringValue(machine, key, "NetCfgInstanceId").adapterUuid() ?: return@mapNotNull null
                when (Advapi32Util.registryGetValue(machine, key, "*WakeOnMagicPacket")) {
                    "1", 1 -> id to true
                    "0", 0 -> id to false
                    else -> null
                }
            }.getOrNull()
        }.toMap()
}
