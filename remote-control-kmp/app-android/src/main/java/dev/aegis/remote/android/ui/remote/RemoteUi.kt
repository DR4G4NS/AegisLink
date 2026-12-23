@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.remote

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.ClipboardUiState
import dev.aegis.remote.android.home.RemoteInputUiState
import dev.aegis.remote.android.home.VisualUiState
import dev.aegis.remote.android.ui.components.UserFacingStatusKind
import dev.aegis.remote.android.ui.components.labelRes
import dev.aegis.remote.android.ui.components.onyxSwitchColors
import dev.aegis.remote.android.ui.components.userFacingStatusKind
import dev.aegis.remote.android.ui.profiles.InfoBanner
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.input.KeyCode
import dev.aegis.remote.core.input.MouseButtonType
import dev.aegis.remote.core.model.QualityMode
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable
internal fun RemoteInputScreen(
    remoteInput: RemoteInputUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = OnyxColors.ContainerLow),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.input_active),
                    color = OnyxColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    stringResource(R.string.input_active_message),
                    color = OnyxColors.OnSurface,
                    fontSize = 13.sp,
                )
                remoteInput.message?.let {
                    Text(actionFeedback(it, remoteInput.busy), color = OnyxColors.OnSurfaceVariant, fontSize = 13.sp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = remoteInput.x,
                onValueChange = { dispatch(AndroidHomeAction.UpdateRemoteInputX(it)) },
                label = { Text(stringResource(R.string.position_x)) },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = remoteInput.y,
                onValueChange = { dispatch(AndroidHomeAction.UpdateRemoteInputY(it)) },
                label = { Text(stringResource(R.string.position_y)) },
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = remoteInput.monitorId,
            onValueChange = { dispatch(AndroidHomeAction.UpdateRemoteInputMonitorId(it)) },
            label = { Text(stringResource(R.string.monitor)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { dispatch(AndroidHomeAction.PrepareMouseMovePayload) },
            enabled = !remoteInput.busy,
            colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.move_pointer), color = OnyxColors.OnSurface)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { dispatch(AndroidHomeAction.PrepareLeftMouseDownPayload) },
                enabled = !remoteInput.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.press), color = OnyxColors.OnSurface)
            }
            Button(
                onClick = { dispatch(AndroidHomeAction.PrepareLeftMouseUpPayload) },
                enabled = !remoteInput.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.release), color = OnyxColors.OnSurface)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { dispatch(AndroidHomeAction.PrepareScrollUpPayload) },
                enabled = !remoteInput.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.scroll_up), color = OnyxColors.OnSurface)
            }
            Button(
                onClick = { dispatch(AndroidHomeAction.PrepareScrollDownPayload) },
                enabled = !remoteInput.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.scroll_down), color = OnyxColors.OnSurface)
            }
        }
        OutlinedTextField(
            value = remoteInput.text,
            onValueChange = { dispatch(AndroidHomeAction.UpdateRemoteInputText(it)) },
            label = { Text(stringResource(R.string.type_on_pc)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { dispatch(AndroidHomeAction.PrepareTextInputPayload) },
            enabled = !remoteInput.busy,
            colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.send_text), color = OnyxColors.OnSurface)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyPayloadButton(stringResource(R.string.enter_key), KeyCode.Enter, true, remoteInput.busy, dispatch, Modifier.weight(1f))
            KeyPayloadButton(stringResource(R.string.release_enter), KeyCode.Enter, false, remoteInput.busy, dispatch, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyPayloadButton(
                stringResource(R.string.backspace_key),
                KeyCode.Backspace,
                null,
                remoteInput.busy,
                dispatch,
                Modifier.weight(1f),
            )
            KeyPayloadButton(
                stringResource(R.string.escape_key),
                KeyCode.Escape,
                null,
                remoteInput.busy,
                dispatch,
                Modifier.weight(1f),
            )
        }
        Button(
            onClick = { dispatch(AndroidHomeAction.CloseRemoteInput) },
            colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.back_to_computer), color = OnyxColors.Error)
        }
    }
}

