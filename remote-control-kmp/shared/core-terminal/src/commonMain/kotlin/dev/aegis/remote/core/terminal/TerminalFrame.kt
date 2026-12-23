package dev.aegis.remote.core.terminal

/** Immutable scrollback. The cursor is never copied as output. */
data class TerminalFrame(
    val lines: List<TerminalLine> = emptyList(),
    val cursorRow: Int = -1,
    val cursorColumn: Int = 0,
    val firstLine: Long = 0,
) {
    fun plainText(): String = lines.joinToString("\n") { it.text }
}

data class TerminalLine(
    val text: String,
    val colors: List<TerminalColorRun> = emptyList(),
)

data class TerminalColorRun(
    val start: Int,
    val end: Int,
    val index: Int,
)

internal const val DEFAULT_FOREGROUND = -1

/** Parallel arrays of glyphs and xterm colour indices, offset by one for the default. */
internal class TerminalRow {
    private val text = StringBuilder()
    private val colors = StringBuilder()
    private var cached: TerminalLine? = null
    val size: Int get() = text.length

    fun put(
        column: Int,
        char: Char,
        foreground: Int,
    ) {
        while (size < column) {
            text.append(' ')
            colors.append('\u0000')
        }
        val color = (foreground + 1).toChar()
        if (size == column) {
            text.append(char)
            colors.append(color)
        } else {
            text[column] = char
            colors[column] = color
        }
        cached = null
    }

    fun blank(
        column: Int,
        count: Int,
    ) {
        for (i in column until minOf(column + count, size)) {
            text[i] = ' '
            colors[i] = '\u0000'
        }
        cached = null
    }

    fun clear() = truncate(0)

    fun truncate(column: Int) = delete(column, size)

    fun delete(
        column: Int,
        count: Int,
    ) {
        if (column >= size) return
        val end = minOf(size, column + count)
        text.deleteRange(column, end)
        colors.deleteRange(column, end)
        cached = null
    }

    fun insert(
        column: Int,
        count: Int,
        maxColumns: Int,
    ) {
        if (column > size) put(column - 1, ' ', DEFAULT_FOREGROUND)
        val length = minOf(count, maxColumns - size)
        text.insert(column, " ".repeat(length))
        colors.insert(column, "\u0000".repeat(length))
        cached = null
    }

    fun freeze(): TerminalLine {
        cached?.let { return it }
        val visible = text.toString().trimEnd()
        val runs =
            buildList {
                var start = 0
                while (start < visible.length) {
                    val color = colors[start]
                    var end = start + 1
                    while (end < visible.length && colors[end] == color) end++
                    if (color.code != 0) add(TerminalColorRun(start, end, color.code - 1))
                    start = end
                }
            }
        return TerminalLine(visible, runs).also { cached = it }
    }
}
