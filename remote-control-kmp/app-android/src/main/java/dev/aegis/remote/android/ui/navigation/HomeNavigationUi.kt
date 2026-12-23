@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.navigation

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.aegis.remote.android.MainActivity
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.AndroidHomeScreenMode
import dev.aegis.remote.android.home.AndroidHomeUiState
import dev.aegis.remote.android.selectLanguage
import dev.aegis.remote.android.selectedLanguage
import dev.aegis.remote.android.ui.components.EmptyActionCard
import dev.aegis.remote.android.ui.pairing.EditProfileForm
import dev.aegis.remote.android.ui.pairing.LocalPairingForm
import dev.aegis.remote.android.ui.profiles.ProfileDetail
import dev.aegis.remote.android.ui.profiles.ProfileList
import dev.aegis.remote.android.ui.relay.RelayScreen
import dev.aegis.remote.android.ui.remote.ClipboardScreen
import dev.aegis.remote.android.ui.remote.RemoteInputScreen
import dev.aegis.remote.android.ui.remote.VisualScreen
import dev.aegis.remote.android.ui.sftp.SftpScreen
import dev.aegis.remote.android.ui.terminal.TerminalScreen
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.model.DeviceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AndroidHomeScreen(
    state: AndroidHomeUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val selected = state.profiles.firstOrNull { it.id == state.selectedProfileId }
    val navigateBack = {
        when (state.screen) {
            AndroidHomeScreenMode.Terminal -> {
                dispatch(AndroidHomeAction.DisconnectTerminal)
            }

            AndroidHomeScreenMode.Visual -> {
                if (state.visual.fullscreen) {
                    dispatch(AndroidHomeAction.SetVisualFullscreen(false))
                } else {
                    dispatch(AndroidHomeAction.CloseVisual)
                }
            }

            AndroidHomeScreenMode.Sftp -> {
                dispatch(AndroidHomeAction.CloseSftp)
            }

            AndroidHomeScreenMode.RemoteInput -> {
                dispatch(AndroidHomeAction.CloseRemoteInput)
            }

            AndroidHomeScreenMode.Clipboard -> {
                dispatch(AndroidHomeAction.CloseClipboard)
            }

            AndroidHomeScreenMode.Relay -> {
                dispatch(AndroidHomeAction.CloseRelay)
            }

            AndroidHomeScreenMode.EditProfile -> {
                dispatch(selected?.let { AndroidHomeAction.SelectProfile(it.id) } ?: AndroidHomeAction.BackToList)
            }

            else -> {
                dispatch(AndroidHomeAction.BackToList)
            }
        }
    }

    BackHandler(enabled = state.screen != AndroidHomeScreenMode.List, onBack = navigateBack)
    Surface(modifier = Modifier.fillMaxSize(), color = OnyxColors.Background) {
        HomeScreenBody(state, selected, dispatch, navigateBack)
    }
}

@Composable
private fun HomeScreenBody(
    state: AndroidHomeUiState,
    selected: DeviceProfile?,
    dispatch: (AndroidHomeAction) -> Unit,
    navigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { HomePreferences(context) }
    LaunchedEffect(preferences) { preferences.loadTerminalSize() }
    if (state.screen == AndroidHomeScreenMode.Terminal) {
        TerminalScreen(state.terminal, dispatch, selected?.displayName.orEmpty(), preferences.terminalSize, preferences::saveTerminalSize)
        return
    }
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val immersiveVisual = state.screen == AndroidHomeScreenMode.Visual && state.visual.fullscreen
    if (immersiveVisual) {
        HomeScreenContent(state, selected, dispatch, preferences)
        return
    }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
        ) {
            AppHeader(
                title = state.screen.title(selected),
                subtitle = if (compact || state.screen == AndroidHomeScreenMode.List) null else state.screen.subtitle(),
                onBack = navigateBack.takeIf { state.screen != AndroidHomeScreenMode.List },
                preferences = preferences,
            )
            AnimatedContent(
                targetState = state.screen,
                modifier = Modifier.fillMaxWidth().weight(1f),
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val offset = if (forward) 24 else -24
                    (fadeIn(tween(220)) + slideInVertically(tween(260)) { offset })
                        .togetherWith(fadeOut(tween(140)))
                },
                label = "homeScreen",
            ) { screen ->
                HomeScreenContent(state.copy(screen = screen), selected, dispatch, preferences)
            }
        }
    }
}