@Composable
internal fun KeyPayloadButton(
    label: String,
    key: KeyCode,
    pressed: Boolean?,
    busy: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = {
            dispatch(
                pressed?.let { AndroidHomeAction.PrepareKeyPayload(key, it) }
                    ?: AndroidHomeAction.PrepareKeyTap(key),
            )
        },
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Text(label, color = OnyxColors.OnSurface)
    }
}

@Composable
internal fun ClipboardScreen(
    clipboard: ClipboardUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier
                .fillMaxSize()
                .imePadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Lock,
                contentDescription = null,
                tint = OnyxColors.Primary,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.privacy_section),
                    color = OnyxColors.OnSurface,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    stringResource(R.string.clipboard_privacy_message),
                    color = OnyxColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
        }
        Divider(color = OnyxColors.Hairline)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.clipboard_auto_sync), color = OnyxColors.OnSurface, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(if (clipboard.automaticSyncEnabled) R.string.clipboard_watching else R.string.disabled),
                    color = OnyxColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = clipboard.automaticSyncEnabled,
                onCheckedChange = { dispatch(AndroidHomeAction.SetAutomaticClipboardSync(it)) },
                colors = onyxSwitchColors(),
            )
        }
        clipboard.lastAutomaticSyncText?.let {
            Text(stringResource(R.string.clipboard_last_sync, it.take(48)), color = OnyxColors.OnSurfaceVariant, fontSize = 12.sp)
        }
        clipboard.message?.let {
            Text(actionFeedback(it, clipboard.busy), color = OnyxColors.OnSurfaceVariant, fontSize = 13.sp)
        }
        OutlinedTextField(
            value = clipboard.text,
            onValueChange = { dispatch(AndroidHomeAction.UpdateClipboardText(it)) },
            label = { Text(stringResource(R.string.clipboard_text)) },
            minLines = 6,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { dispatch(AndroidHomeAction.ReadLocalClipboard) },
                enabled = !clipboard.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.clipboard_read_phone), color = OnyxColors.OnSurface)
            }
            Button(
                onClick = { dispatch(AndroidHomeAction.WriteLocalClipboard) },
                enabled = !clipboard.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.clipboard_copy_phone), color = OnyxColors.OnSurface)
            }
        }
        Button(
            onClick = { dispatch(AndroidHomeAction.PrepareClipboardDataChannelPayload) },
            enabled = !clipboard.busy,
            colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.clipboard_send_pc), color = OnyxColors.OnSurface)
        }
    }
}

private enum class VisualPanel {
    Trackpad,
    Keyboard,
    Clipboard,
    Status,
}

