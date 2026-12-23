package dev.aegis.remote.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aegis.remote.desktop.agent.DesktopAgentState
import dev.aegis.remote.desktop.agent.DesktopWakeOnLanAdapter
import dev.aegis.remote.desktop.agent.RelayConfigurationMessageCode
import java.net.URI

internal fun relayStatusKey(state: DesktopAgentState): String =
    when {
        state.relayUrl.isNullOrBlank() -> "relay.not_configured"
        state.relayPaused -> "network.paused"
        state.relayConnected -> "relay.connected"
        state.relayConfigurationMessageCode == RelayConfigurationMessageCode.Reconnecting -> "network.reconnecting"
        state.relayConfigurationMessageCode == RelayConfigurationMessageCode.Connecting -> "network.connecting"
        else -> "relay.not_connected"
    }

internal fun wakeStatusKey(adapter: DesktopWakeOnLanAdapter): String =
    when {
        adapter.ready -> "network.wake.ready"
        adapter.unsupported -> "network.wake.unsupported"
        adapter.magicPacketEnabled == false -> "network.wake.disabled"
        !adapter.connected -> "network.wake.unplugged"
        !adapter.hasIpv4 -> "network.wake.noip"
        else -> "network.wake.unknown"
    }

private fun localRelay(url: String?): Boolean = runCatching { url?.let { URI(it).host?.lowercase() } }.getOrNull() in setOf("127.0.0.1", "localhost", "[::1]")

private fun relayHintKey(state: DesktopAgentState): String =
    when {
        localRelay(state.relayUrl) -> if (state.relayConnected || state.relayPaused) "network.local" else "network.local.offline"
        state.relayUrl != null && !state.relayConnected && !state.relayPaused -> "network.offline"
        else -> "network.optional"
    }

@Composable
internal fun NetworkSettings(
    state: DesktopAgentState,
    expanded: Boolean,
    toggleDetails: () -> Unit,
    setPaused: (Boolean) -> Unit,
    retry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NetworkLine(t("network.relay"), t(relayStatusKey(state)), state.relayConnected && !state.relayPaused)
        NetworkHint(t(relayHintKey(state)))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.relayUrl.isNullOrBlank()) {
                if (!state.relayPaused && !state.relayConnected) {
                    PillButton(t("network.retry"), retry, ButtonVariant.Primary, enabled = !state.relayConfigurationBusy)
                }
                PillButton(
                    t(if (state.relayPaused) "network.resume" else "network.pause"),
                    { setPaused(!state.relayPaused) },
                    ButtonVariant.Secondary,
                    enabled = !state.relayConfigurationBusy,
                )
            }
            TextButton(onClick = toggleDetails) {
                Text(t(if (expanded) "network.hide" else "direct.diagnostics"), color = Onyx.Primary)
            }
        }
        Divider(color = Onyx.OutlineVariant)
        NetworkLine(t("network.encryption"), t("network.required"), true)
        NetworkHint(t("network.encryption.body"))
        if (state.wakeOnLanAdapters.isNotEmpty()) {
            Divider(color = Onyx.OutlineVariant)
            Text("Wake-on-LAN", color = Onyx.OnSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            state.wakeOnLanAdapters.forEach { adapter ->
                NetworkLine(adapter.name, t(wakeStatusKey(adapter)), adapter.ready)
            }
            NetworkHint(t(if (state.wakeOnLanAdapters.any { it.ready }) "network.wake.grant" else "network.wake.help"))
        }
    }
}

@Composable
private fun NetworkLine(
    title: String,
    status: String,
    ready: Boolean,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f), color = Onyx.OnSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(status, color = if (ready) Onyx.Primary else Onyx.OnSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
private fun NetworkHint(message: String) {
    Text(message, color = Onyx.OnSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
}
