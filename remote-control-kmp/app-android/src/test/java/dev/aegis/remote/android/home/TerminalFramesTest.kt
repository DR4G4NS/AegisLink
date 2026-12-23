package dev.aegis.remote.android.home

import dev.aegis.remote.android.ui.terminal.consoleMatches
import dev.aegis.remote.android.ui.terminal.requiresPasteConfirmation
import dev.aegis.remote.core.terminal.TerminalOutput
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalFramesTest {
    @Test
    fun burstsPreserveAllTextIncludingTheLastPacket() =
        runBlocking {
            val output =
                flow {
                    repeat(120) { emit(TerminalOutput("línea $it\r\n".encodeToByteArray())) }
                    emit(TerminalOutput("Listo".encodeToByteArray()))
                }
            val frame = output.terminalFrames { 4L }.last()
            assertEquals(4L, frame.epoch)
            assertEquals(121, frame.frame.lines.size)
            assertEquals(
                "Listo",
                frame.frame.lines
                    .last()
                    .text,
            )
            assertEquals(listOf(119), consoleMatches(frame.frame, "LÍNEA 119"))
            assertEquals(emptyList(), consoleMatches(frame.frame, "  "))
        }

    @Test
    fun pasteChecksLineEndingsAndEscapeSequences() {
        assertFalse(requiresPasteConfirmation("cd ruta con espacios"))
        assertTrue(requiresPasteConfirmation("una\ndos"))
        assertTrue(requiresPasteConfirmation("una\r"))
        assertTrue(requiresPasteConfirmation("\u001b[2J"))
    }
}
