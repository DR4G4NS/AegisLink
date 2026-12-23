@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.HostPresence
import dev.aegis.remote.android.home.HostPresenceStatus
import dev.aegis.remote.android.home.SshHealthUiState
import dev.aegis.remote.android.home.WolUiState
import dev.aegis.remote.android.ui.components.DiagnosticsCard
import dev.aegis.remote.android.ui.components.OnyxButton
import dev.aegis.remote.android.ui.components.PresenceDot
import dev.aegis.remote.android.ui.components.label
import dev.aegis.remote.android.ui.components.localizedStatusMessage
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.android.wol.wakeDestinationOrNull
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.RouteDiagnostics

@Composable
internal fun ProfileList(
    profiles: List<DeviceProfile>,
    dispatch: (AndroidHomeAction) -> Unit,
    errorMessage: String? = null,
    presenceOf: (DeviceProfileId) -> HostPresence = { HostPresence() },
    showAddresses: Boolean = true,
    recentFirst: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val showSearch = profiles.size >= 4 || query.isNotEmpty()
    val addComputer = { dispatch(AndroidHomeAction.ShowLocalPairing) }
    val visible =
        remember(profiles, query, showAddresses, recentFirst) {
            val term = query.trim()
            val matches =
                profiles.filter {
                    it.displayName.contains(term, ignoreCase = true) ||
                        (showAddresses && it.localHost.host.contains(term, ignoreCase = true))
                }
            if (recentFirst) matches.sortedByDescending { it.lastConnectedAtEpochMillis } else matches
        }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            item {
                Text(
                    message.localizedStatusMessage(),
                    color = OnyxColors.Error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
        if (profiles.isEmpty()) {
            item { PairingHeroCard(addComputer) }
        } else {
            item {
                val online = profiles.count { presenceOf(it.id).status == HostPresenceStatus.Online }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.computers_section),
                        color = OnyxColors.OnSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.home_online_count, online, profiles.size),
                        color = if (online > 0) OnyxColors.Primary else OnyxColors.OnSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.End,
                    )
                    if (showSearch) {
                        IconButton(onClick = addComputer) {
                            Icon(
                                Icons.Outlined.QrCodeScanner,
                                contentDescription = stringResource(R.string.screen_pair_title),
                                tint = OnyxColors.Primary,
                            )
                        }
                    }
                }
            }
            if (showSearch) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.home_search)) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.sftp_clear_search))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (visible.isEmpty()) {
                item { Text(stringResource(R.string.home_no_match), color = OnyxColors.OnSurfaceVariant) }
            }
            items(visible, key = { it.id.value }) { profile ->
                ProfileCard(
                    profile = profile,
                    presence = presenceOf(profile.id),
                    showAddress = showAddresses,
                    onClick = { dispatch(AndroidHomeAction.SelectProfile(profile.id)) },
                )
            }
            if (!showSearch) {
                item {
                    OnyxButton(
                        label = stringResource(R.string.screen_pair_title),
                        icon = Icons.Outlined.QrCodeScanner,
                        onClick = addComputer,
                        primary = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun PairingHeroCard(onScan: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OnyxColors.ContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.size(48.dp).background(OnyxColors.PrimaryContainer, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Computer, contentDescription = null, tint = OnyxColors.OnPrimaryContainer)
            }
            Text(
                stringResource(R.string.pairing_hero_title),
                color = OnyxColors.OnSurfaceStrong,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.pairing_hero_message),
                color = OnyxColors.OnSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            OnyxButton(stringResource(R.string.scan_qr), Icons.Outlined.QrCodeScanner, onClick = onScan, primary = true)
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ProfileCard(
    profile: DeviceProfile,
    onClick: () -> Unit,
    presence: HostPresence = HostPresence(),
    showAddress: Boolean = true,
) {
    val online = presence.status == HostPresenceStatus.Online
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = OnyxColors.ContainerLow),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier.size(44.dp).background(
                        if (online) OnyxColors.PrimaryContainer else OnyxColors.ContainerHigh,
                        RoundedCornerShape(14.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Computer, contentDescription = null, tint = if (online) OnyxColors.OnPrimaryContainer else OnyxColors.OnSurface)
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    profile.displayName,
                    color = OnyxColors.OnSurfaceStrong,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showAddress) {
                    Text(
                        profile.localHost.host,
                        color = OnyxColors.OnSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PresenceDot(presence.status)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        presence.label(),
                        color = presence.labelColor(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = OnyxColors.OnSurfaceVariant)
        }
    }
}

@Composable
internal fun HostPresence.labelColor(): Color =
    when (status) {
        HostPresenceStatus.Online -> OnyxColors.Primary
        HostPresenceStatus.Offline -> OnyxColors.Error
        HostPresenceStatus.Unknown -> OnyxColors.OnSurfaceVariant
    }

@Composable
internal fun DeviceProfile.readinessLabel(): String =
    when {
        localProtocolTokenRef != null && credentialsRef != null -> stringResource(R.string.device_linked_ssh)
        localProtocolTokenRef != null -> stringResource(R.string.device_linked)
        credentialsRef != null -> stringResource(R.string.device_ssh_ready)
        else -> stringResource(R.string.device_setup_pending)
    }

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
internal fun ProfileDetail(
    profile: DeviceProfile,
    diagnosticsVisible: Boolean,
    routeTesting: Boolean,
    diagnostics: RouteDiagnostics?,
    wakeOnLan: WolUiState,
    sshHealth: SshHealthUiState,
    dispatch: (AndroidHomeAction) -> Unit,
    presence: HostPresence = HostPresence(),
) {
    val sshReady = profile.credentialsRef != null && profile.hostKeyFingerprint != null && profile.username.isNotBlank()
    var confirmDelete by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { DeviceSummaryCard(profile, presence) }
        item {
            Text(
                stringResource(R.string.actions_section),
                color = OnyxColors.OnSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
            )
        }
        item {
            DeviceActionCard(
                stringResource(R.string.action_screen),
                stringResource(if (profile.permissions.input) R.string.action_screen_detail else R.string.home_view_only),
                Icons.Outlined.DesktopWindows,
                enabled = profile.permissions.visual,
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            ) { dispatch(AndroidHomeAction.PrepareVisualSession) }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DeviceActionCard(
                    stringResource(R.string.action_terminal),
                    stringResource(if (sshReady) R.string.action_open_ssh else R.string.action_configure_ssh),
                    Icons.Outlined.Terminal,
                    enabled = profile.permissions.terminal,
                    modifier = Modifier.weight(1f),
                ) {
                    dispatch(if (sshReady) AndroidHomeAction.StartTerminal else AndroidHomeAction.EditSelectedProfile)
                }
                DeviceActionCard(
                    stringResource(R.string.action_files),
                    stringResource(if (sshReady) R.string.action_explore_sftp else R.string.action_configure_ssh),
                    Icons.Outlined.FolderOpen,
                    enabled = profile.permissions.sftp,
                    modifier = Modifier.weight(1f),
                ) {
                    dispatch(if (sshReady) AndroidHomeAction.StartSftp else AndroidHomeAction.EditSelectedProfile)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DeviceActionCard(
                    stringResource(R.string.action_clipboard),
                    stringResource(R.string.action_share_text),
                    Icons.Outlined.ContentPaste,
                    enabled = profile.permissions.clipboard,
                    modifier = Modifier.weight(1f),
                ) { dispatch(AndroidHomeAction.ShowClipboard) }
                DeviceActionCard(
                    stringResource(R.string.action_power_on),
                    stringResource(
                        when {
                            wakeOnLan.sending && wakeOnLan.packetSent -> R.string.wake_wait
                            wakeOnLan.sending -> R.string.action_sending
                            !profile.permissions.wakeOnLan -> R.string.wake_no_permission
                            profile.wakeOnLanConfig?.wakeDestinationOrNull() == null -> R.string.wake_not_ready
                            else -> R.string.wol_action_detail
                        },
                    ),
                    Icons.Outlined.PowerSettingsNew,
                    enabled = profile.permissions.wakeOnLan && profile.wakeOnLanConfig?.wakeDestinationOrNull() != null && !wakeOnLan.busy,
                    modifier = Modifier.weight(1f),
                ) { dispatch(AndroidHomeAction.SendWakeOnLan) }
            }
        }
        wakeOnLan.message?.let { message ->
            item {
                InfoBanner(
                    stringResource(R.string.action_power_on),
                    message,
                    Icons.Outlined.PowerSettingsNew,
                    error = wakeOnLan.error,
                )
            }
        }
        if (profile.permissions.wakeOnLan) {
            item { WakeAdapters(profile, wakeOnLan.busy, dispatch) }
        } else {
            item {
                Text(
                    stringResource(R.string.wake_setup_help),
                    color = OnyxColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (!sshReady && (profile.permissions.terminal || profile.permissions.sftp)) {
            item {
                InfoBanner(
                    title = stringResource(R.string.ssh_feature_title),
                    message = stringResource(R.string.ssh_feature_message),
                    icon = Icons.Outlined.Lock,
                )
            }
        }
        if (sshReady && profile.permissions.terminal && profile.permissions.sftp) {
            item {
                val subtitle =
                    when {
                        sshHealth.checking -> {
                            stringResource(R.string.ssh_check_running)
                        }

                        sshHealth.healthy == false -> {
                            stringResource(R.string.ssh_check_retry, sshHealth.message ?: stringResource(R.string.ssh_health_failed))
                        }

                        else -> {
                            sshHealth.message ?: stringResource(R.string.ssh_health_idle)
                        }
                    }
                SettingsActionRow(
                    stringResource(R.string.ssh_health_title),
                    subtitle,
                    Icons.Outlined.AssignmentTurnedIn,
                    enabled = !sshHealth.checking,
                    retry = sshHealth.healthy == false,
                ) {
                    dispatch(AndroidHomeAction.CheckSshHealth)
                }
            }
        }
        item {
            Text(
                stringResource(R.string.home_connection_settings),
                color = OnyxColors.OnSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
            )
        }
        item {
            SettingsActionRow(
                stringResource(R.string.remote_access),
                profile.vpnHost?.host ?: stringResource(R.string.relay_stun_turn),
                Icons.Outlined.SettingsEthernet,
            ) {
                dispatch(AndroidHomeAction.ShowRelay)
            }
        }
        item {
            SettingsActionRow(
                stringResource(R.string.edit_computer),
                stringResource(R.string.network_ssh_permissions),
                Icons.Outlined.Edit,
            ) {
                dispatch(AndroidHomeAction.EditSelectedProfile)
            }
        }
        item {
            OnyxButton(
                label = stringResource(if (routeTesting) R.string.checking_routes else R.string.check_connection),
                icon = Icons.Outlined.Lan,
                enabled = !routeTesting,
                primary = false,
                onClick = { dispatch(AndroidHomeAction.TestRoutes) },
            )
        }
        if (diagnosticsVisible) item { DiagnosticsCard(profile, diagnostics, routeTesting) }
        item {
            Button(
                onClick = { confirmDelete = true },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = OnyxColors.Error,
                    ),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.delete_computer))
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = OnyxColors.ContainerHigh,
            title = { Text(stringResource(R.string.delete_computer_title, profile.displayName), color = OnyxColors.OnSurfaceStrong) },
            text = { Text(stringResource(R.string.delete_computer_message), color = OnyxColors.OnSurfaceVariant) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        dispatch(AndroidHomeAction.DeleteProfile(profile.id))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ErrorContainer),
                ) { Text(stringResource(R.string.delete), color = OnyxColors.OnSurfaceStrong) }
            },
            dismissButton = {
                Button(
                    onClick = { confirmDelete = false },
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHighest),
                ) { Text(stringResource(R.string.cancel), color = OnyxColors.OnSurface) }
            },
        )
    }
}

