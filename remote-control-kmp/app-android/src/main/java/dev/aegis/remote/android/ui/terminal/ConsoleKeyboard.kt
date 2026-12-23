@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.terminal

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.KeyboardReturn
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Divider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.terminal.TerminalKeyStroke

internal fun requiresPasteConfirmation(text: String): Boolean = text.any { it == '\n' || it == '\r' || it == '\u001B' }

internal fun dispatchTerminalImeDelta(
    previous: String,
    next: String,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val shared = previous.commonPrefixWith(next).length
    val deleted = previous.codePointCount(shared, previous.length)
    if (deleted == 1) dispatch(AndroidHomeAction.SendTerminalKey(TerminalKeyStroke.Backspace))
    if (deleted > 1) dispatch(AndroidHomeAction.SendTerminalText("\u007F".repeat(deleted)))
    val inserted = next.substring(shared)
    if (inserted.isNotEmpty()) dispatch(AndroidHomeAction.SendTerminalText(inserted))
}

private val hardwareKeys =
    mapOf(
        KeyEvent.KEYCODE_DPAD_LEFT to TerminalKeyStroke.ArrowLeft,
        KeyEvent.KEYCODE_DPAD_RIGHT to TerminalKeyStroke.ArrowRight,
        KeyEvent.KEYCODE_DPAD_UP to TerminalKeyStroke.ArrowUp,
        KeyEvent.KEYCODE_DPAD_DOWN to TerminalKeyStroke.ArrowDown,
        KeyEvent.KEYCODE_TAB to TerminalKeyStroke.Tab,
        KeyEvent.KEYCODE_ENTER to TerminalKeyStroke.Enter,
        KeyEvent.KEYCODE_NUMPAD_ENTER to TerminalKeyStroke.Enter,
        KeyEvent.KEYCODE_ESCAPE to TerminalKeyStroke.Escape,
        KeyEvent.KEYCODE_DEL to TerminalKeyStroke.Backspace,
        KeyEvent.KEYCODE_MOVE_HOME to TerminalKeyStroke.Home,
        KeyEvent.KEYCODE_MOVE_END to TerminalKeyStroke.End,
    )

private val controlKeys =
    mapOf(
        KeyEvent.KEYCODE_C to TerminalKeyStroke.Interrupt,
        KeyEvent.KEYCODE_D to TerminalKeyStroke.EndOfFile,
        KeyEvent.KEYCODE_L to TerminalKeyStroke.ClearScreen,
    )

@Composable
internal fun ConsoleKeyboard(
    focus: FocusRequester,
    epoch: Long,
    connected: Boolean,
    onPaste: (String) -> Unit,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val buffer by rememberUpdatedState(remember(epoch) { mutableStateOf(IME_PREFIX) })
    val sendKey =
        remember(dispatch) {
            { key: TerminalKeyStroke ->
                buffer.value = IME_PREFIX
                dispatch(AndroidHomeAction.SendTerminalKey(key))
            }
        }
    // Let the list, IME and controls measure on separate frames during the SSH handshake.
    val stage = keyboardStage(connected)
    Box(Modifier.fillMaxWidth().background(OnyxColors.ContainerLow)) {
        if (stage != KeyboardStage.Reserved) ConsoleInput(focus, buffer, connected, onPaste, sendKey, dispatch)
        if (stage != KeyboardStage.Ready) {
            Box(Modifier.fillMaxWidth().height(57.dp))
            return@Box
        }
        // Enable the IME immediately. Update the shortcuts in the following
        // frame so their clickable nodes are not all changed with the field.
        var shortcutsReady by remember { mutableStateOf(connected) }
        LaunchedEffect(connected) {
            if (!connected) {
                shortcutsReady = false
            } else if (!shortcutsReady) {
                withFrameNanos { shortcutsReady = true }
            }
        }
        ConsoleShortcuts(focus, connected && shortcutsReady, sendKey)
    }
}

@Composable
private fun ConsoleShortcuts(
    focus: FocusRequester,
    connected: Boolean,
    sendKey: (TerminalKeyStroke) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val visible by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    var extra by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.graphicsLayer(alpha = if (connected) 1f else 0.45f)) {
        Divider(color = OnyxColors.Hairline)
        if (extra && connected) ExtraKeys(sendKey)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ConsoleAction(
                if (visible) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                if (visible) R.string.console_hide_ime else R.string.terminal_keyboard,
                enabled = connected,
                tint = OnyxColors.Primary,
            ) {
                if (visible) {
                    keyboard?.hide()
                } else {
                    focus.requestFocus()
                    keyboard?.show()
                }
            }
            PrimaryKeys(connected, sendKey)
            ConsoleAction(
                Icons.Outlined.MoreHoriz,
                R.string.console_extra,
                enabled = connected,
                tint = if (extra) OnyxColors.Primary else OnyxColors.OnSurface,
            ) { extra = !extra }
            ConsoleAction(
                Icons.Outlined.KeyboardReturn,
                R.string.console_return,
                enabled = connected,
                tint = OnyxColors.OnPrimary,
                modifier = Modifier.background(OnyxColors.Primary, RoundedCornerShape(14.dp)),
            ) { sendKey(TerminalKeyStroke.Enter) }
        }
    }
}

