package dev.aegis.remote.core.terminal

/**
 * Produces a stable, selectable text view from the subset of VT/xterm output commonly emitted
 * by interactive shells. The SSH contract intentionally remains byte-oriented; this renderer is
 * the fallback scrollback surface used when a full alternate-screen terminal is not required.
 *
 * It handles cursor movement, erasing, carriage-return progress updates, OSC titles and the
 * primary/alternate screen switch. The streaming API reuses unchanged lines between frames.
 */
class TerminalTextBuffer(
    private val maxLines: Int = DEFAULT_MAX_LINES,
) {
    init {
        require(maxLines > 0) { "maxLines must be positive" }
    }

    private val terminal = TerminalState(maxLines)
    private var mode = ParseMode.Text
    private val parameters = StringBuilder()

    /** Stateless compatibility API. Use append and snapshot for a live PTY. */
    fun render(raw: String): String {
        val buffer = TerminalTextBuffer(maxLines)
        buffer.append(raw)
        return buffer.terminal.screen.visibleText()
    }

    fun append(
        raw: String,
        columns: Int = MAX_MATERIALIZED_COLUMNS,
    ) {
        require(columns in 1..MAX_MATERIALIZED_COLUMNS)
        for (char in raw) {
            when (mode) {
                ParseMode.Text -> {
                    consumeText(char, columns)
                }

                ParseMode.Escape -> {
                    consumeEscape(char)
                }

                ParseMode.Csi -> {
                    consumeCsi(char)
                }

                ParseMode.Osc -> {
                    if (char == BEL) {
                        mode = ParseMode.Text
                    } else if (char == ESC) {
                        mode = ParseMode.OscEscape
                    }
                }

                ParseMode.OscEscape -> {
                    mode = if (char == '\\' || char == BEL) ParseMode.Text else ParseMode.Osc
                }

                ParseMode.Charset -> {
                    mode = ParseMode.Text
                }
            }
        }
    }

    fun snapshot(maxChars: Int = 32_000): TerminalFrame {
        require(maxChars >= MAX_MATERIALIZED_COLUMNS)
        return terminal.screen.snapshot(maxChars)
    }

    private fun consumeText(
        char: Char,
        columns: Int,
    ) {
        val screen = terminal.screen
        when (char) {
            ESC -> {
                mode = ParseMode.Escape
            }

            '\r' -> {
                screen.cursorColumn = 0
            }

            '\n' -> {
                screen.lineFeed()
            }

            '\b' -> {
                screen.cursorColumn -= 1
            }

            '\t' -> {
                screen.cursorColumn = ((screen.cursorColumn / TAB_WIDTH) + 1) * TAB_WIDTH
            }

            in '\u0000'..'\u001F', '\u007F' -> {
                Unit
            }

            else -> {
                // The PTY counts wrapped lines in subsequent absolute cursor coordinates.
                // Delay wrapping until a printable glyph so a trailing CR/LF advances only once.
                if (screen.cursorColumn >= columns && !char.isLowSurrogate()) screen.lineFeed()
                screen.put(char)
            }
        }
    }

    private fun consumeEscape(char: Char) {
        mode = ParseMode.Text
        when (char) {
            '[' -> {
                parameters.clear()
                mode = ParseMode.Csi
            }

            ']' -> {
                mode = ParseMode.Osc
            }

            '7' -> {
                terminal.screen.saveCursor()
            }

            '8' -> {
                terminal.screen.restoreCursor()
            }

            'c' -> {
                terminal.reset()
            }

            '(', ')', '*', '+', '-', '.', '/' -> {
                mode = ParseMode.Charset
            }

            ESC -> {
                mode = ParseMode.Escape
            }
        }
    }

    private fun consumeCsi(char: Char) {
        if (char.code !in CSI_FINAL_MIN..CSI_FINAL_MAX) {
            if (parameters.length < MAX_SEQUENCE_LENGTH) parameters.append(char)
            return
        }
        mode = ParseMode.Text
        if (parameters.length == MAX_SEQUENCE_LENGTH) return
        val body = parameters.toString().removePrefix("?")
        val values = body.substringBeforeLast(' ', body).split(';').map { it.toIntOrNull() }
        applyCsi(char, values, parameters.startsWith("?"), terminal)
    }

    private enum class ParseMode { Text, Escape, Csi, Osc, OscEscape, Charset }

    @Suppress("CyclomaticComplexMethod")
    private fun applyCsi(
        final: Char,
        parameters: List<Int?>,
        privateMode: Boolean,
        terminal: TerminalState,
    ) {
        val screen = terminal.screen

        fun value(
            position: Int = 0,
            default: Int = 1,
        ): Int = (parameters.getOrNull(position) ?: default).coerceIn(0, MAX_CSI_PARAMETER)

        when (final) {
            'A' -> {
                screen.cursorRow = (screen.cursorRow - value()).coerceAtLeast(0)
            }

            'B' -> {
                screen.cursorRow = (screen.cursorRow + value()).coerceAtLeast(0)
            }

            'C' -> {
                screen.cursorColumn = (screen.cursorColumn + value()).coerceAtLeast(0)
            }

            'D' -> {
                screen.cursorColumn = (screen.cursorColumn - value()).coerceAtLeast(0)
            }

            'E' -> {
                screen.cursorRow = (screen.cursorRow + value()).coerceAtLeast(0)
                screen.cursorColumn = 0
            }

            'F' -> {
                screen.cursorRow = (screen.cursorRow - value()).coerceAtLeast(0)
                screen.cursorColumn = 0
            }

            'G', '`' -> {
                screen.cursorColumn = (value() - 1).coerceAtLeast(0)
            }

            'H', 'f' -> {
                screen.cursorRow = (value(0) - 1).coerceAtLeast(0)
                screen.cursorColumn = (value(1) - 1).coerceAtLeast(0)
            }

            'J' -> {
                screen.eraseDisplay(value(default = 0))
            }

            'K' -> {
                screen.eraseLine(value(default = 0))
            }

            'P' -> {
                screen.deleteCharacters(value())
            }

            '@' -> {
                screen.insertCharacters(value())
            }

            'X' -> {
                screen.eraseCharacters(value())
            }

            's' -> {
                screen.saveCursor()
            }

            'u' -> {
                screen.restoreCursor()
            }

            'h', 'l' -> {
                if (privateMode && parameters.any { it == ALTERNATE_SCREEN_MODE || it == LEGACY_ALTERNATE_SCREEN_MODE }) {
                    terminal.useAlternate(final == 'h')
                }
            }

            'm' -> {
                screen.setColors(parameters)
            }
        }
    }

    private class TerminalState(
        private val maxRows: Int,
    ) {
        var primary = Screen(maxRows, MAX_MATERIALIZED_COLUMNS)
            private set
        private var alternate = Screen(maxRows, MAX_MATERIALIZED_COLUMNS)
        var screen: Screen = primary
            private set

        fun useAlternate(enabled: Boolean) {
            screen =
                if (enabled) {
                    alternate = Screen(maxRows, MAX_MATERIALIZED_COLUMNS)
                    alternate
                } else {
                    primary
                }
        }

        fun reset() {
            primary = Screen(maxRows, MAX_MATERIALIZED_COLUMNS)
            alternate = Screen(maxRows, MAX_MATERIALIZED_COLUMNS)
            screen = primary
        }
    }

    private class Screen(
        private val maxRows: Int,
        private val maxColumns: Int,
    ) {
        private val lines = ArrayDeque<TerminalRow>().apply { add(TerminalRow()) }
        private var foreground = DEFAULT_FOREGROUND
        private var firstLine = 0L
        var cursorRow: Int = 0
            set(value) {
                field = value.coerceIn(0, maxRows - 1)
                ensureRow(field)
            }
        var cursorColumn: Int = 0
            set(value) {
                field = value.coerceIn(0, maxColumns - 1)
            }
        private var savedCursorRow: Int = 0
        private var savedCursorColumn: Int = 0

        fun put(char: Char) {
            lines[cursorRow].put(cursorColumn, char, foreground)
            cursorColumn += 1
        }

        fun setColors(values: List<Int?>) {
            var index = 0
            while (index < values.size) {
                when (val code = values[index++] ?: 0) {
                    0, 39 -> {
                        foreground = DEFAULT_FOREGROUND
                    }

                    in 30..37 -> {
                        foreground = code - 30
                    }

                    in 90..97 -> {
                        foreground = code - 90 + 8
                    }

                    38, 48 -> {
                        val type = values.getOrNull(index++)
                        if (type == 5 && code == 38) foreground = values.getOrNull(index)?.takeIf { it in 0..255 } ?: DEFAULT_FOREGROUND
                        index += if (type == 2) 3 else 1
                    }
                }
            }
        }

        fun lineFeed() {
            if (cursorRow >= maxRows - 1) {
                if (lines.size >= maxRows) {
                    lines.removeFirst()
                    firstLine++
                }
                lines.add(TerminalRow())
                cursorRow = lines.lastIndex
            } else {
                cursorRow += 1
            }
            cursorColumn = 0
        }

        fun saveCursor() {
            savedCursorRow = cursorRow
            savedCursorColumn = cursorColumn
        }

        fun restoreCursor() {
            cursorRow = savedCursorRow
            cursorColumn = savedCursorColumn
        }

        fun eraseDisplay(mode: Int) {
            when (mode) {
                0 -> {
                    eraseLine(0)
                    while (lines.size > cursorRow + 1) lines.removeLast()
                }

                1 -> {
                    for (row in 0 until cursorRow) lines[row].clear()
                    eraseLine(1)
                }

                2, 3 -> {
                    lines.clear()
                    lines.add(TerminalRow())
                    cursorRow = 0
                    cursorColumn = 0
                }
            }
        }

        fun eraseLine(mode: Int) {
            val line = lines[cursorRow]
            when (mode) {
                0 -> line.truncate(cursorColumn)
                1 -> line.blank(0, cursorColumn + 1)
                2 -> line.clear()
            }
        }

        fun deleteCharacters(count: Int) = lines[cursorRow].delete(cursorColumn, count)

        fun insertCharacters(count: Int) = lines[cursorRow].insert(cursorColumn, count, maxColumns)

        fun eraseCharacters(count: Int) = lines[cursorRow].blank(cursorColumn, count)

        fun visibleText(): String = lines.dropLastWhile { it.size == 0 }.joinToString("\n") { it.freeze().text }

        fun snapshot(maxChars: Int): TerminalFrame {
            val last = maxOf(cursorRow, lines.indexOfLast { it.size > 0 })
            var first = last
            var remaining = maxChars - lines[last].size
            while (first > 0 && remaining > lines[first - 1].size) {
                remaining -= lines[--first].size + 1
            }
            return TerminalFrame(
                lines = List(last - first + 1) { lines[first + it].freeze() },
                cursorRow = cursorRow - first,
                cursorColumn = cursorColumn,
                firstLine = firstLine + first,
            )
        }

        private fun ensureRow(row: Int) {
            while (lines.size <= row && lines.size < maxRows) lines.add(TerminalRow())
        }
    }

    private companion object {
        const val MAX_SEQUENCE_LENGTH = 128
        const val DEFAULT_MAX_LINES = 2_000
        const val MAX_MATERIALIZED_COLUMNS = 4_096
        const val MAX_CSI_PARAMETER = 4_096
        const val TAB_WIDTH = 8
        const val CSI_FINAL_MIN = 0x40
        const val CSI_FINAL_MAX = 0x7E
        const val ALTERNATE_SCREEN_MODE = 1_049
        const val LEGACY_ALTERNATE_SCREEN_MODE = 47
        const val ESC = '\u001B'
        const val BEL = '\u0007'
    }
}

/** Raw key sequences understood by the xterm-compatible PTY requested by Aegis. */
enum class TerminalKeyStroke(
    private val sequence: String,
) {
    Enter("\r"),
    Tab("\t"),
    Escape("\u001B"),
    ArrowUp("\u001B[A"),
    ArrowDown("\u001B[B"),
    ArrowRight("\u001B[C"),
    ArrowLeft("\u001B[D"),
    Home("\u001B[H"),
    End("\u001B[F"),
    Backspace("\u007F"),
    Interrupt("\u0003"),
    EndOfFile("\u0004"),
    ClearScreen("\u000C"),
    ;

    fun bytes(): ByteArray = sequence.encodeToByteArray()
}
