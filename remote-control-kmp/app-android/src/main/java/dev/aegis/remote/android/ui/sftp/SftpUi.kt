@file:Suppress("FunctionNaming")

package dev.aegis.remote.android.ui.sftp

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.android.home.SftpUiState
import dev.aegis.remote.android.ui.components.EmptyActionCard
import dev.aegis.remote.android.ui.components.OnyxTextField
import dev.aegis.remote.android.ui.components.localizedStatusMessage
import dev.aegis.remote.android.ui.theme.OnyxColors
import dev.aegis.remote.core.model.FileEntry
import dev.aegis.remote.core.model.FileEntryType
import dev.aegis.remote.core.sftp.SftpPath

@Composable
internal fun SftpScreen(
    sftp: SftpUiState,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    // Transfer updates change byte counts frequently. Keep the browser independent of the progress dock.
    val browser =
        if (sftp.transferBusy) {
            remember(sftp.path, sftp.entries, sftp.connected, sftp.selectedEntry, sftp.loading, sftp.operationBusy) {
                sftp.copy(transferProgressText = null, transferRemotePath = "", transferLocalPath = "", message = null)
            }
        } else {
            sftp
        }
    Column(Modifier.fillMaxSize()) {
        SftpBrowser(browser, dispatch, Modifier.weight(1f))
        if (sftp.transferBusy) SftpTransferDock(sftp) { dispatch(AndroidHomeAction.CancelSftpTransfer) }
    }
}

@Composable
private fun SftpBrowser(
    sftp: SftpUiState,
    dispatch: (AndroidHomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by rememberSaveable(sftp.path) { mutableStateOf("") }
    var searching by rememberSaveable(sftp.path) { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableStateOf(SftpSortMode.Name) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    var createFolderVisible by remember { mutableStateOf(false) }
    var selectedPaths by remember(sftp.path, sftp.connected) { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()
    LaunchedEffect(sftp.path, searchQuery, sortMode, reversed) { listState.scrollToItem(0) }
    val download = rememberSftpDownload(sftp, dispatch) { selectedPaths = selectedPaths - it }
    val sorted = remember(sftp.entries, sortMode, reversed) { sortedSftpEntries(sftp.entries, sortMode, reversed) }
    val visibleEntries = remember(sorted, searchQuery) { filterSftpEntries(sorted, searchQuery) }
    val browserBusy = sftp.loading || sftp.operationBusy || sftp.transferBusy
    val browserInteractionEnabled = sftp.connected && !browserBusy
    val selectedFiles = remember(sorted, selectedPaths) { selectedDownloads(sorted, selectedPaths) }
    val selectionMode = selectedFiles.isNotEmpty()
    BackHandler(enabled = browserInteractionEnabled && sftp.path != ".") { dispatch(AndroidHomeAction.GoUpSftp) }
    val closeSearch = {
        searchQuery = ""
        searching = false
    }
    BackHandler(enabled = searching, onBack = closeSearch)
    BackHandler(enabled = selectionMode) { selectedPaths = emptySet() }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        SftpToolbar(
            sftp,
            dispatch,
            browserInteractionEnabled && !selectionMode,
            if (searching) searchQuery else null,
            onSearch = {
                searching = true
                searchQuery = it
            },
            closeSearch = closeSearch,
            sortMode = sortMode,
            onSort = {
                sortMode = it
                reversed = false
            },
            onNewFolder = { createFolderVisible = true },
        )
        SftpStatus(sftp, browserBusy, dispatch)
        if (selectionMode) {
            SftpSelectionBar(selectedFiles, browserInteractionEnabled, { selectedPaths = emptySet() }, download)
        } else {
            SftpSortBar(visibleEntries.size, sortMode, reversed) { reversed = !reversed }
        }
        SftpListing(
            listState,
            visibleEntries,
            selectedPaths,
            selectionMode,
            sftp.connected && !sftp.loading,
            browserInteractionEnabled,
            searchQuery,
            dispatch,
            clearSearch = { searchQuery = "" },
            onToggle = { path -> selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path },
        )
    }
    if (createFolderVisible) {
        SftpNameDialog(sftp.path, browserInteractionEnabled, onClose = { createFolderVisible = false }) {
            dispatch(AndroidHomeAction.CreateSftpFolderNamed(it))
        }
    }
    if (!sftp.operationBusy) {
        sftp.selectedEntry?.let { SftpDetails(it, sftp.message, browserInteractionEnabled, dispatch, download) }
    }
}

@Composable
private fun rememberSftpDownload(
    sftp: SftpUiState,
    dispatch: (AndroidHomeAction) -> Unit,
    onPicked: (String) -> Unit,
): (FileEntry) -> Unit {
    var pendingDownloadPath by rememberSaveable { mutableStateOf<String?>(null) }
    val downloadTargetPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            val remotePath = pendingDownloadPath
            pendingDownloadPath = null
            val available = sftp.entries.any { it.path == remotePath && it.type == FileEntryType.File }
            if (uri != null && remotePath != null && available) {
                onPicked(remotePath)
                if (sftp.selectedEntry != null) dispatch(AndroidHomeAction.ClearSftpSelection)
                dispatch(AndroidHomeAction.DownloadPickedSftpDocument(uri.toString(), remotePath))
            }
        }
    return { entry ->
        pendingDownloadPath = entry.path
        downloadTargetPicker.launch(entry.name.ifBlank { "aegis-download" })
    }
}

@Composable
private fun SftpToolbar(
    sftp: SftpUiState,
    dispatch: (AndroidHomeAction) -> Unit,
    enabled: Boolean,
    searchQuery: String?,
    onSearch: (String) -> Unit,
    closeSearch: () -> Unit,
    sortMode: SftpSortMode,
    onSort: (SftpSortMode) -> Unit,
    onNewFolder: () -> Unit,
) {
    var overflowMenuVisible by remember { mutableStateOf(false) }
    val uploadPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) {
                dispatch(AndroidHomeAction.UploadPickedSftpDocuments(uris.map { it.toString() }))
            }
        }
    Row(
        modifier = Modifier.fillMaxWidth().background(OnyxColors.ContainerLow, RoundedCornerShape(16.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searchQuery != null) {
            SftpSearchField(searchQuery, onSearch, closeSearch, Modifier.weight(1f))
        } else {
            SftpBreadcrumbs(sftp.path, enabled, dispatch, Modifier.weight(1f))
            IconButton(onClick = { onSearch("") }, enabled = sftp.connected) {
                Icon(Icons.Outlined.Search, stringResource(R.string.sftp_search))
            }
            IconButton(
                onClick = { uploadPicker.launch(arrayOf("*/*")) },
                enabled = enabled,
            ) {
                Icon(
                    Icons.Outlined.CloudUpload,
                    stringResource(R.string.sftp_upload_here),
                    tint = if (enabled) OnyxColors.Primary else OnyxColors.Outline,
                )
            }
        }
        SftpOverflowMenu(
            sortMode = sortMode,
            expanded = overflowMenuVisible,
            enabled = enabled,
            onExpandedChange = { overflowMenuVisible = it },
            onSortSelected = onSort,
            onRefresh = { dispatch(AndroidHomeAction.RefreshSftp) },
            onNewFolder = onNewFolder,
        )
    }
}

