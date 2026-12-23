@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.ui.components.labelRes
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.android.wol.wakeDestinationOrNull
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.WakeOnLanCapability

@Composable
internal fun WakeAdapters(
    profile: DeviceProfile,
    busy: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val current = profile.wakeOnLanConfig
    val adapters = profile.availableWakeOnLanConfigs
    var expanded by remember(profile.id) { mutableStateOf(current?.wakeDestinationOrNull() == null) }
    if (adapters.isEmpty()) {
        if (current == null) Text(stringResource(R.string.wol_not_configured), color = OnyxColors.OnSurfaceVariant)
        return
    }
    Column(Modifier.fillMaxWidth().background(OnyxColors.ContainerLow, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp)) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (expanded) stringResource(R.string.wake_hide) else stringResource(R.string.wake_show, current?.adapterName ?: "Wake-on-LAN"),
                color = OnyxColors.Primary,
            )
        }
        if (!expanded) return@Column
        val help = if (adapters.any { it.wakeDestinationOrNull() != null }) R.string.wake_lan_hint else R.string.wol_not_configured
        Text(stringResource(help), color = OnyxColors.OnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Column(Modifier.selectableGroup().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            adapters.forEach { adapter ->
                val selected = adapter == current
                val usable = adapter.wakeDestinationOrNull() != null
                val status =
                    if (!usable && adapter.capability == WakeOnLanCapability.Supported) R.string.wake_invalid_adapter else adapter.capability.labelRes()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = selected,
                            enabled = !busy && usable,
                            role = Role.RadioButton,
                            onClick = { dispatch(AndroidHomeAction.SelectWakeOnLanAdapter(adapter)) },
                        ).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = selected, enabled = !busy && usable, onClick = null)
                    Column {
                        Text(adapter.adapterName ?: adapter.macAddress.value, color = if (selected) OnyxColors.Primary else OnyxColors.OnSurface)
                        Text(
                            "${adapter.broadcastAddress} · ${stringResource(status)}",
                            color = OnyxColors.OnSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