@Composable
internal fun VisualScreen(
    visual: VisualUiState,
    remoteInput: RemoteInputUiState,
    clipboard: ClipboardUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val precise = visual.precisePointer
    val status = viewerStatus(visual)
    val canControl = visual.streaming && visual.inputEnabled
    if (visual.fullscreen) {
        ImmersiveVisualScreen(status, canControl, remoteInput, precise, dispatch)
        return
    }
    var panel by rememberSaveable { mutableStateOf(VisualPanel.Trackpad) }
    RemoteViewport(dispatch) {
        Column(modifier = Modifier.fillMaxSize()) {
            ConnectionStrip(status, precise, panel == VisualPanel.Trackpad && canControl) {
                dispatch(AndroidHomeAction.TogglePointerPrecision)
            }
            RemoteControlTabs(selected = panel, onSelected = { panel = it })
            Divider(color = OnyxColors.Hairline)
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    panel == VisualPanel.Status -> {
                        VisualStatusPanel(visual, status, dispatch)
                    }

                    panel == VisualPanel.Clipboard -> {
                        VisualClipboardPanel(visual.streaming && visual.clipboardEnabled, clipboard, dispatch)
                    }

                    !visual.streaming -> {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
                            ViewerSummary(status)
                            if (!visual.busy && !status.pending) ReconnectButton(false, dispatch)
                        }
                    }

                    !visual.inputEnabled -> {
                        InfoBanner(
                            stringResource(R.string.visual_input_disabled_title),
                            stringResource(R.string.visual_input_disabled_body),
                            Icons.Outlined.Lock,
                        )
                    }

                    panel == VisualPanel.Trackpad -> {
                        TrackpadCard(canControl, Modifier.fillMaxSize(), precise, dispatch)
                    }

                    else -> {
                        VisualKeyboardPanel(canControl, remoteInput, dispatch)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteViewport(
    dispatch: (AndroidHomeAction) -> Unit,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 580.dp && maxWidth > maxHeight
        val width = if (wide) maxWidth * 0.48f else maxWidth
        val height = if (wide) maxHeight else minOf(maxWidth * 9f / 16f, maxHeight * 0.4f)
        Box(Modifier.width(width).height(height)) {
            VisualRenderer(dispatch)
            IconButton(
                onClick = { dispatch(AndroidHomeAction.SetVisualFullscreen(true)) },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(OnyxColors.ContainerLow, RoundedCornerShape(12.dp)),
            ) {
                Icon(Icons.Outlined.Fullscreen, contentDescription = stringResource(R.string.visual_fullscreen), tint = OnyxColors.OnSurfaceStrong)
            }
        }
        val inset = if (wide) Modifier.padding(start = width + 12.dp) else Modifier.padding(top = height)
        Box(Modifier.fillMaxSize().then(inset)) { controls() }
    }
}

@Composable
@Suppress("LongMethod") // Fullscreen chrome, lifecycle, keyboard, and input share one immersive state owner.
private fun ImmersiveVisualScreen(
    status: ViewerStatus,
    enabled: Boolean,
    remoteInput: RemoteInputUiState,
    precise: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val activity = LocalContext.current as? Activity
    val view = LocalView.current
    var keyboardVisible by rememberSaveable(enabled) { mutableStateOf(false) }
    var dragLocked by rememberDragLock(enabled, dispatch)
    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(FULLSCREEN_CHROME_TIMEOUT_MILLIS)
        chromeVisible = false
    }
    DisposableEffect(activity, view) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            // A recreated Activity can already report the forced landscape orientation.
            // Return to the manifest default so the user's rotation preference applies.
            if (activity?.isChangingConfigurations == false) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                VisualRenderer(dispatch)
                TrackpadSurface(
                    enabled = enabled,
                    dragLocked = dragLocked,
                    precise = precise,
                    modifier = Modifier.fillMaxSize(),
                    transparent = true,
                    dispatch = dispatch,
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = chromeVisible,
                    modifier = Modifier.align(Alignment.TopCenter),
                    enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
                    exit = fadeOut(tween(220)) + slideOutVertically(tween(260)) { -it },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(OnyxColors.Background.copy(alpha = 0.94f))
                                .statusBarsPadding()
                                .padding(start = 64.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.screen_visual_title), color = OnyxColors.OnSurfaceStrong, style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(OnyxColors.ContainerLow)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(status.title),
                                    color = OnyxColors.Primary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (status.live) {
                                    Text(
                                        stringResource(status.quality),
                                        color = OnyxColors.OnSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                IconButton(
                    onClick = { dispatch(AndroidHomeAction.SetVisualFullscreen(false)) },
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(12.dp)
                            .background(OnyxColors.Background.copy(alpha = 0.76f), RoundedCornerShape(14.dp)),
                ) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.visual_exit_fullscreen), tint = OnyxColors.OnSurfaceStrong)
                }
            }
            if (!enabled) return@Column
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) dock@{
                AnimatedVisibility(
                    visible = keyboardVisible,
                    enter = fadeIn(tween(160)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(180)),
                ) {
                    RemoteTextField(remoteInput, enabled, dispatch, singleLine = true)
                }
                // Keep the video visible while the landscape keyboard takes up most of the screen.
                if (keyboardVisible && WindowInsets.ime.getBottom(LocalDensity.current) > 0) return@dock
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(OnyxColors.ContainerLow.copy(alpha = 0.96f), RoundedCornerShape(24.dp))
                            .border(1.dp, OnyxColors.Hairline, RoundedCornerShape(24.dp))
                            .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FullscreenDockButton(
                        stringResource(R.string.visual_tab_trackpad),
                        Icons.Outlined.TouchApp,
                        active = !keyboardVisible,
                        modifier = Modifier.weight(1f),
                    ) { keyboardVisible = false }
                    FullscreenDockDivider()
                    FullscreenDockButton(
                        stringResource(R.string.visual_tab_keyboard),
                        Icons.Outlined.Keyboard,
                        active = keyboardVisible,
                        modifier = Modifier.weight(1f),
                    ) { keyboardVisible = !keyboardVisible }
                    FullscreenDockDivider()
                    FullscreenDockButton(
                        stringResource(R.string.trackpad_left_click),
                        Icons.Outlined.Mouse,
                        enabled = !dragLocked,
                        modifier = Modifier.weight(1f),
                    ) { dispatch(AndroidHomeAction.TrackpadClick(MouseButtonType.Left)) }
                    FullscreenDockDivider()
                    FullscreenDockButton(
                        stringResource(if (dragLocked) R.string.trackpad_release_drag else R.string.trackpad_drag),
                        Icons.Outlined.TouchApp,
                        active = dragLocked,
                        modifier = Modifier.weight(1f),
                    ) {
                        dragLocked = !dragLocked
                        dispatch(AndroidHomeAction.TrackpadSetButton(MouseButtonType.Left, dragLocked))
                    }
                    FullscreenDockDivider()
                    FullscreenDockButton(
                        stringResource(R.string.trackpad_right_click),
                        Icons.Outlined.Mouse,
                        enabled = !dragLocked,
                        modifier = Modifier.weight(1f),
                    ) { dispatch(AndroidHomeAction.TrackpadClick(MouseButtonType.Right)) }
                }
            }
        }
    }
}

