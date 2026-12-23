@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.terminal.TerminalFrame

@Composable
internal fun TerminalHeader(
    connection: ConsoleConnection,
    frame: State<TerminalFrame>,
    host: String,
    fontSize: Int,
    onBack: () -> Unit,
    onSize: (Int) -> Unit,
    onExpand: () -> Unit,
    onFind: () -> Unit,
    onPaste: (String) -> Unit,
    onClear: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(OnyxColors.Background).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (connection == ConsoleConnection.Preparing) {
            Spacer(Modifier.size(width = 84.dp, height = 48.dp))
        } else {
            ConsoleAction(Icons.Outlined.ArrowBack, R.string.back, onClick = onBack)
            Icon(
                Icons.Outlined.Terminal,
                stringResource(R.string.screen_terminal_title),
                Modifier.size(36.dp).background(OnyxColors.Primary.copy(alpha = 0.12f), RoundedCornerShape(11.dp)).padding(7.dp),
                tint = OnyxColors.Primary,
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                host,
                style = LocalTextStyle.current.copy(color = LocalContentColor.current, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ConsoleStatus(connection)
        }
        if (connection == ConsoleConnection.Preparing) {
            Spacer(Modifier.width(144.dp))
            return@Row
        }
        ConsoleAction(Icons.Outlined.Search, R.string.console_find, onClick = onFind)
        ConsoleAction(Icons.Outlined.Fullscreen, R.string.visual_fullscreen, onClick = onExpand)
        Box {
            ConsoleAction(Icons.Outlined.MoreVert, R.string.console_actions) { menu = true }
            if (menu) ConsoleMenu(connection == ConsoleConnection.Connected, frame, fontSize, onSize, onPaste, onClear, onBack) { menu = false }
        }
    }
}

// One layout node keeps the same 48 dp touch target and button semantics on both toolbars.
@Composable
internal fun ConsoleAction(
    icon: ImageVector,
    label: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
    onClick: () -> Unit,
) {
    Icon(
        icon,
        stringResource(label),
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(12.dp),
        tint = tint,
    )
}

@Composable
private fun ConsoleStatus(connection: ConsoleConnection) {
    val connected = connection == ConsoleConnection.Connected
    val tint = if (connected) OnyxColors.Primary else OnyxColors.OnSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (connected) Icon(Icons.Outlined.Lock, null, Modifier.size(12.dp), tint = tint)
        BasicText(
            stringResource(connection.label),
            style = LocalTextStyle.current.copy(color = tint, fontSize = 11.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConsoleMenu(
    connected: Boolean,
    frame: State<TerminalFrame>,
    fontSize: Int,
    onSize: (Int) -> Unit,
    onPaste: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    dismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val hasOutput = frame.value.lines.isNotEmpty()
    DropdownMenu(expanded = true, onDismissRequest = dismiss, modifier = Modifier.background(OnyxColors.Container)) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.console_font), fontSize = 13.sp, color = OnyxColors.OnSurfaceVariant)
            FontButton("−", R.string.terminal_font_smaller, fontSize > 8) { onSize(fontSize - 1) }
            Text(fontSize.toString(), color = OnyxColors.Primary, fontWeight = FontWeight.SemiBold)
            FontButton("+", R.string.terminal_font_larger, fontSize < 22) { onSize(fontSize + 1) }
        }
        Divider(color = OnyxColors.Hairline)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.terminal_copy)) },
            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
            enabled = hasOutput,
            onClick = {
                dismiss()
                clipboard.setText(AnnotatedString(frame.value.plainText()))
                if (android.os.Build.VERSION.SDK_INT < 33) consoleToast(context, R.string.console_copied)
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.console_paste)) },
            leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) },
            enabled = connected,
            onClick = {
                dismiss()
                val text = clipboard.getText()?.text.orEmpty()
                when {
                    text.isEmpty() -> consoleToast(context, R.string.console_empty_clip)
                    text.encodeToByteArray().size > MAX_PASTE_BYTES -> consoleToast(context, R.string.console_paste_too_long)
                    else -> onPaste(text)
                }
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.terminal_clear)) },
            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
            enabled = hasOutput,
            onClick = {
                dismiss()
                onClear()
            },
        )
        Divider(color = OnyxColors.Hairline)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.terminal_disconnect), color = OnyxColors.Error) },
            leadingIcon = { Icon(Icons.Outlined.PowerSettingsNew, null, tint = OnyxColors.Error) },
            onClick = {
                dismiss()
                onBack()
            },
        )
    }
}

@Composable
private fun FontButton(
    symbol: String,
    resource: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(resource)
    IconButton(onClick = onClick, enabled = enabled) {
        Text(symbol, Modifier.clearAndSetSemantics { contentDescription = description }, fontSize = 20.sp)
    }
}

internal const val MAX_PASTE_BYTES = 64 * 1024

internal fun consoleToast(
    context: android.content.Context,
    label: Int,
) {
    android.widget.Toast
        .makeText(context, label, android.widget.Toast.LENGTH_SHORT)
        .show()
}