@Composable
private fun SftpStatus(
    sftp: SftpUiState,
    browserBusy: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
) {
    sftp.message?.takeUnless { sftp.transferBusy }?.let { message ->
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sftp.loading) {
                CircularProgressIndicator(
                    color = OnyxColors.Primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                when {
                    message.startsWith("SFT-7106:") -> stringResource(R.string.sftp_cancelled)
                    !sftp.connected && !browserBusy && sftp.transferRemotePath.isNotEmpty() -> stringResource(R.string.sftp_check_transfer)
                    else -> message.localizedStatusMessage()
                },
                color =
                    if (sftp.loading) {
                        OnyxColors.Primary
                    } else if (sftp.connected) {
                        OnyxColors.OnSurfaceVariant
                    } else {
                        OnyxColors.Error
                    },
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            if (!sftp.connected && !browserBusy) {
                TextButton(onClick = { dispatch(AndroidHomeAction.StartSftp) }) {
                    Text(stringResource(R.string.sftp_retry))
                }
            }
        }
    }
}

@Composable
private fun SftpSelectionBar(
    selectedFiles: List<FileEntry>,
    browserInteractionEnabled: Boolean,
    onClear: () -> Unit,
    onDownload: (FileEntry) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(OnyxColors.PrimaryContainer.copy(alpha = 0.18f))
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(R.plurals.sftp_selected_count, selectedFiles.size, selectedFiles.size),
            color = OnyxColors.Primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClear) {
            Icon(Icons.Outlined.Close, stringResource(R.string.sftp_clear_selection), tint = OnyxColors.OnSurface)
        }
        TextButton(
            onClick = { onDownload(selectedFiles.first()) },
            enabled = browserInteractionEnabled,
        ) {
            Text(stringResource(if (selectedFiles.size == 1) R.string.sftp_download_selected else R.string.sftp_next_download))
        }
    }
}