private const val FULLSCREEN_CHROME_TIMEOUT_MILLIS = 3_000L

@Composable
private fun FullscreenDockButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (active) OnyxColors.PrimaryContainer else Color.Transparent,
                contentColor = if (active) OnyxColors.OnPrimaryContainer else OnyxColors.OnSurface,
            ),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FullscreenDockDivider() {
    Divider(color = OnyxColors.OutlineVariant, modifier = Modifier.height(30.dp).width(1.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionStrip(
    status: ViewerStatus,
    precise: Boolean,
    showPrecision: Boolean,
    togglePrecision: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (status.live) OnyxColors.Primary else OnyxColors.OnSurfaceVariant
        Box(Modifier.size(7.dp).background(color, RoundedCornerShape(50)))
        Text(
            stringResource(status.title),
            color = color,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            if (status.live) stringResource(status.quality) else "",
            modifier = Modifier.weight(1f),
            color = OnyxColors.OnSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showPrecision) {
            FilterChip(
                selected = precise,
                onClick = togglePrecision,
                label = { Text(stringResource(R.string.trackpad_precision), fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Outlined.Mouse, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
    }
}

@Composable
private fun RemoteControlTabs(
    selected: VisualPanel,
    onSelected: (VisualPanel) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        VisualPanel.entries.forEach { item ->
            val label =
                when (item) {
                    VisualPanel.Trackpad -> stringResource(R.string.visual_tab_trackpad)
                    VisualPanel.Keyboard -> stringResource(R.string.visual_tab_keyboard)
                    VisualPanel.Clipboard -> stringResource(R.string.visual_tab_clipboard)
                    VisualPanel.Status -> stringResource(R.string.visual_tab_status)
                }
            val icon =
                when (item) {
                    VisualPanel.Trackpad -> Icons.Outlined.Mouse
                    VisualPanel.Keyboard -> Icons.Outlined.Keyboard
                    VisualPanel.Clipboard -> Icons.Outlined.ContentPaste
                    VisualPanel.Status -> Icons.Outlined.Visibility
                }
            val active = item == selected
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelected(item) })
                        .padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = if (active) OnyxColors.Primary else OnyxColors.OnSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    color = if (active) OnyxColors.Primary else OnyxColors.OnSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (active) OnyxColors.Primary else Color.Transparent))
            }
        }
    }
}

