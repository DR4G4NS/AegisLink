package dev.aegis.remote.android.home

import android.content.ContentResolver
import android.content.res.Resources
import android.net.Uri
import android.provider.OpenableColumns
import dev.aegis.remote.android.R
import dev.aegis.remote.core.model.FileEntry
import dev.aegis.remote.core.sftp.SftpSession
import dev.aegis.remote.core.sftp.SftpTransferCancellation
import dev.aegis.remote.core.sftp.TransferProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Owns SFTP transfer jobs and the cancellation boundary for one session. */
internal class SftpTransferCoordinator(
    private val strings: () -> Resources,
    private val state: kotlinx.coroutines.flow.StateFlow<AndroidHomeUiState>,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val contentResolver: ContentResolver,
    private val updateState: ((AndroidHomeUiState) -> AndroidHomeUiState) -> Unit,
    private val sessionProvider: () -> SftpSession?,
    private val isCurrentListing: (SftpSession, Long, Long, String) -> Boolean,
    private val connectionGeneration: () -> Long,
    private val navigationGeneration: () -> Long,
    private val normalizePath: (String, String) -> String?,
    private val childPath: (String, String, String) -> String?,
) {
    private var transferJob: Job? = null

    fun uploadFile() {
        val session = sessionProvider() ?: return
        val sftp = state.value.sftp
        val localPath = sftp.transferLocalPath.trim()
        if (localPath.isBlank()) {
            updateState { it.copy(sftp = it.sftp.copy(message = strings().getString(R.string.status_sftp_upload_paths))) }
            return
        }
        val remotePath =
            normalizePath(
                sftp.transferRemotePath,
                strings().getString(R.string.status_sftp_upload_paths),
            ) ?: return
        startTransfer(strings().getString(R.string.status_sftp_upload_to, localPath, remotePath)) { session.upload(localPath, remotePath) }
    }

    fun uploadPickedDocument(uri: String) = uploadPickedDocuments(listOf(uri))

    // Batch upload keeps validation, queueing, progress, and completion of one
    // user gesture in a single flow; splitting it would hide the ordering.
    @Suppress("CyclomaticComplexMethod")
    fun uploadPickedDocuments(uris: List<String>) {
        val unique = uris.map(String::trim).filter { it.isNotEmpty() }.distinct()
        if (unique.isEmpty()) return
        val session = sessionProvider() ?: return
        val currentSftp = state.value.sftp
        if (currentSftp.loading || currentSftp.operationBusy || currentSftp.transferBusy) return
        val uploads = unique.mapNotNull(::resolvePickedUpload)
        if (uploads.isEmpty()) return
        val path = currentSftp.path
        val currentConnectionGeneration = connectionGeneration()
        val currentNavigationGeneration = navigationGeneration()
        updateState {
            it.copy(
                sftp =
                    it.sftp.copy(
                        transferBusy = true,
                        transferProgressText = "0 bytes",
                        selectedEntry = null,
                        transferLocalPath = uploads.first().localUri,
                        transferRemotePath = uploads.first().remotePath,
                        message =
                            if (uploads.size == 1) {
                                strings().getString(R.string.status_sftp_uploading, uploads.first().remotePath)
                            } else {
                                strings().getString(R.string.status_sftp_upload_start, uploads.size)
                            },
                    ),
            )
        }
        transferJob =
            scope.launch {
                try {
                    runCatching {
                        uploads.forEachIndexed { index, upload ->
                            val startedMessage =
                                if (uploads.size == 1) {
                                    strings().getString(R.string.status_sftp_uploading, upload.remotePath)
                                } else {
                                    strings().getString(R.string.status_sftp_upload_item, index + 1, uploads.size, upload.displayName)
                                }
                            updateState {
                                it.copy(
                                    sftp =
                                        it.sftp.copy(
                                            transferLocalPath = upload.localUri,
                                            transferRemotePath = upload.remotePath,
                                            message = startedMessage,
                                        ),
                                )
                            }
                            collectTransferProgress(
                                session = session,
                                path = path,
                                connectionGeneration = currentConnectionGeneration,
                                navigationGeneration = currentNavigationGeneration,
                                startedMessage = startedMessage,
                                transfer = { session.upload(upload.localUri, upload.remotePath) },
                            )
                        }
                        if (isCurrentListing(session, currentConnectionGeneration, currentNavigationGeneration, path)) {
                            val refresh = runCatching { session.list(path) }
                            if (isCurrentListing(session, currentConnectionGeneration, currentNavigationGeneration, path)) {
                                val message =
                                    refresh.exceptionOrNull()?.let { error ->
                                        strings().getString(R.string.status_sftp_transfer_refresh, error.message)
                                    } ?: strings().getQuantityString(R.plurals.status_sftp_uploaded, uploads.size, uploads.size)
                                updateState {
                                    it.copy(
                                        sftp =
                                            it.sftp.copy(
                                                transferBusy = false,
                                                entries = refresh.getOrNull() ?: it.sftp.entries,
                                                selectedEntry = null,
                                                message = message,
                                            ),
                                    )
                                }
                            }
                        }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        if (isCurrentListing(session, currentConnectionGeneration, currentNavigationGeneration, path)) {
                            val message = error.message ?: strings().getString(R.string.status_sftp_transfer_failed)
                            updateState { it.copy(sftp = it.sftp.copy(transferBusy = false, message = message)) }
                        }
                    }
                } finally {
                    if (currentConnectionGeneration == connectionGeneration()) transferJob = null
                }
            }
    }

    private fun resolvePickedUpload(uri: String): PickedSftpUpload? {
        val parsedUri =
            runCatching { Uri.parse(uri) }
                .onFailure { error ->
                    updateState { it.copy(sftp = it.sftp.copy(message = error.message ?: strings().getString(R.string.status_sftp_invalid_doc))) }
                }.getOrNull() ?: return null
        val displayName =
            runCatching {
                contentResolver
                    .query(parsedUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                    }
            }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: parsedUri.lastPathSegment?.substringAfterLast('/')
                ?: "upload"
        val safeName =
            displayName
                .replace('/', '_')
                .replace('\\', '_')
                .take(MAX_REMOTE_PICKED_FILE_NAME_LENGTH)
                .ifEmpty { "upload" }
        val remotePath =
            childPath(
                state.value.sftp.path,
                safeName,
                strings().getString(R.string.status_sftp_no_name),
            ) ?: return null
        return PickedSftpUpload(parsedUri.toString(), remotePath, safeName)
    }

    private data class PickedSftpUpload(
        val localUri: String,
        val remotePath: String,
        val displayName: String,
    )

    fun downloadFile() {
        val session = sessionProvider() ?: return
        val sftp = state.value.sftp
        val localPath = sftp.transferLocalPath.trim()
        if (localPath.isBlank()) {
            updateState { it.copy(sftp = it.sftp.copy(message = strings().getString(R.string.status_sftp_download_paths))) }
            return
        }
        val remotePath =
            normalizePath(
                sftp.transferRemotePath,
                strings().getString(R.string.status_sftp_download_paths),
            ) ?: return
        startTransfer(strings().getString(R.string.status_sftp_downloading, remotePath, localPath)) { session.download(remotePath, localPath) }
    }

    fun downloadPickedDocument(
        uri: String,
        requestedRemotePath: String,
    ) {
        val remotePath =
            normalizePath(
                requestedRemotePath,
                strings().getString(R.string.status_sftp_choose),
            ) ?: return
        if (remotePath.isEmpty()) {
            updateState {
                it.copy(sftp = it.sftp.copy(message = strings().getString(R.string.status_sftp_choose)))
            }
            return
        }
        updateState {
            it.copy(
                sftp = it.sftp.copy(transferLocalPath = uri, transferRemotePath = remotePath),
            )
        }
        downloadFile()
    }

    fun cancel(): Job? {
        val current = transferJob
        transferJob = null
        current?.cancel()
        return current
    }

    private fun startTransfer(
        startedMessage: String,
        transfer: () -> Flow<TransferProgress>,
    ) {
        val session = sessionProvider() ?: return
        val currentSftp = state.value.sftp
        if (currentSftp.loading || currentSftp.operationBusy || currentSftp.transferBusy) return
        val path = currentSftp.path
        val currentConnectionGeneration = connectionGeneration()
        val currentNavigationGeneration = navigationGeneration()
        updateState {
            it.copy(
                sftp =
                    it.sftp.copy(
                        transferBusy = true,
                        transferProgressText = "0 bytes",
                        message = startedMessage,
                    ),
            )
        }
        transferJob =
            scope.launch {
                runTransfer(
                    session = session,
                    path = path,
                    connectionGeneration = currentConnectionGeneration,
                    navigationGeneration = currentNavigationGeneration,
                    startedMessage = startedMessage,
                    transfer = transfer,
                )
            }
    }

    private suspend fun runTransfer(
        session: SftpSession,
        path: String,
        connectionGeneration: Long,
        navigationGeneration: Long,
        startedMessage: String,
        transfer: () -> Flow<TransferProgress>,
    ) {
        try {
            runCatching {
                collectTransferProgress(session, path, connectionGeneration, navigationGeneration, startedMessage, transfer)
                if (isCurrentListing(session, connectionGeneration, navigationGeneration, path)) {
                    val refresh = runCatching { session.list(path) }
                    if (isCurrentListing(session, connectionGeneration, navigationGeneration, path)) {
                        updateState {
                            it.copy(
                                sftp =
                                    it.sftp.copy(
                                        transferBusy = false,
                                        entries = refresh.getOrNull() ?: it.sftp.entries,
                                        selectedEntry = null,
                                        message =
                                            refresh.exceptionOrNull()?.let { error ->
                                                strings().getString(R.string.status_sftp_transfer_refresh, error.message)
                                            } ?: strings().getString(R.string.status_sftp_complete),
                                    ),
                            )
                        }
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (isCurrentListing(session, connectionGeneration, navigationGeneration, path)) {
                    val message = error.message ?: strings().getString(R.string.status_sftp_transfer_failed)
                    updateState { it.copy(sftp = it.sftp.copy(transferBusy = false, message = message)) }
                }
            }
        } finally {
            if (connectionGeneration == connectionGeneration()) transferJob = null
        }
    }

    private suspend fun collectTransferProgress(
        session: SftpSession,
        path: String,
        connectionGeneration: Long,
        navigationGeneration: Long,
        startedMessage: String,
        transfer: () -> Flow<TransferProgress>,
    ) {
        transfer().collect { progress ->
            if (!isCurrentListing(session, connectionGeneration, navigationGeneration, path)) return@collect
            updateState {
                it.copy(
                    sftp =
                        it.sftp.copy(
                            transferBusy = true,
                            transferProgressText = progress.label(),
                            message = if (progress.done) strings().getString(R.string.status_sftp_refresh_folder) else startedMessage,
                        ),
                )
            }
        }
    }

    private fun TransferProgress.label(): String {
        val total = totalBytes
        val progress =
            if (total != null && total > 0) {
                val percent = (bytesTransferred * 100 / total).coerceIn(0, 100)
                "$bytesTransferred / $total bytes ($percent%)"
            } else {
                "$bytesTransferred bytes"
            }
        return if (done) strings().getString(R.string.status_sftp_progress_done, progress) else progress
    }

    private companion object {
        const val MAX_REMOTE_PICKED_FILE_NAME_LENGTH = 255
    }
}