@Composable
private fun HomeScreenContent(
    state: AndroidHomeUiState,
    selected: DeviceProfile?,
    dispatch: (AndroidHomeAction) -> Unit,
    preferences: HomePreferences,
) {
    when (state.screen) {
        AndroidHomeScreenMode.List -> {
            ProfileList(
                state.profiles,
                dispatch,
                state.errorMessage,
                presenceOf = state::presenceOf,
                showAddresses = preferences.showAddresses,
                recentFirst = preferences.recentFirst,
            )
        }

        AndroidHomeScreenMode.Detail -> {
            selected?.let {
                ProfileDetail(
                    profile = it,
                    diagnosticsVisible = state.routeDiagnosticsVisible,
                    routeTesting = state.routeTesting,
                    diagnostics = state.routeDiagnostics,
                    wakeOnLan = state.wakeOnLan,
                    sshHealth = state.sshHealth,
                    dispatch = dispatch,
                    presence = state.presenceOf(it.id),
                )
            } ?: UnavailableDeviceCard(dispatch)
        }

        AndroidHomeScreenMode.EditProfile -> {
            state.draft?.takeIf { it.editingProfileId == selected?.id }?.let {
                EditProfileForm(it, state.errorMessage, dispatch)
            } ?: UnavailableDeviceCard(dispatch)
        }

        AndroidHomeScreenMode.LocalPairing -> {
            LocalPairingForm(
                draft = state.localPairingDraft,
                busy = state.localPairingBusy,
                stage = state.localPairingStage,
                errorMessage = state.errorMessage,
                dispatch = dispatch,
            )
        }

        else -> {
            SessionScreenContent(state, selected, dispatch)
        }
    }
}

@Composable
private fun SessionScreenContent(
    state: AndroidHomeUiState,
    selected: DeviceProfile?,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    when (state.screen) {
        AndroidHomeScreenMode.Terminal -> Unit

        // The full-width console owns its header and IME insets.
        AndroidHomeScreenMode.Visual -> VisualScreen(state.visual, state.remoteInput, state.clipboard, dispatch)

        AndroidHomeScreenMode.Sftp -> SftpScreen(state.sftp, dispatch)

        AndroidHomeScreenMode.RemoteInput -> RemoteInputScreen(state.remoteInput, dispatch)

        AndroidHomeScreenMode.Clipboard -> ClipboardScreen(state.clipboard, dispatch)

        AndroidHomeScreenMode.Relay -> selected?.let { RelayScreen(it, state.relay, dispatch) } ?: UnavailableDeviceCard(dispatch)

        else -> UnavailableDeviceCard(dispatch)
    }
}

@Composable
private fun UnavailableDeviceCard(dispatch: (AndroidHomeAction) -> Unit) =
    EmptyActionCard(
        stringResource(R.string.device_unavailable_title),
        stringResource(R.string.device_unavailable_message),
        actionLabel = stringResource(R.string.back),
        onAction = { dispatch(AndroidHomeAction.BackToList) },
    )

@Composable
internal fun AndroidHomeScreenMode.title(profile: DeviceProfile?): String =
    when (this) {
        AndroidHomeScreenMode.List -> stringResource(R.string.screen_list_title)
        AndroidHomeScreenMode.Detail -> profile?.displayName ?: stringResource(R.string.screen_detail_fallback_title)
        AndroidHomeScreenMode.EditProfile -> stringResource(R.string.screen_edit_title)
        AndroidHomeScreenMode.LocalPairing -> stringResource(R.string.screen_pair_title)
        AndroidHomeScreenMode.Terminal -> stringResource(R.string.screen_terminal_title)
        AndroidHomeScreenMode.Visual -> stringResource(R.string.screen_visual_title)
        AndroidHomeScreenMode.Sftp -> stringResource(R.string.screen_files_title)
        AndroidHomeScreenMode.RemoteInput -> stringResource(R.string.screen_input_title)
        AndroidHomeScreenMode.Clipboard -> stringResource(R.string.screen_clipboard_title)
        AndroidHomeScreenMode.Relay -> stringResource(R.string.screen_relay_title)
    }

