package dev.aegis.remote.android.ui

import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.ui.sftp.selectedDownloads
import dev.aegis.remote.android.ui.terminal.dispatchTerminalImeDelta
import dev.aegis.remote.core.model.FileEntry
import dev.aegis.remote.core.model.FileEntryType
import dev.aegis.remote.core.terminal.TerminalKeyStroke
import kotlin.test.Test
import kotlin.test.assertEquals

class TransferControlsTest {
    @Test
    fun keyboardReplacementUsesOneBackspacePerUnicodeCodePointAndBatchesPastes() {
        val actions = mutableListOf<AndroidHomeAction>()
        dispatchTerminalImeDelta("dir😀", "dir🧭abc") { actions += it }
        assertEquals(
            listOf<AndroidHomeAction>(
                AndroidHomeAction.SendTerminalKey(TerminalKeyStroke.Backspace),
                AndroidHomeAction.SendTerminalText("🧭abc"),
            ),
            actions,
        )
    }

    @Test
    fun unchangedKeyboardBufferSendsNothing() {
        dispatchTerminalImeDelta("abc", "abc") { error("Unexpected input") }
    }

    @Test
    fun downloadQueueIgnoresStalePathsDirectoriesAndLinks() {
        val file = FileEntry("a", "a", FileEntryType.File, 12L)
        val other = file.copy(name = "b", path = "b")
        val folder = file.copy(name = "c", path = "c", type = FileEntryType.Directory)
        val link = file.copy(name = "d", path = "d", type = FileEntryType.Symlink)
        val entries = listOf(file, folder, other, link)
        val paths = setOf("a", "b", "c", "d", "missing")
        assertEquals(listOf(file, other), selectedDownloads(entries, paths))
        assertEquals(listOf(other), selectedDownloads(entries, paths - file.path))
    }
}
