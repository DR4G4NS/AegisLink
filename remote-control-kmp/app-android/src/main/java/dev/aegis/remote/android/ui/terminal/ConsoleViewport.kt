@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.TerminalUiState
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.terminal.TerminalFrame
import dev.aegis.remote.core.terminal.TerminalLine
import dev.aegis.remote.core.terminal.TerminalViewportMetrics
import dev.aegis.remote.core.terminal.TerminalViewportSizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

@Composable
internal fun ConsoleViewport(
    terminal: TerminalUiState,
    fontSize: Int,
    search: String?,
    onSearch: (String?) -> Unit,
    onKeyboard: () -> Unit,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val fonts = LocalFontFamilyResolver.current
    LaunchedEffect(fonts) {
        withContext(Dispatchers.IO) { fonts.preload(consoleFont) }
    }
    val frame = terminal.frame
    val style = consoleTextStyle(fontSize)
    val scroll = rememberLazyListState()
    var following by remember(terminal.connectionEpoch, terminal.clearEpoch) { mutableStateOf(true) }
    val viewport = remember { mutableStateOf(IntSize.Zero) }
    val matches = if (search.isNullOrBlank()) emptyList() else remember(search, frame.lines) { consoleMatches(frame, search) }
    var offset by remember(search) { mutableIntStateOf(0) }
    val selected = matches.getOrNull(offset.coerceAtMost(matches.lastIndex))
    ResizeConsole(terminal.connectionEpoch, viewport, fontSize, dispatch)
    FollowConsole(scroll, frame.firstLine, frame.lines.lastIndex, search, selected, viewport, following) { following = it }
    val typing = terminal.connected && search == null
    Column(Modifier.fillMaxSize()) {
        if (search != null) {
            ConsoleSearch(search, onSearch, matches.size, offset) { step ->
                if (matches.isNotEmpty()) offset = (offset + step + matches.size) % matches.size
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .onSizeChanged { viewport.value = it }
                .clickable(
                    enabled = typing,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.terminal_keyboard),
                    onClick = onKeyboard,
                ),
        ) {
            if (frame.lines.isEmpty()) {
                Text(
                    stringResource(if (terminal.connected) R.string.console_open_hint else R.string.terminal_empty),
                    color = OnyxColors.Outline,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = scroll,
                ) {
                    items(frame.lines.size, key = { frame.firstLine + it }) { row ->
                        val cursor = if (typing && row == frame.cursorRow) frame.cursorColumn else -1
                        ConsoleRow(frame.lines[row], cursor, style, search.orEmpty(), row == selected)
                    }
                }
            }
            if (!following && search == null) {
                Button(onClick = { following = true }, modifier = Modifier.align(Alignment.BottomEnd)) {
                    Icon(Icons.Outlined.ArrowDownward, stringResource(R.string.terminal_follow), Modifier.size(16.dp))
                    Text(stringResource(R.string.console_bottom), Modifier.padding(start = 6.dp), fontSize = 12.sp)
                }
            }
        }
    }
}

internal fun consoleMatches(
    frame: TerminalFrame,
    query: String?,
): List<Int> = if (query.isNullOrBlank()) emptyList() else frame.lines.indices.filter { frame.lines[it].text.contains(query, ignoreCase = true) }

@Composable
private fun ConsoleSearch(
    query: String,
    onChange: (String?) -> Unit,
    total: Int,
    offset: Int,
    onMove: (Int) -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().background(OnyxColors.ContainerLow), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(null) }) { Icon(Icons.Outlined.Close, stringResource(R.string.console_end_search)) }
        BasicTextField(
            value = query,
            onValueChange = { onChange(it.take(128)) },
            singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = OnyxColors.OnSurfaceStrong),
            cursorBrush = SolidColor(OnyxColors.Primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onMove(1) }),
            decorationBox = { input ->
                if (query.isEmpty()) Text(stringResource(R.string.console_find), fontSize = 14.sp, color = OnyxColors.Outline)
                input()
            },
        )
        if (query.isNotEmpty()) Text("${minOf(offset + 1, total)}/$total", color = OnyxColors.Primary, fontSize = 13.sp)
        IconButton(onClick = { onMove(-1) }, enabled = total > 1) {
            Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.console_previous))
        }
        IconButton(onClick = { onMove(1) }, enabled = total > 1) {
            Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.console_next))
        }
    }
}

private const val LINE_HEIGHT = 1.43f
private val consoleFont = FontFamily(Font(R.font.jetbrains_mono_nerd_font))

@Composable
private fun consoleTextStyle(fontSize: Int): TextStyle {
    val base = LocalTextStyle.current
    return remember(base, fontSize) {
        base.copy(
            color = OnyxColors.OnSurface,
            fontFamily = consoleFont,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * LINE_HEIGHT).sp,
            letterSpacing = 0.sp,
        )
    }
}

