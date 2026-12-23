package dev.aegis.remote.android.home

import android.content.res.Resources
import dev.aegis.remote.android.R
import dev.aegis.remote.android.security.AndroidRemoteOperationException
import dev.aegis.remote.android.terminal.AndroidSshTerminalClient
import dev.aegis.remote.core.model.ConnectionRouteType
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.session.ExponentialBackoffReconnectionManager
import dev.aegis.remote.core.session.SshRoutePlan
import dev.aegis.remote.core.terminal.SshTerminalClient
import dev.aegis.remote.core.terminal.TerminalFrame
import dev.aegis.remote.core.terminal.TerminalInput
import dev.aegis.remote.core.terminal.TerminalKeyStroke
import dev.aegis.remote.core.terminal.TerminalPtySize
import dev.aegis.remote.core.terminal.TerminalSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class TerminalCoordinator(
    private val strings: () -> Resources,
    private val state: StateFlow<AndroidHomeUiState>,
    private val scope: CoroutineScope,
    private val cleanupScope: CoroutineScope,
    private val terminalClient: SshTerminalClient,
    private val reconnectionManager: ExponentialBackoffReconnectionManager,
    private val resolveRoute: suspend (DeviceProfile) -> SshRoutePlan,
    private val onProfileConnected: suspend (DeviceProfileId, ConnectionRouteType) -> Unit,
    private val onSessionStarted: () -> Unit,
    private val onSessionIdle: () -> Unit,
    private val updateState: ((AndroidHomeUiState) -> AndroidHomeUiState) -> Unit,
) {
    private val terminalInputMutex = Mutex()
    private var activeTerminalSession: TerminalSession? = null
    private var terminalConnectionJob: Job? = null
    private var terminalResizeJob: Job? = null
    private var terminalGeneration = 0L

    val hasActiveSession: Boolean
        get() = activeTerminalSession != null

    fun start() {
        val current = state.value
        val profile = current.profiles.firstOrNull { it.id == current.selectedProfileId } ?: return
        if (!profile.permissions.terminal) {
            updateState { it.copy(errorMessage = strings().getString(R.string.status_ssh_forbidden)) }
            return
        }
        // Starting from idle must not initialize other coordinators or stop an unrelated service.
        stopSession(notifyIdle = terminalConnectionJob != null || hasActiveSession)
        val generation = terminalGeneration
        updateState {
            it.copy(
                screen = AndroidHomeScreenMode.Terminal,
                terminal = TerminalUiState(connecting = true, connectionEpoch = generation),
                errorMessage = null,
            )
        }
        terminalConnectionJob = scope.launch { runSession(profile, generation) }
    }

    private suspend fun runSession(
        profile: DeviceProfile,
        generation: Long,
    ) {
        var attempt = 0
        while (isCurrent(generation, profile.id)) {
            val result =
                runCatching {
                    // Re-evaluate both the route and authorization after a network change.
                    val route = resolveRoute(profile)
                    currentCoroutineContext().ensureActive()
                    val remote = terminalClient.connect(profile.copy(sshPort = route.host.port ?: profile.sshPort), route.host.host)
                    try {
                        currentCoroutineContext().ensureActive()
                        if (!isCurrent(generation, profile.id)) return
                        onProfileConnected(profile.id, route.route.type)
                        currentCoroutineContext().ensureActive()
                        if (!isCurrent(generation, profile.id)) return
                        activeTerminalSession = remote
                        onSessionStarted()
                        markConnected()
                        remote.output
                            .terminalFrames(
                                columns = { (terminalClient as? AndroidSshTerminalClient)?.initialSize?.columns ?: 80 },
                                clearEpoch = { state.value.terminal.clearEpoch },
                            ).collect { painted ->
                                attempt = 0
                                updateState {
                                    if (activeTerminalSession !== remote || it.terminal.clearEpoch != painted.epoch) return@updateState it
                                    it.copy(terminal = it.terminal.copy(frame = painted.frame))
                                }
                            }
                        remote.awaitExit()
                    } finally {
                        if (activeTerminalSession === remote) {
                            activeTerminalSession = null
                            terminalResizeJob?.cancel()
                        }
                        cleanupScope.launch { runCatching { remote.close() } }
                    }
                }
            currentCoroutineContext().ensureActive()
            if (!isCurrent(generation, profile.id)) return
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            val exit = result.getOrNull()
            if (exit != null && !exit.transportFailure) {
                finish(terminalExitLabel(exit))
                return
            }
            if (!scheduleRetry(error, attempt++)) return
        }
    }

    private fun markConnected() {
        updateState {
            it.copy(
                terminal = TerminalUiState(connected = true, connectionEpoch = it.terminal.connectionEpoch + 1),
                errorMessage = null,
            )
        }
    }

    private suspend fun scheduleRetry(
        error: Throwable?,
        attempt: Int,
    ): Boolean {
        val blocked = (error as? AndroidRemoteOperationException)?.failure?.retryable == false
        if (blocked || !reconnectionManager.shouldRetry(attempt + 1, System.currentTimeMillis())) {
            finish(strings().getString(if (blocked) R.string.console_blocked else R.string.console_unreachable))
            return false
        }
        updateState {
            it.copy(
                terminal =
                    it.terminal.copy(
                        connecting = true,
                        connected = false,
                        resizing = false,
                        notice = strings().getString(R.string.status_reconnecting),
                    ),
            )
        }
        delay(reconnectionManager.nextDelayMillis(attempt))
        return true
    }

    private fun finish(message: String) {
        onSessionIdle()
        updateState {
            it.copy(terminal = it.terminal.copy(connected = false, connecting = false, resizing = false, notice = message))
        }
    }

    private fun isCurrent(
        generation: Long,
        profileId: DeviceProfileId,
    ): Boolean = generation == terminalGeneration && state.value.screen == AndroidHomeScreenMode.Terminal && state.value.selectedProfileId == profileId

    private fun terminalExitLabel(exit: dev.aegis.remote.core.terminal.TerminalExit): String =
        when {
            exit.closedByClient -> strings().getString(R.string.status_ssh_closed)
            exit.status != null -> strings().getString(R.string.status_ssh_exit_status, exit.status)
            exit.signal != null -> strings().getString(R.string.status_ssh_exit_signal, exit.signal)
            else -> strings().getString(R.string.status_ssh_exited)
        }

    fun resize() {
        val terminal = state.value.terminal
        val cols = terminal.columns.toIntOrNull() ?: return
        val rows = terminal.rows.toIntOrNull() ?: return
        resizeTo(cols, rows, immediate = true)
    }

    fun autoResize(
        columns: Int,
        rows: Int,
    ) {
        if (columns !in 20..300 || rows !in 5..120) return
        (terminalClient as? AndroidSshTerminalClient)?.initialSize = TerminalPtySize(columns, rows)
        val current = state.value.terminal
        if (current.columns == columns.toString() && current.rows == rows.toString()) {
            terminalResizeJob?.cancel()
            return
        }
        resizeTo(columns, rows, immediate = false)
    }

    private fun resizeTo(
        columns: Int,
        rows: Int,
        immediate: Boolean,
    ) {
        val session = activeTerminalSession ?: return
        if (columns !in 20..300 || rows !in 5..120) return
        terminalResizeJob?.cancel()
        terminalResizeJob =
            scope.launch {
                if (!immediate) delay(120L)
                if (activeTerminalSession !== session) return@launch
                val result = runCatching { session.resize(columns, rows) }
                currentCoroutineContext().ensureActive()
                if (activeTerminalSession !== session) return@launch
                updateState {
                    val next =
                        if (result.isSuccess) {
                            it.terminal.copy(columns = columns.toString(), rows = rows.toString())
                        } else {
                            it.terminal.copy(notice = strings().getString(R.string.console_resize_failed))
                        }
                    it.copy(terminal = next)
                }
            }
    }

    fun clearOutput() {
        updateState {
            it.copy(terminal = it.terminal.copy(frame = TerminalFrame(), clearEpoch = it.terminal.clearEpoch + 1))
        }
    }

    fun sendInput() {
        val input = state.value.terminal.input
        if (input.isNotEmpty()) write((input + "\r").encodeToByteArray(), input)
    }

    fun sendText(text: String) {
        if (text.isNotEmpty()) write(text.replace("\r\n", "\n").replace('\n', '\r').encodeToByteArray())
    }

    fun sendKey(key: TerminalKeyStroke) {
        if (key == TerminalKeyStroke.ClearScreen) clearOutput()
        write(key.bytes())
    }

    private fun write(
        bytes: ByteArray,
        submitted: String? = null,
    ) {
        val session = activeTerminalSession ?: return
        scope.launch {
            runCatching {
                terminalInputMutex.withLock {
                    if (session !== activeTerminalSession) return@launch
                    session.send(TerminalInput(bytes))
                }
            }.onSuccess {
                if (submitted != null && activeTerminalSession === session) {
                    updateState { if (it.terminal.input != submitted) it else it.copy(terminal = it.terminal.copy(input = "")) }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (session === activeTerminalSession) {
                    updateState { it.copy(terminal = it.terminal.copy(notice = strings().getString(R.string.console_write_failed))) }
                }
            }
        }
    }

    private fun stopSession(notifyIdle: Boolean = true) {
        terminalGeneration++
        terminalResizeJob?.cancel()
        terminalResizeJob = null
        terminalConnectionJob?.cancel()
        terminalConnectionJob = null
        activeTerminalSession = null
        if (notifyIdle) onSessionIdle()
    }

    fun close() {
        stopSession()
        updateState { it.copy(screen = AndroidHomeScreenMode.Detail, terminal = TerminalUiState()) }
    }
}