@Composable
private fun VisualKeyboardPanel(
    enabled: Boolean,
    remoteInput: RemoteInputUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RemoteTextField(remoteInput, enabled, dispatch)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VisualKeyTapButton(stringResource(R.string.escape_key), KeyCode.Escape, enabled, dispatch)
            VisualKeyTapButton(stringResource(R.string.tab_key), KeyCode.Tab, enabled, dispatch)
            VisualKeyTapButton(stringResource(R.string.backspace_key), KeyCode.Backspace, enabled, dispatch)
            VisualKeyTapButton(stringResource(R.string.enter_key), KeyCode.Enter, enabled, dispatch)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VisualKeyTapButton(stringResource(R.string.arrow_left), KeyCode.ArrowLeft, enabled, dispatch, Icons.Outlined.ArrowBack)
            VisualKeyTapButton(stringResource(R.string.arrow_up), KeyCode.ArrowUp, enabled, dispatch, Icons.Outlined.ArrowUpward)
            VisualKeyTapButton(stringResource(R.string.arrow_down), KeyCode.ArrowDown, enabled, dispatch, Icons.Outlined.ArrowDownward)
            VisualKeyTapButton(stringResource(R.string.arrow_right), KeyCode.ArrowRight, enabled, dispatch, Icons.Outlined.ArrowForward)
        }
        remoteInput.message?.let { Text(actionFeedback(it, remoteInput.busy), color = OnyxColors.OnSurfaceVariant, fontSize = 12.sp) }
    }
}

@Composable
private fun RemoteTextField(
    remoteInput: RemoteInputUiState,
    enabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    singleLine: Boolean = false,
) {
    val canSend = enabled && !remoteInput.busy && remoteInput.text.isNotEmpty()
    OutlinedTextField(
        value = remoteInput.text,
        onValueChange = { dispatch(AndroidHomeAction.UpdateRemoteInputText(it)) },
        placeholder = { Text(stringResource(R.string.type_on_pc)) },
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { if (canSend) dispatch(AndroidHomeAction.SendVisualText) }),
        trailingIcon = {
            IconButton(onClick = { dispatch(AndroidHomeAction.SendVisualText) }, enabled = canSend) {
                Icon(Icons.Outlined.Send, contentDescription = stringResource(R.string.send_text))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun VisualClipboardPanel(
    enabled: Boolean,
    clipboard: ClipboardUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = clipboard.text,
            onValueChange = { dispatch(AndroidHomeAction.UpdateClipboardText(it)) },
            label = { Text(stringResource(R.string.clipboard_text)) },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { dispatch(AndroidHomeAction.ReadLocalClipboard) },
                enabled = !clipboard.busy,
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.Container, contentColor = OnyxColors.OnSurface),
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.clipboard_read_phone)) }
            Button(
                onClick = { dispatch(AndroidHomeAction.PrepareClipboardDataChannelPayload) },
                enabled = enabled && !clipboard.busy && clipboard.text.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer, contentColor = OnyxColors.OnPrimaryContainer),
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.clipboard_send_pc)) }
        }
        clipboard.message?.let { Text(actionFeedback(it, clipboard.busy), color = OnyxColors.OnSurfaceVariant, fontSize = 12.sp) }
    }
}

@Composable
private fun actionFeedback(
    message: String,
    busy: Boolean,
): String {
    if (busy) return stringResource(R.string.status_loading)
    val incoming =
        when (message) {
            stringResource(R.string.clipboard_received) -> R.string.clipboard_received
            stringResource(R.string.clipboard_blocked) -> R.string.clipboard_blocked
            stringResource(R.string.clipboard_confirm) -> R.string.clipboard_confirm
            else -> null
        }
    if (incoming != null) return stringResource(incoming)
    return stringResource(remember(message) { remoteActionNotice(message) }.resource())
}

private fun RemoteActionNotice.resource(): Int =
    when (this) {
        RemoteActionNotice.Sent -> R.string.viewer_sent
        RemoteActionNotice.StartSession -> R.string.viewer_need_session
        RemoteActionNotice.Permission -> R.string.status_permission_denied
        RemoteActionNotice.Blocked -> R.string.clipboard_blocked
        RemoteActionNotice.Confirmation -> R.string.status_confirmation_required
        RemoteActionNotice.Empty -> R.string.viewer_empty
        RemoteActionNotice.Completed -> R.string.status_completed
        RemoteActionNotice.Unavailable -> R.string.viewer_action_failed
    }

private data class ViewerStatus(
    val title: Int,
    val detail: Int,
    val quality: Int,
    val live: Boolean,
    val pending: Boolean = false,
    val connection: Int = R.string.visual_connection,
)