private enum class KeyboardStage { Reserved, Input, Ready }

@Composable
private fun keyboardStage(connected: Boolean): KeyboardStage {
    var stage by remember { mutableStateOf(if (connected) KeyboardStage.Ready else KeyboardStage.Reserved) }
    LaunchedEffect(Unit) {
        if (stage == KeyboardStage.Reserved) {
            withFrameNanos { stage = KeyboardStage.Input }
            withFrameNanos { stage = KeyboardStage.Ready }
        }
    }
    return if (connected) KeyboardStage.Ready else stage
}

// Keep IME edits local so composing a character does not rebuild the key rows.
@Composable
private fun ConsoleInput(
    focus: FocusRequester,
    buffer: MutableState<String>,
    connected: Boolean,
    onPaste: (String) -> Unit,
    sendKey: (TerminalKeyStroke) -> Unit,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val context = LocalContext.current
    var input by buffer
    BasicTextField(
        enabled = connected,
        value = TextFieldValue(input, TextRange(input.length)),
        onValueChange = { update ->
            val next = update.text
            when {
                next == input -> {
                    Unit
                }

                next.exceedsPasteLimit() -> {
                    consoleToast(context, R.string.console_paste_too_long)
                }

                requiresPasteConfirmation(next) -> {
                    onPaste(next.removePrefix(input).removePrefix(IME_PREFIX))
                    input = IME_PREFIX
                }

                else -> {
                    dispatchTerminalImeDelta(input, next, dispatch)
                    input = next.asKeyboardBuffer()
                }
            }
        },
        keyboardOptions = consoleKeyboardOptions,
        keyboardActions =
            remember(sendKey) {
                KeyboardActions(
                    onSend = { sendKey(TerminalKeyStroke.Enter) },
                    onGo = { sendKey(TerminalKeyStroke.Enter) },
                    onDone = { sendKey(TerminalKeyStroke.Enter) },
                )
            },
        textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Unspecified),
        modifier =
            Modifier.size(1.dp).focusRequester(focus).clearAndSetSemantics { }.onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val key = (if (native.isCtrlPressed) controlKeys else hardwareKeys)[native.keyCode]
                if (key != null && native.action == KeyEvent.ACTION_DOWN) sendKey(key)
                key != null
            },
    )
}

@Composable
private fun RowScope.PrimaryKeys(
    enabled: Boolean,
    send: (TerminalKeyStroke) -> Unit,
) {
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 414
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ConsoleKey("Ctrl+C", Modifier.weight(1.38f), R.string.console_interrupt, enabled = enabled) { send(TerminalKeyStroke.Interrupt) }
        ConsoleKey("Tab", modifier = Modifier.weight(1f), enabled = enabled) { send(TerminalKeyStroke.Tab) }
        ConsoleKey("↑", Modifier.weight(1f), R.string.console_previous_cmd, enabled = enabled) { send(TerminalKeyStroke.ArrowUp) }
        ConsoleKey("↓", Modifier.weight(1f), R.string.console_next_cmd, enabled = enabled) { send(TerminalKeyStroke.ArrowDown) }
        if (wide) ConsoleKey("Esc", modifier = Modifier.weight(1f), enabled = enabled) { send(TerminalKeyStroke.Escape) }
    }
}

@Composable
private fun ExtraKeys(send: (TerminalKeyStroke) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 414) ConsoleKey("Esc") { send(TerminalKeyStroke.Escape) }
        ConsoleKey("←", description = R.string.console_left) { send(TerminalKeyStroke.ArrowLeft) }
        ConsoleKey("→", description = R.string.console_right) { send(TerminalKeyStroke.ArrowRight) }
        ConsoleKey("Home") { send(TerminalKeyStroke.Home) }
        ConsoleKey("End") { send(TerminalKeyStroke.End) }
        ConsoleKey("Ctrl+L") { send(TerminalKeyStroke.ClearScreen) }
        ConsoleKey("Ctrl+D") { send(TerminalKeyStroke.EndOfFile) }
        ConsoleKey("⌫") { send(TerminalKeyStroke.Backspace) }
    }
}

@Composable
private fun ConsoleKey(
    label: String,
    modifier: Modifier = Modifier,
    description: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val meaning = description?.let { stringResource(it) } ?: label
    Box(
        modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 3.dp)
            .background(OnyxColors.ContainerHigh, RoundedCornerShape(12.dp))
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            Modifier.clearAndSetSemantics { contentDescription = meaning },
            style =
                LocalTextStyle.current.copy(
                    color = OnyxColors.OnSurface,
                    fontSize = if (label.length == 1) 19.sp else 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                ),
            maxLines = 1,
        )
    }
}

private val consoleKeyboardOptions = KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send)

private const val IME_PREFIX = "\u200B"

private fun String.asKeyboardBuffer(): String = if (isEmpty() || length > 64) IME_PREFIX else this

private fun String.exceedsPasteLimit(): Boolean = length > MAX_PASTE_BYTES / 3 && encodeToByteArray().size > MAX_PASTE_BYTES