@Composable
private fun SftpSortBar(
    count: Int,
    sortMode: SftpSortMode,
    reversed: Boolean,
    onReverse: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(R.plurals.sftp_items_count, count, count),
            color = OnyxColors.OnSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onReverse, contentPadding = PaddingValues(horizontal = 8.dp)) {
            val descending = (sortMode != SftpSortMode.Name) != reversed
            Text(stringResource(sortMode.labelResource), color = OnyxColors.OnSurface, fontSize = 12.sp)
            Spacer(Modifier.width(5.dp))
            Icon(
                if (descending) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward,
                stringResource(if (descending) R.string.files_descending else R.string.files_ascending),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun SftpListing(
    listState: LazyListState,
    visibleEntries: List<FileEntry>,
    selectedPaths: Set<String>,
    selectionMode: Boolean,
    showEmpty: Boolean,
    browserInteractionEnabled: Boolean,
    searchQuery: String,
    dispatch: (AndroidHomeAction) -> Unit,
    clearSearch: () -> Unit,
    onToggle: (String) -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 4.dp),
        verticalArrangement = Arrangement.Top,
    ) {
        if (visibleEntries.isEmpty() && showEmpty) {
            item {
                if (searchQuery.isBlank()) {
                    EmptyActionCard(
                        stringResource(R.string.sftp_empty_title),
                        stringResource(R.string.sftp_empty_message),
                        actionLabel = stringResource(R.string.sftp_refresh),
                        onAction = { dispatch(AndroidHomeAction.RefreshSftp) },
                    )
                } else {
                    EmptyActionCard(
                        stringResource(R.string.sftp_empty_title),
                        stringResource(R.string.sftp_search_empty),
                        actionLabel = stringResource(R.string.sftp_clear_search),
                        onAction = clearSearch,
                    )
                }
            }
        }
        items(visibleEntries, key = { it.path }, contentType = { it.type }) { entry ->
            val selected = entry.type == FileEntryType.File && entry.path in selectedPaths
            val toggle = { onToggle(entry.path) }
            SftpEntryRow(
                entry = entry,
                enabled = browserInteractionEnabled && (!selectionMode || entry.type == FileEntryType.File),
                selected = selected,
                onToggleSelect = toggle,
                onClick = {
                    if (selectionMode) toggle() else dispatch(AndroidHomeAction.OpenSftpEntry(entry))
                },
            )
        }
    }
}

@Composable
private fun SftpNameDialog(
    directory: String,
    enabled: Boolean,
    original: String? = null,
    onClose: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(directory, original) { mutableStateOf(original.orEmpty()) }
    val valid = remember(directory, value) { validSftpName(directory, value) }
    val error = !valid && value.isNotEmpty()
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = OnyxColors.ContainerHigh,
        title = { Text(stringResource(if (original == null) R.string.sftp_new_folder else R.string.sftp_rename)) },
        text = {
            OnyxTextField(
                label = stringResource(if (original == null) R.string.sftp_folder_name else R.string.sftp_rename_name),
                value = value,
                isError = error,
                supportingText = if (error) stringResource(R.string.files_invalid_name) else null,
                onValueChange = { value = it },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(value)
                    onClose()
                },
                enabled = enabled && valid && value != original,
            ) {
                Text(stringResource(if (original == null) R.string.sftp_create_folder else R.string.sftp_rename))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SftpDetails(
    selected: FileEntry,
    message: String?,
    browserInteractionEnabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    download: (FileEntry) -> Unit,
) {
    var renameVisible by remember(selected.path) { mutableStateOf(false) }
    var deleteConfirmationVisible by remember(selected.path) { mutableStateOf(false) }
    if (renameVisible) {
        SftpNameDialog(SftpPath.parent(selected.path), browserInteractionEnabled, selected.name, onClose = { renameVisible = false }) {
            dispatch(AndroidHomeAction.RenameSelectedSftpEntry(selected.path, it))
        }
        return
    }
    if (deleteConfirmationVisible) {
        SftpDeleteDialog(selected, browserInteractionEnabled, dispatch) { deleteConfirmationVisible = false }
        return
    }
    AlertDialog(
        onDismissRequest = { dispatch(AndroidHomeAction.ClearSftpSelection) },
        containerColor = OnyxColors.ContainerHigh,
        title = {
            Text(selected.name, color = OnyxColors.OnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    selected.type.displayLabel(),
                    color = OnyxColors.Primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Text(
                    selected.path,
                    color = OnyxColors.OnSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
                Text(
                    selected.metadataLabel(locale = LocalConfiguration.current.locales[0]),
                    color = OnyxColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                )
                if (!message.isNullOrBlank()) {
                    Text(message.localizedStatusMessage(), color = OnyxColors.Error, style = MaterialTheme.typography.bodySmall)
                }
                if (selected.type == FileEntryType.File) {
                    Button(
                        onClick = { download(selected) },
                        enabled = browserInteractionEnabled,
                        colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.PrimaryContainer, contentColor = OnyxColors.OnPrimaryContainer),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.sftp_download))
                    }
                }
                Button(
                    onClick = { renameVisible = true },
                    enabled = browserInteractionEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHighest, contentColor = OnyxColors.OnSurface),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.sftp_rename), fontSize = 12.sp)
                }
                Button(
                    onClick = { deleteConfirmationVisible = true },
                    enabled = browserInteractionEnabled,
                    colors = ButtonDefaults.buttonColors(containerColor = OnyxColors.ContainerHighest, contentColor = OnyxColors.OnSurface),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = OnyxColors.Error)
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.sftp_delete), color = OnyxColors.Error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { dispatch(AndroidHomeAction.ClearSftpSelection) }) {
                Text(stringResource(R.string.sftp_details_close), color = OnyxColors.OnSurface)
            }
        },
    )
}