@Composable
private fun viewerRestriction(
    kind: UserFacingStatusKind?,
    message: String?,
): Int? =
    when {
        kind == UserFacingStatusKind.ProtocolMismatch || message == stringResource(R.string.status_protocol_mismatch) -> R.string.status_protocol_mismatch
        kind == UserFacingStatusKind.PermissionDenied || message == stringResource(R.string.status_permission_denied) -> R.string.status_permission_denied
        kind == UserFacingStatusKind.Blocked -> R.string.status_blocked
        else -> null
    }

@Composable
private fun connectionLabel(route: String?): Int =
    when (route) {
        stringResource(R.string.route_lan) -> R.string.route_lan
        stringResource(R.string.route_vpn) -> R.string.viewer_remote
        stringResource(R.string.route_stun_direct) -> R.string.route_stun_direct
        stringResource(R.string.route_turn_relay), stringResource(R.string.route_reverse_relay) -> R.string.route_turn_relay
        else -> R.string.visual_connection
    }

@Composable
private fun viewerStatus(visual: VisualUiState): ViewerStatus {
    val quality = visual.qualityMode.labelRes()
    val state = visual.videoState
    val message = visual.message
    val kind = remember(message) { message?.let(::userFacingStatusKind) }
    val reason = viewerRestriction(kind, message)
    return when {
        visual.streaming -> {
            ViewerStatus(R.string.visual_streaming, reason ?: activeDetail(visual), quality, true, connection = connectionLabel(visual.route))
        }

        reason != null -> {
            ViewerStatus(R.string.viewer_paused, reason, quality, false)
        }

        kind == UserFacingStatusKind.WaitingApproval || message == stringResource(R.string.status_waiting_approval) -> {
            ViewerStatus(R.string.visual_waiting, R.string.status_waiting_approval, quality, false, pending = true)
        }

        state == "Reconnecting" || state == stringResource(R.string.status_reconnecting) -> {
            ViewerStatus(R.string.status_reconnecting, R.string.visual_ice_recovering, quality, false, pending = true)
        }

        visual.busy || state == stringResource(R.string.status_preparing) || message == stringResource(R.string.visual_preparing) -> {
            ViewerStatus(R.string.viewer_connecting, R.string.visual_preparing, quality, false, pending = true)
        }

        else -> {
            ViewerStatus(R.string.viewer_paused, R.string.viewer_offline_help, quality, false)
        }
    }
}

@Composable
private fun activeDetail(visual: VisualUiState): Int =
    when (visual.message) {
        stringResource(R.string.visual_quality_failed) -> {
            R.string.visual_quality_failed
        }

        stringResource(R.string.visual_turn_refresh_failed) -> {
            R.string.visual_turn_refresh_failed
        }

        stringResource(R.string.visual_ice_recovering) -> {
            R.string.visual_ice_recovering
        }

        stringResource(R.string.visual_adaptive_applied) -> {
            R.string.visual_adaptive_applied
        }

        else -> {
            when {
                visual.videoState == "Control error" -> R.string.viewer_action_failed
                visual.inputEnabled && visual.clipboardEnabled -> R.string.viewer_access_full
                visual.inputEnabled -> R.string.viewer_access_control
                visual.clipboardEnabled -> R.string.viewer_access_clipboard
                else -> R.string.viewer_access_view
            }
        }
    }

