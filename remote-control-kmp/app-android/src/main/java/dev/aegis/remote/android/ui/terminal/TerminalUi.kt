@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.terminal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.TerminalUiState
import dev.aegis.remote.android.ui.theme.OnyxColors

@Composable
internal fun TerminalScreen(
    terminal: TerminalUiState,
    dispatch: (AndroidHomeAction) -> Unit,
    host: String,
    fontSize: Int,
    onSize: (Int) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var search by remember { mutableStateOf<String?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    var paste by remember(terminal.connectionEpoch, terminal.connected) { mutableStateOf<String?>(null) }
    val disconnect = { dispatch(AndroidHomeAction.DisconnectTerminal) }
    val exitLayer = consoleBackTarget(search != null, expanded, terminal.connected)
    val leave = {
        when (exitLayer) {
            ConsoleExit.Search -> search = null
            ConsoleExit.Fullscreen -> expanded = false
            ConsoleExit.Confirm -> confirmExit = true
            ConsoleExit.Close -> disconnect()
        }
    }
    val stage = consoleStage(terminal.connecting)
    BackHandler(onBack = leave)
    Column(Modifier.fillMaxSize().background(OnyxColors.Surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (!expanded && search == null) {
            TerminalHeader(
                terminal.connectionStatus(stage != ConsoleStage.Status),
                rememberUpdatedState(terminal.frame),
                host,
                fontSize,
                leave,
                onSize = onSize,
                onExpand = { expanded = true },
                onFind = { search = "" },
                onPaste = { text ->
                    if (requiresPasteConfirmation(text)) paste = text else dispatch(AndroidHomeAction.SendTerminalText(text))
                },
                onClear = { dispatch(AndroidHomeAction.ClearTerminalOutput) },
            )
            Divider(color = OnyxColors.Hairline)
        }
        if (stage != ConsoleStage.Ready) return@Column
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ConsoleViewport(
                terminal,
                fontSize,
                search,
                onSearch = { search = it },
                onKeyboard = {
                    focus.requestFocus()
                    keyboard?.show()
                },
                dispatch = dispatch,
            )
            if (exitLayer == ConsoleExit.Fullscreen) {
                IconButton(
                    onClick = { expanded = false },
                    modifier = Modifier.align(Alignment.TopEnd).background(OnyxColors.Container.copy(alpha = 0.85f), RoundedCornerShape(16.dp)),
                ) { Icon(Icons.Outlined.FullscreenExit, stringResource(R.string.visual_exit_fullscreen)) }
            }
        }
        if (terminal.showNotice()) {
            ConsoleNotice(terminal) { dispatch(AndroidHomeAction.StartTerminal) }
        }
        if (terminal.showKeyboardBar(search)) {
            ConsoleKeyboard(focus, terminal.connectionEpoch, terminal.connected, { paste = it }, dispatch)
        }
    }
    if (confirmExit) {
        ConsoleDialog(
            stringResource(R.string.console_close_title),
            stringResource(R.string.console_close_hint, host),
            R.string.terminal_disconnect,
            onDismiss = { confirmExit = false },
            onConfirm = {
                confirmExit = false
                disconnect()
            },
        )
    }
    paste?.let { text ->
        ConsoleDialog(
            stringResource(R.string.console_paste_confirm),
            stringResource(R.string.console_paste_warning),
            R.string.console_paste,
            onDismiss = { paste = null },
            onConfirm = {
                paste = null
                dispatch(AndroidHomeAction.SendTerminalText(text))
            },
        )
    }
}

private enum class ConsoleStage { Status, Toolbar, Ready }

// The first frame disposes the PC list. Paint the host and status there, then
// build the controls separately from the lazy list. SSH runs independently.
@Composable
private fun consoleStage(connecting: Boolean): ConsoleStage {
    var stage by remember { mutableStateOf(if (connecting) ConsoleStage.Status else ConsoleStage.Ready) }
    LaunchedEffect(Unit) {
        if (stage == ConsoleStage.Status) {
            withFrameNanos { stage = ConsoleStage.Toolbar }
            withFrameNanos { stage = ConsoleStage.Ready }
        }
    }
    return if (connecting) stage else ConsoleStage.Ready
}

@Composable
private fun ConsoleDialog(
    title: String,
    message: String,
    action: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OnyxColors.Container,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(action)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = OnyxColors.OnSurfaceVariant) } },
    )
}

private enum class ConsoleExit { Search, Fullscreen, Confirm, Close }

private fun consoleBackTarget(
    search: Boolean,
    expanded: Boolean,
    connected: Boolean,
): ConsoleExit =
    when {
        search -> ConsoleExit.Search
        expanded -> ConsoleExit.Fullscreen
        connected -> ConsoleExit.Confirm
        else -> ConsoleExit.Close
    }

private fun TerminalUiState.showKeyboardBar(search: String?) = search == null && (connected || connecting)

private fun TerminalUiState.showNotice() = (!connected && !connecting) || notice != null

@Composable
private fun ConsoleNotice(
    terminal: TerminalUiState,
    onRetry: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(OnyxColors.ContainerLow).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            terminal.notice ?: stringResource(R.string.terminal_connecting),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = OnyxColors.OnSurfaceVariant,
        )
        if (!terminal.connecting && !terminal.connected) {
            Button(onClick = onRetry) { Text(stringResource(R.string.console_retry)) }
        }
    }
}