@Composable
internal fun DeviceSummaryCard(
    profile: DeviceProfile,
    presence: HostPresence = HostPresence(),
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = OnyxColors.ContainerLow),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(OnyxColors.ContainerHigh, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Computer, contentDescription = null, tint = OnyxColors.Primary) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile.localHost.host, color = OnyxColors.OnSurface, fontFamily = FontFamily.Monospace)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PresenceDot(presence.status)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${presence.label()} · ${profile.readinessLabel()}",
                        color = OnyxColors.OnSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DeviceActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val container = if (primary && enabled) OnyxColors.PrimaryContainer else OnyxColors.ContainerLow
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(container)
                .border(1.dp, if (primary && enabled) OnyxColors.PrimaryContainer else OnyxColors.Hairline, RoundedCornerShape(14.dp))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) OnyxColors.Primary else OnyxColors.Outline,
        )
        Text(
            title,
            color = if (enabled) OnyxColors.OnSurfaceStrong else OnyxColors.Outline,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            subtitle,
            color =
                when {
                    !enabled -> OnyxColors.Outline
                    primary -> OnyxColors.OnPrimaryContainer
                    else -> OnyxColors.OnSurfaceVariant
                },
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    enabled: Boolean = true,
    retry: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(OnyxColors.ContainerLow)
                .border(1.dp, OnyxColors.Hairline, RoundedCornerShape(14.dp))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = OnyxColors.OnSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = OnyxColors.OnSurface, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = if (retry) OnyxColors.Warning else OnyxColors.OnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (enabled) {
            Icon(
                if (retry) Icons.Outlined.Refresh else Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = if (retry) OnyxColors.Primary else OnyxColors.Outline,
            )
        }
    }
}

@Composable
internal fun InfoBanner(
    title: String,
    message: String,
    icon: ImageVector,
    error: Boolean = false,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, OnyxColors.Hairline, RoundedCornerShape(14.dp))
                .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = if (error) OnyxColors.Error else OnyxColors.Primary)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = OnyxColors.OnSurface, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(message, color = if (error) OnyxColors.Error else OnyxColors.OnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