@Composable
private fun ConsoleRow(
    line: TerminalLine,
    cursor: Int,
    style: TextStyle,
    query: String,
    selected: Boolean,
) {
    val output = remember(line, cursor, query, selected) { line.consoleText(cursor, query, selected) }
    BasicText(output, style = style)
}

internal fun TerminalLine.consoleText(
    cursor: Int,
    query: String,
    selected: Boolean,
): AnnotatedString {
    val source = text
    val firstMatch = if (query.isBlank()) -1 else source.indexOf(query, ignoreCase = true)
    if (cursor < 0 && firstMatch < 0 && colors.isEmpty()) return AnnotatedString(source)
    return buildAnnotatedString {
        append(source)
        for (run in colors) addStyle(SpanStyle(color = consoleColor(run.index)), run.start, run.end)
        if (cursor >= 0) {
            if (cursor >= length) append(" ".repeat(cursor - length + 1))
            addStyle(cursorStyle, cursor, cursor + 1)
        }
        var index = firstMatch
        while (index >= 0) {
            addStyle(if (selected) selectedStyle else matchStyle, index, index + query.length)
            index = source.indexOf(query, index + query.length, ignoreCase = true)
        }
    }
}

private val cursorStyle = SpanStyle(background = OnyxColors.Primary, color = OnyxColors.OnPrimary)
private val selectedStyle = SpanStyle(background = OnyxColors.Warning, color = OnyxColors.Background)
private val matchStyle = SpanStyle(background = OnyxColors.Primary, color = OnyxColors.Background)

private val consolePalette =
    listOf(
        0xFF848D89,
        0xFFFF817B,
        0xFF77DDA2,
        0xFFE8C774,
        0xFF83AAFF,
        0xFFD5A1FF,
        0xFF76D5D7,
        0xFFD6DED9,
        0xFFA4ACA7,
        0xFFFFAAA4,
        0xFF9CF4C0,
        0xFFFCE593,
        0xFFA5C8FF,
        0xFFE9BCFF,
        0xFFA2F2F0,
        0xFFFFFFFF,
    ).map { Color(it) }

private fun consoleColor(index: Int): Color {
    if (index < 16) return consolePalette[index]
    if (index >= 232) {
        val shade = (8 + (index - 232) * 10).coerceAtLeast(96)
        return Color(shade, shade, shade)
    }

    fun component(n: Int) = if (n == 0) 0 else 55 + 40 * n
    val code = index - 16
    return Color(component(code / 36), component(code / 6 % 6), component(code % 6))
}

@Composable
private fun ResizeConsole(
    epoch: Long,
    viewport: State<IntSize>,
    fontSize: Int,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    val density = LocalDensity.current
    val cell = with(density) { (fontSize * 0.6f).sp.toPx() }
    val height = with(density) { (fontSize * LINE_HEIGHT).sp.toPx() }
    // Read pixel changes outside composition. Only complete cell changes matter to the PTY.
    LaunchedEffect(epoch, viewport, cell, height) {
        val sizer = TerminalViewportSizer()
        snapshotFlow {
            val (width, pixels) = viewport.value
            if (width > 0 && pixels > 0) {
                sizer.calculate(TerminalViewportMetrics(width.toFloat(), pixels.toFloat(), cell, height))
            } else {
                null
            }
        }.collect { size ->
            if (size != null) dispatch(AndroidHomeAction.AutoResizeTerminal(size.columns, size.rows))
        }
    }
}

@Composable
private fun FollowConsole(
    scroll: androidx.compose.foundation.lazy.LazyListState,
    firstLine: Long,
    lastRow: Int,
    search: String?,
    selected: Int?,
    viewport: State<IntSize>,
    following: Boolean,
    onFollow: (Boolean) -> Unit,
) {
    LaunchedEffect(scroll, search) {
        if (search != null) return@LaunchedEffect
        snapshotFlow { scroll.isScrollInProgress }.drop(1).collect {
            if (!it) onFollow(!scroll.canScrollForward)
        }
    }
    LaunchedEffect(firstLine, lastRow, selected, viewport, following, search) {
        if (lastRow < 0) return@LaunchedEffect
        if (selected == null && (!following || search != null)) return@LaunchedEffect
        snapshotFlow { viewport.value }.collect { size ->
            if (size.height <= 0 || scroll.isScrollInProgress) return@collect
            if (selected != null) {
                scroll.scrollToItem(selected, -size.height / 3)
            } else if (scroll.canScrollForward || scroll.layoutInfo.totalItemsCount <= lastRow) {
                // scrollToItem forces a remeasure, even if every row already fits.
                scroll.scrollToItem(lastRow)
            }
        }
    }
}
