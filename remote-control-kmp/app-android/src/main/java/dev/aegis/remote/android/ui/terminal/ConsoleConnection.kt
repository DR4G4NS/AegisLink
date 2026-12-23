package dev.aegis.remote.android.ui.terminal

import dev.aegis.remote.android.R
import dev.aegis.remote.android.home.TerminalUiState

internal enum class ConsoleConnection(
    val label: Int,
) {
    Preparing(R.string.terminal_connecting),
    Connecting(R.string.terminal_connecting),
    Connected(R.string.terminal_connected),
    Offline(R.string.terminal_offline),
}

internal fun TerminalUiState.connectionStatus(bodyReady: Boolean): ConsoleConnection =
    when {
        connected -> ConsoleConnection.Connected
        !bodyReady -> ConsoleConnection.Preparing
        connecting -> ConsoleConnection.Connecting
        else -> ConsoleConnection.Offline
    }
