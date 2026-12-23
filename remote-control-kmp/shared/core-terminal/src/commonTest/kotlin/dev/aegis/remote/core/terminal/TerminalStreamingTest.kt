package dev.aegis.remote.core.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TerminalStreamingTest {
    @Test
    fun absoluteCursorAfterWrappedBannerStaysOnThePrompt() {
        val buffer = TerminalTextBuffer()
        buffer.append("1234567890abc\r\nPC> ", columns = 10)
        buffer.append("\u001B[3;5Hhello", columns = 10)
        assertEquals("1234567890\nabc\nPC> hello", buffer.snapshot().plainText())
        buffer.append("!\r\nend", columns = 10)
        assertEquals("1234567890\nabc\nPC> hello!\nend", buffer.snapshot().plainText())
    }

    @Test
    fun splitSequencesAndTitlesNeverLeakIntoOutput() {
        val raw = "abc\r\u001B[K\u001B]0;title\u001B\\\u001B[32mok\u001B[0m!"
        for (i in 0..raw.length) {
            val buffer = TerminalTextBuffer()
            buffer.append(raw.take(i))
            buffer.snapshot()
            buffer.append(raw.drop(i))
            val frame = buffer.snapshot()
            assertEquals("ok!", frame.plainText())
            assertEquals(listOf(TerminalColorRun(0, 2, 2)), frame.lines.single().colors)
        }
    }

    @Test
    fun cursorUpdatesReuseEarlierRowsAndKeepSpacesOutOfClipboard() {
        val buffer = TerminalTextBuffer()
        buffer.append("first\nsecond   ")
        val old = buffer.snapshot()
        assertEquals(9, old.cursorColumn)
        buffer.append("\rnew\u001B[K")
        val updated = buffer.snapshot()
        assertSame(old.lines[0], updated.lines[0])
        assertEquals("first\nnew", updated.plainText())
        assertEquals("first\nsecond", old.plainText())
        assertEquals(3, updated.cursorColumn)
    }

    @Test
    fun limitsHistoryAndPreservesTheLastPrompt() {
        val buffer = TerminalTextBuffer(500)
        repeat(3_000) { buffer.append("a".repeat(120) + "\n") }
        buffer.append("$ ")
        val frame = buffer.snapshot()
        assertTrue(frame.plainText().length <= 32_000)
        assertEquals("$", frame.lines.last().text)
        assertEquals(3_000L, frame.firstLine + frame.cursorRow)
    }

    @Test
    fun insertDeleteAndClearKeepColorsAligned() {
        val buffer = TerminalTextBuffer()
        buffer.append("\u001B[38;5;201mab\u001B[0m\r\u001B[@\u001B[C\u001B[P")
        val row = buffer.snapshot().lines.single()
        assertEquals(" b", row.text)
        assertEquals(listOf(TerminalColorRun(1, 2, 201)), row.colors)
        buffer.append("\u001B[2J")
        assertEquals("", buffer.snapshot().plainText())
    }
}
