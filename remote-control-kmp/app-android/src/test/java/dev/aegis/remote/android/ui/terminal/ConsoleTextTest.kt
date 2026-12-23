package dev.aegis.remote.android.ui.terminal

import androidx.compose.ui.graphics.Color
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.terminal.TerminalColorRun
import dev.aegis.remote.core.terminal.TerminalLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConsoleTextTest {
    @Test
    fun plainRowsKeepTheirWhitespaceAndUnicodeWithoutExtraSpans() {
        val line = TerminalLine("  salida 🧭  ")
        for (query in listOf("", "  ", "absent")) {
            val rendered = line.consoleText(-1, query, false)
            assertEquals(line.text, rendered.text)
            assertTrue(rendered.spanStyles.isEmpty())
        }
    }

    @Test
    fun cursorPadsOnlyTheDisplayAndPreservesAnsiColors() {
        val line = TerminalLine("OK", listOf(TerminalColorRun(0, 2, 2)))
        val rendered = line.consoleText(4, "", false)
        assertEquals("OK", line.text)
        assertEquals("OK   ", rendered.text)
        val (ansi, cursor) = rendered.spanStyles
        assertEquals(Color(0xFF77DDA2), ansi.item.color)
        assertEquals(0 to 2, ansi.start to ansi.end)
        assertEquals(OnyxColors.Primary, cursor.item.background)
        assertEquals(4 to 5, cursor.start to cursor.end)
    }

    @Test
    fun searchHighlightsAllMatchesWithoutChangingTheOriginalText() {
        val line = TerminalLine("echo ECHO")
        val selected = line.consoleText(-1, "Echo", true)
        assertEquals(line.text, selected.text)
        assertEquals(listOf(0 to 4, 5 to 9), selected.spanStyles.map { it.start to it.end })
        assertTrue(selected.spanStyles.all { it.item.background == OnyxColors.Warning })
        assertEquals(
            OnyxColors.Primary,
            line
                .consoleText(-1, "Echo", false)
                .spanStyles
                .first()
                .item.background,
        )
    }
}