@Composable
internal fun AndroidHomeScreenMode.subtitle(): String =
    when (this) {
        AndroidHomeScreenMode.List -> stringResource(R.string.screen_list_subtitle)
        AndroidHomeScreenMode.Detail -> stringResource(R.string.screen_detail_subtitle)
        AndroidHomeScreenMode.EditProfile -> stringResource(R.string.screen_edit_subtitle)
        AndroidHomeScreenMode.LocalPairing -> stringResource(R.string.screen_pair_subtitle)
        AndroidHomeScreenMode.Terminal -> stringResource(R.string.screen_terminal_subtitle)
        AndroidHomeScreenMode.Visual -> stringResource(R.string.screen_visual_subtitle)
        AndroidHomeScreenMode.Sftp -> stringResource(R.string.screen_files_subtitle)
        AndroidHomeScreenMode.RemoteInput -> stringResource(R.string.screen_input_subtitle)
        AndroidHomeScreenMode.Clipboard -> stringResource(R.string.screen_clipboard_subtitle)
        AndroidHomeScreenMode.Relay -> stringResource(R.string.screen_relay_subtitle)
    }

@Composable
private fun AppHeader(
    title: String,
    subtitle: String?,
    onBack: (() -> Unit)?,
    preferences: HomePreferences,
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.back), tint = OnyxColors.OnSurface)
            }
        } else {
            Image(painterResource(R.drawable.aegis_icon_foreground), contentDescription = null, modifier = Modifier.size(48.dp))
        }
        Column(Modifier.weight(1f).padding(start = 6.dp, end = 4.dp)) {
            Text(
                title,
                color = OnyxColors.OnSurfaceStrong,
                style = if (onBack == null) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = OnyxColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onBack == null) {
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.home_settings), tint = OnyxColors.OnSurface)
            }
        }
    }
    if (showSettings && onBack == null) HomeSettingsDialog(preferences) { showSettings = false }
}

private class HomePreferences(
    context: Context,
) {
    private val store = context.getSharedPreferences("aegis-home", Context.MODE_PRIVATE)
    private val console = context.getSharedPreferences("console", Context.MODE_PRIVATE)
    private var sizeEdited = false
    var terminalSize by mutableIntStateOf(13)
        private set

    suspend fun loadTerminalSize() {
        val size = withContext(Dispatchers.IO) { console.getInt("font", 13).coerceIn(8, 22) }
        if (!sizeEdited) terminalSize = size
    }

    fun saveTerminalSize(size: Int) {
        sizeEdited = true
        terminalSize = size
        console.edit().putInt("font", size).apply()
    }

    var showAddresses by mutableStateOf(store.getBoolean("show-addresses", true))
        private set
    var recentFirst by mutableStateOf(store.getBoolean("recent-first", false))
        private set

    fun save(
        addresses: Boolean,
        recent: Boolean,
    ) {
        showAddresses = addresses
        recentFirst = recent
        store
            .edit()
            .putBoolean("show-addresses", addresses)
            .putBoolean("recent-first", recent)
            .apply()
    }
}

@Composable
private fun HomeSettingsDialog(
    preferences: HomePreferences,
    onClose: () -> Unit,
) {
    val activity = LocalContext.current as? MainActivity
    val currentLanguage = remember(activity) { activity?.selectedLanguage().orEmpty() }
    var language by rememberSaveable { mutableStateOf(currentLanguage) }
    var addresses by rememberSaveable { mutableStateOf(preferences.showAddresses) }
    var recent by rememberSaveable { mutableStateOf(preferences.recentFirst) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = OnyxColors.ContainerLow,
        title = { Text(stringResource(R.string.home_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.computers_section), color = OnyxColors.Primary, style = MaterialTheme.typography.labelMedium)
                HomeToggle(stringResource(R.string.home_show_addresses), addresses) { addresses = it }
                HomeToggle(stringResource(R.string.home_recent_first), recent) { recent = it }
                Text(
                    stringResource(R.string.language_dialog_title),
                    modifier = Modifier.padding(top = 16.dp),
                    color = OnyxColors.Primary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Column(Modifier.selectableGroup()) {
                    val options = listOf("" to R.string.language_system, "es" to R.string.language_spanish, "en" to R.string.language_english)
                    options.forEach { (tag, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(language == tag, role = Role.RadioButton, onClick = { language = tag })
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = language == tag, onClick = null)
                            Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    preferences.save(addresses, recent)
                    onClose()
                    if (language != currentLanguage) activity?.selectLanguage(language)
                },
            ) { Text(stringResource(R.string.save_changes)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun HomeToggle(
    label: String,
    value: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp), color = OnyxColors.OnSurface)
        Switch(checked = value, onCheckedChange = null)
    }
}