@Composable
private fun ViewerSummary(status: ViewerStatus) {
    Row(
        modifier = Modifier.fillMaxWidth().background(OnyxColors.ContainerLow, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Outlined.DesktopWindows,
            contentDescription = null,
            tint = if (status.live) OnyxColors.Primary else OnyxColors.OnSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(status.connection), color = OnyxColors.OnSurfaceStrong, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(status.detail), color = OnyxColors.OnSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
private fun VisualStatusPanel(
    visual: VisualUiState,
    status: ViewerStatus,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val adjustable = visual.streaming && !visual.qualityChanging
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ViewerSummary(status)
        if (visual.streaming) {
            Text(stringResource(R.string.visual_quality_section), color = OnyxColors.OnSurface, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QualityMode.entries.forEach { mode ->
                    val selected = mode == visual.qualityMode
                    FilterChip(
                        selected = selected,
                        onClick = { dispatch(AndroidHomeAction.SetStreamingQuality(mode)) },
                        enabled = adjustable,
                        label = { Text(stringResource(mode.labelRes())) },
                        leadingIcon =
                            if (selected) {
                                { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            },
                    )
                }
            }
            Text(
                stringResource(if (visual.qualityChanging) R.string.status_refreshing else visual.qualityMode.hintRes()),
                color = OnyxColors.OnSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (visual.monitorOptions.size > 1) {
                Text(stringResource(R.string.visual_monitors), color = OnyxColors.OnSurface, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    visual.monitorOptions.forEachIndexed { index, monitor ->
                        val label = if (monitor.primary) R.string.viewer_main_screen else R.string.viewer_screen
                        FilterChip(
                            selected = visual.selectedMonitorId == monitor.id,
                            onClick = { dispatch(AndroidHomeAction.SelectVisualMonitor(monitor.id)) },
                            enabled = adjustable,
                            label = { Text(stringResource(label, index + 1)) },
                        )
                    }
                }
            }
        }
        ReconnectButton(visual.busy, dispatch)
        Button(
            onClick = { dispatch(AndroidHomeAction.CloseVisual) },
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = OnyxColors.Error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.visual_close)) }
    }
}

private fun QualityMode.hintRes(): Int =
    when (this) {
        QualityMode.LowLatency -> R.string.viewer_quality_motion
        QualityMode.Balanced -> R.string.viewer_quality_balanced
        QualityMode.QualityFirst -> R.string.viewer_quality_detail
        QualityMode.BatterySaver -> R.string.viewer_quality_battery
        QualityMode.RelaySaver -> R.string.viewer_quality_data
    }

@Composable
private fun ReconnectButton(
    busy: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    Button(
        onClick = { dispatch(AndroidHomeAction.PrepareVisualSession) },
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer, contentColor = OnyxColors.OnPrimaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(if (busy) R.string.viewer_connecting else R.string.visual_reconnect)) }
}

@Composable
private fun rememberDragLock(
    enabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
): MutableState<Boolean> {
    val locked = remember(enabled) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(locked, lifecycle) {
        fun release() {
            if (locked.value) {
                locked.value = false
                dispatch(AndroidHomeAction.TrackpadSetButton(MouseButtonType.Left, pressed = false))
            }
        }

        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) release()
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            release()
        }
    }
    return locked
}

@Composable
private fun TrackpadCard(
    enabled: Boolean,
    modifier: Modifier,
    precise: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    var dragLocked by rememberDragLock(enabled, dispatch)
    Column(
        modifier = modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TrackpadSurface(
            enabled = enabled,
            dragLocked = dragLocked,
            precise = precise,
            modifier = Modifier.fillMaxWidth().weight(1f),
            dispatch = dispatch,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackpadButton(
                label = stringResource(R.string.trackpad_left_click),
                enabled = enabled && !dragLocked,
                active = false,
                modifier = Modifier.weight(1f),
            ) {
                dispatch(AndroidHomeAction.TrackpadClick(MouseButtonType.Left))
            }
            TrackpadButton(
                label =
                    stringResource(
                        if (dragLocked) R.string.trackpad_release_drag else R.string.trackpad_drag,
                    ),
                enabled = enabled,
                active = dragLocked,
                modifier = Modifier.weight(1f),
            ) {
                dragLocked = !dragLocked
                dispatch(AndroidHomeAction.TrackpadSetButton(MouseButtonType.Left, dragLocked))
            }
            TrackpadButton(
                label = stringResource(R.string.trackpad_right_click),
                enabled = enabled && !dragLocked,
                active = false,
                modifier = Modifier.weight(1f),
            ) {
                dispatch(AndroidHomeAction.TrackpadClick(MouseButtonType.Right))
            }
        }
    }
}

