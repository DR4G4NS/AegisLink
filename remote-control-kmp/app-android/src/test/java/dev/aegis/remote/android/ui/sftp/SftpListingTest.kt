package dev.aegis.remote.android.ui.sftp

import dev.aegis.remote.core.model.FileEntry
import dev.aegis.remote.core.model.FileEntryType
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SftpListingTest {
    private val folder = FileEntry("Work", "Work", FileEntryType.Directory, 0)
    private val first = FileEntry("alpha.txt", "alpha.txt", FileEntryType.File, 2048, 900)
    private val last = FileEntry("Zeta.txt", "Zeta.txt", FileEntryType.File, 15, 1000)
    private val entries = listOf(last, first, folder)

    @Test
    fun reversingNeverMovesFoldersBehindFiles() {
        val alphabetic = listOf(folder, first, last)
        val reverse = listOf(folder, last, first)
        assertEquals(alphabetic, sortedSftpEntries(entries, SftpSortMode.Name, false))
        assertEquals(reverse, sortedSftpEntries(entries, SftpSortMode.Name, true))
        assertEquals(alphabetic, sortedSftpEntries(entries, SftpSortMode.Size, false))
        assertEquals(reverse, sortedSftpEntries(entries, SftpSortMode.Size, true))
        assertEquals(reverse, sortedSftpEntries(entries, SftpSortMode.Modified, false))
        assertEquals(alphabetic, sortedSftpEntries(entries, SftpSortMode.Modified, true))
    }

    @Test
    fun searchPreservesOrderAndReusesUnfilteredListing() {
        assertSame(entries, filterSftpEntries(entries, "  "))
        assertEquals(listOf(last, first), filterSftpEntries(entries, ".TXT"))
        assertEquals(listOf(folder), filterSftpEntries(entries, "wor"))
        assertTrue(filterSftpEntries(entries, "missing").isEmpty())
    }

    @Test
    fun pathLevelsKeepSpacesAndStayInsideTheRoot() {
        assertEquals(listOf("."), ".".toSftpBreadcrumbs().map { it.path })
        val path = "Work/2026 reports/ taxes"
        assertEquals(listOf(".", "Work", "Work/2026 reports", path), path.toSftpBreadcrumbs().map { it.path })
        assertTrue(validSftpName(path, "Monthly summary"))
        for (name in listOf("", " ", ".", "..", "../escape", "a/b", "a\u0000b")) {
            assertFalse(validSftpName(path, name))
        }
    }

    @Test
    fun progressRequiresAKnownPercentage() {
        assertNull(sftpProgressPercent(null))
        assertNull(sftpProgressPercent("300 bytes"))
        assertNull(sftpProgressPercent("12 / 6 bytes (200%)"))
        assertEquals(0, sftpProgressPercent("0 / 100 bytes (0%)"))
        assertEquals(83, sftpProgressPercent("83 / 100 bytes (83%)"))
        assertEquals(100, sftpProgressPercent("100 / 100 bytes (100%) · completado"))
    }

    @Test
    fun fileSizesUseTheSelectedLocale() {
        assertEquals("1,5 KB", 1536L.humanReadableSize(Locale.forLanguageTag("es")))
        assertEquals("1.5 KB", 1536L.humanReadableSize(Locale.ENGLISH))
    }
}