@Composable
private fun SftpDeleteDialog(
    selected: FileEntry,
    browserInteractionEnabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = OnyxColors.ContainerHigh,
        title = { Text(stringResource(R.string.sftp_delete_confirm_title), color = OnyxColors.OnSurface) },
        text = {
            Text(
                stringResource(R.string.sftp_delete_confirm_message, selected.name),
                color = OnyxColors.OnSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    dispatch(AndroidHomeAction.DeleteSelectedSftpEntry(selected.path))
                    onClose()
                },
                enabled = browserInteractionEnabled,
            ) {
                Text(stringResource(R.string.sftp_delete), color = OnyxColors.Error)
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.cancel), color = OnyxColors.OnSurface)
            }
        },
    )
}

@Composable
private fun SftpSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    closeSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.sftp_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            IconButton(onClick = closeSearch) {
                Icon(Icons.Outlined.ArrowBack, stringResource(R.string.files_close_search))
            }
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.sftp_clear_search))
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus() }),
        shape = RoundedCornerShape(16.dp),
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = OnyxColors.ContainerLow,
                unfocusedContainerColor = OnyxColors.ContainerLow,
                focusedBorderColor = OnyxColors.Primary,
                unfocusedBorderColor = Color.Transparent,
            ),
        modifier = modifier.heightIn(min = 56.dp).focusRequester(focus),
    )
}

@Composable
private fun SftpOverflowMenu(
    sortMode: SftpSortMode,
    expanded: Boolean,
    enabled: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSortSelected: (SftpSortMode) -> Unit,
    onRefresh: () -> Unit,
    onNewFolder: () -> Unit,
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }, enabled = true) {
            Icon(
                Icons.Outlined.MoreVert,
                contentDescription = stringResource(R.string.sftp_more_actions),
                tint = OnyxColors.OnSurface,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            SftpSortMode.entries.forEach { mode ->
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = mode == sortMode },
                    text = {
                        Text(
                            stringResource(mode.optionLabelResource),
                            color = if (mode == sortMode) OnyxColors.Primary else OnyxColors.OnSurface,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (mode == sortMode) Icons.Outlined.Check else Icons.Outlined.Sort,
                            contentDescription = null,
                            tint = if (mode == sortMode) OnyxColors.Primary else OnyxColors.OnSurfaceVariant,
                        )
                    },
                    onClick = {
                        onSortSelected(mode)
                        onExpandedChange(false)
                    },
                )
            }
            Divider(color = OnyxColors.Hairline)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sftp_refresh), color = OnyxColors.OnSurface) },
                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null, tint = OnyxColors.Primary) },
                enabled = enabled,
                onClick = {
                    onRefresh()
                    onExpandedChange(false)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sftp_new_folder), color = OnyxColors.OnSurface) },
                leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, tint = OnyxColors.Primary) },
                enabled = enabled,
                onClick = {
                    onNewFolder()
                    onExpandedChange(false)
                },
            )
        }
    }
}

