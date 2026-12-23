package dev.aegis.remote.android.ui.sftp

import dev.aegis.remote.android.R
import dev.aegis.remote.core.model.FileEntry
import dev.aegis.remote.core.model.FileEntryType
import dev.aegis.remote.core.sftp.SftpPath
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal enum class SftpSortMode(
    val labelResource: Int,
    val optionLabelResource: Int,
) {
    Name(R.string.sftp_sort_name, R.string.sftp_sort_option_name),
    Modified(R.string.sftp_sort_modified, R.string.sftp_sort_option_modified),
    Size(R.string.sftp_sort_size, R.string.sftp_sort_option_size),
}

internal data class SftpBreadcrumb(
    val label: String,
    val path: String,
)

internal fun String.toSftpBreadcrumbs(): List<SftpBreadcrumb> {
    if (this == ".") return listOf(SftpBreadcrumb("", "."))
    val breadcrumbs = mutableListOf(SftpBreadcrumb("", "."))
    var current = "."
    split('/').filter(String::isNotEmpty).forEach { segment ->
        current = SftpPath.child(current, segment)
        breadcrumbs += SftpBreadcrumb(segment, current)
    }
    return breadcrumbs
}

internal fun sortedSftpEntries(
    entries: List<FileEntry>,
    mode: SftpSortMode,
    reversed: Boolean,
): List<FileEntry> {
    if (entries.size < 2) return entries
    val byName = compareBy<FileEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.name }
    val order =
        when (mode) {
            SftpSortMode.Name -> byName
            SftpSortMode.Modified -> compareByDescending<FileEntry> { it.modifiedAtEpochMillis }
            SftpSortMode.Size -> compareByDescending<FileEntry> { it.size }
        }
    val directed = if (reversed) order.reversed() else order
    val foldersFirst = compareBy<FileEntry> { it.type != FileEntryType.Directory }
    return entries.sortedWith(foldersFirst.then(directed).then(byName))
}

internal fun filterSftpEntries(
    sorted: List<FileEntry>,
    query: String,
): List<FileEntry> = if (query.isBlank()) sorted else sorted.filter { it.name.contains(query, ignoreCase = true) }

internal fun selectedDownloads(
    entries: List<FileEntry>,
    paths: Set<String>,
): List<FileEntry> = if (paths.isEmpty()) emptyList() else entries.filter { it.type == FileEntryType.File && it.path in paths }

internal fun validSftpName(
    directory: String,
    name: String,
): Boolean = name.isNotBlank() && runCatching { SftpPath.requireRootRelative(SftpPath.child(directory, name)) }.isSuccess

// The transfer coordinator includes "(N%)" only when the server reports a known total.
internal fun sftpProgressPercent(label: String?): Int? =
    label
        ?.substringBeforeLast("%)", "")
        ?.substringAfterLast('(', "")
        ?.toIntOrNull()
        ?.takeIf { it in 0..100 }

internal fun FileEntry.metadataLabel(
    includePermissions: Boolean = true,
    locale: Locale = Locale.getDefault(),
): String {
    val modified =
        modifiedAtEpochMillis?.let { epoch ->
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(Date(epoch))
        }
    val sizeLabel = if (type == FileEntryType.Directory) null else size.humanReadableSize(locale)
    return listOfNotNull(sizeLabel, modified, permissions.takeIf { includePermissions }).joinToString(" · ").ifEmpty { "—" }
}

internal fun Long.humanReadableSize(locale: Locale = Locale.getDefault()): String {
    if (this < 1_024L) return "$this B"
    val units = FILE_SIZE_UNITS
    var value = toDouble()
    var index = -1
    while (value >= 1_024.0 && index < units.lastIndex) {
        value /= 1_024.0
        index += 1
    }
    return String.format(locale, "%.1f %s", value, units[index])
}

private val FILE_SIZE_UNITS = arrayOf("KB", "MB", "GB", "TB")