@Composable
private fun TrackpadSurface(
    enabled: Boolean,
    dragLocked: Boolean,
    precise: Boolean,
    modifier: Modifier = Modifier,
    transparent: Boolean = false,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    BoxWithConstraints(
        modifier =
            modifier
                .then(
                    if (transparent) {
                        Modifier
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF101512))
                            .border(
                                1.dp,
                                if (enabled) OnyxColors.Primary.copy(alpha = 0.45f) else OnyxColors.OutlineVariant,
                                RoundedCornerShape(14.dp),
                            )
                    },
                ).pointerInput(enabled, dragLocked, precise) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val gesture = TrackpadGesture(down.position, viewConfiguration.touchSlop, precise)
                        dispatch(AndroidHomeAction.ResetTrackpadGesture)
                        while (true) {
                            val changes = awaitPointerEvent().changes
                            if (changes.size !in 1..2 || changes.any { it.isConsumed }) return@awaitEachGesture
                            val first = changes.first()
                            val elapsed = first.uptimeMillis - down.uptimeMillis
                            gesture.move(first.position, changes.getOrNull(1)?.position, elapsed)?.let(dispatch)
                            changes.forEach { it.consume() }
                            // Stop at the first lift. awaitEachGesture waits for the remaining finger.
                            if (changes.any { !it.pressed }) {
                                val longPress = elapsed >= viewConfiguration.longPressTimeoutMillis
                                gesture.tap(dragLocked, longPress)?.let(dispatch)
                                break
                            }
                        }
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        if (!transparent && maxHeight >= 116.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Outlined.Mouse,
                    contentDescription = null,
                    tint = if (enabled) OnyxColors.Primary else OnyxColors.Outline,
                    modifier = Modifier.size(30.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(trackpadHint(dragLocked, precise)),
                    color = OnyxColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
    }
}

private fun trackpadHint(
    dragLocked: Boolean,
    precise: Boolean,
): Int =
    when {
        dragLocked -> R.string.trackpad_drag_hint
        precise -> R.string.trackpad_precision_hint
        else -> R.string.trackpad_hint
    }

@Composable
private fun TrackpadButton(
    label: String,
    enabled: Boolean,
    active: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (active) OnyxColors.PrimaryContainer else OnyxColors.ContainerHigh,
                contentColor = OnyxColors.OnSurface,
            ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(label, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun RowScope.VisualKeyTapButton(
    label: String,
    key: KeyCode,
    enabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    icon: ImageVector? = null,
) {
    Button(
        onClick = { dispatch(AndroidHomeAction.VisualKeyTap(key)) },
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHigh, contentColor = OnyxColors.OnSurface),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.weight(if (key == KeyCode.Backspace) 1.45f else 1f).heightIn(min = 48.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        } else {
            Text(label, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun VisualRenderer(dispatch: (AndroidHomeAction) -> Unit) {
    val eglBase = remember { EglBase.create() }
    val rendererRef = remember { arrayOfNulls<SurfaceViewRenderer>(1) }
    // SurfaceViewRenderer only honors SCALE_ASPECT_FIT when it can self-measure.
    // Compose measures AndroidView with exact constraints, which makes the
    // renderer crop the video to fill the view instead. Track the incoming
    // frame aspect ratio and size the view to match it so the full remote
    // screen stays visible (letterboxed).
    var frameAspect by remember { mutableStateOf(0f) }
    DisposableEffect(Unit) {
        onDispose {
            rendererRef[0]?.let { renderer ->
                dispatch(AndroidHomeAction.DetachVisualRenderer(renderer))
                renderer.release()
                rendererRef[0] = null
            }
            eglBase.release()
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = if (frameAspect > 0f) Modifier.aspectRatio(frameAspect) else Modifier.fillMaxSize(),
        ) {
            AndroidView(
                factory = { context ->
                    SurfaceViewRenderer(context).apply {
                        init(
                            eglBase.eglBaseContext,
                            object : RendererCommon.RendererEvents {
                                override fun onFirstFrameRendered() = Unit

                                override fun onFrameResolutionChanged(
                                    videoWidth: Int,
                                    videoHeight: Int,
                                    rotation: Int,
                                ) {
                                    val rotated = rotation == 90 || rotation == 270
                                    val width = if (rotated) videoHeight else videoWidth
                                    val height = if (rotated) videoWidth else videoHeight
                                    if (width > 0 && height > 0) {
                                        frameAspect = width.toFloat() / height.toFloat()
                                    }
                                }
                            },
                        )
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                        setEnableHardwareScaler(true)
                        rendererRef[0] = this
                        dispatch(AndroidHomeAction.AttachVisualRenderer(this))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