@Composable
internal fun SftpBreadcrumbs(
    path: String,
    enabled: Boolean,
    dispatch: (AndroidHomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val crumbs = remember(path) { path.toSftpBreadcrumbs() }
    val root = stringResource(R.string.sftp_root_label)
    var expanded by remember(path) { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (path == ".") {
            Icon(Icons.Outlined.Home, null, Modifier.padding(horizontal = 12.dp), tint = OnyxColors.Primary)
            Text(root, color = OnyxColors.OnSurfaceStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            IconButton(onClick = { dispatch(AndroidHomeAction.GoUpSftp) }, enabled = enabled) {
                Icon(Icons.Outlined.ArrowUpward, stringResource(R.string.files_parent_folder))
            }
            Box(Modifier.weight(1f)) {
                TextButton(
                    onClick = { expanded = true },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text(
                        crumbs.last().label,
                        color = OnyxColors.OnSurfaceStrong,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.Outlined.ExpandMore, stringResource(R.string.files_show_path), tint = OnyxColors.Primary)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    crumbs.forEach { crumb ->
                        val current = crumb.path == path
                        DropdownMenuItem(
                            text = {
                                Text(
                                    crumb.label.ifEmpty { root },
                                    color = if (current) OnyxColors.Primary else OnyxColors.OnSurface,
                                )
                            },
                            leadingIcon = {
                                Icon(if (crumb.path == ".") Icons.Outlined.Home else Icons.Outlined.FolderOpen, null)
                            },
                            enabled = enabled && !current,
                            onClick = {
                                expanded = false
                                dispatch(AndroidHomeAction.NavigateSftp(crumb.path))
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SftpEntryRow(
    entry: FileEntry,
    enabled: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val metadata = remember(entry, locale) { entry.metadataLabel(includePermissions = false, locale = locale) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        enabled = enabled,
                        onClick = onClick,
                        onLongClickLabel = if (entry.type == FileEntryType.File) stringResource(R.string.files_toggle_selection) else null,
                        onLongClick = if (entry.type == FileEntryType.File) onToggleSelect else null,
                    ).background(if (selected) OnyxColors.PrimaryContainer.copy(alpha = 0.16f) else Color.Transparent)
                    .padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector =
                    when (entry.type) {
                        FileEntryType.Directory -> Icons.Outlined.FolderOpen
                        FileEntryType.Symlink -> Icons.Outlined.Link
                        else -> Icons.Outlined.InsertDriveFile
                    },
                contentDescription = entry.type.displayLabel(),
                tint = if (entry.type == FileEntryType.Directory) OnyxColors.Primary else OnyxColors.OnSurfaceVariant,
                modifier = Modifier.size(40.dp).background(OnyxColors.ContainerHigh, RoundedCornerShape(12.dp)).padding(9.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.name,
                    color = OnyxColors.OnSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    metadata,
                    color = OnyxColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.type == FileEntryType.Directory) {
                Icon(Icons.Outlined.KeyboardArrowRight, stringResource(R.string.sftp_open_folder), tint = OnyxColors.OnSurfaceVariant)
            } else if (entry.type == FileEntryType.File) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.semantics { contentDescription = entry.name },
                    enabled = enabled,
                    colors = CheckboxDefaults.colors(checkedColor = OnyxColors.Primary, uncheckedColor = OnyxColors.Outline),
                )
            }
        }
        Divider(color = OnyxColors.Hairline)
    }
}

@Composable
private fun SftpTransferDock(
    sftp: SftpUiState,
    onCancel: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(OnyxColors.ContainerLow, RoundedCornerShape(16.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    sftp.transferRemotePath.substringAfterLast('/'),
                    color = OnyxColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (sftp.connected) sftp.transferProgressText.orEmpty() else stringResource(R.string.sftp_cancelling),
                    style = MaterialTheme.typography.bodySmall,
                    color = OnyxColors.Primary,
                )
            }
            IconButton(onClick = onCancel, enabled = sftp.connected) {
                Icon(Icons.Outlined.Close, stringResource(R.string.sftp_cancel_transfer), tint = OnyxColors.Error)
            }
        }
        val percentage = if (sftp.connected) sftpProgressPercent(sftp.transferProgressText) else null
        if (percentage == null) {
            LinearProgressIndicator(color = OnyxColors.Primary, trackColor = OnyxColors.ContainerHighest, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(
                progress = percentage / 100f,
                color = OnyxColors.Primary,
                trackColor = OnyxColors.ContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun FileEntryType.displayLabel(): String =
    stringResource(
        when (this) {
            FileEntryType.Directory -> R.string.sftp_directory_badge
            FileEntryType.File -> R.string.sftp_file_badge
            FileEntryType.Symlink -> R.string.sftp_symlink_badge
            FileEntryType.Other -> R.string.sftp_other_badge
        },
    )
