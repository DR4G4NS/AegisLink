package dev.aegis.remote.android.home

import dev.aegis.remote.android.ui.terminal.ConsoleConnection
import dev.aegis.remote.android.ui.terminal.connectionStatus
import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.DevicePermissions
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.session.ExponentialBackoffReconnectionManager
import dev.aegis.remote.core.terminal.SshTerminalClient
import dev.aegis.remote.core.terminal.TerminalSession
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TerminalStartupTest {
    @Test
    fun firstOpenSkipsIdleCallbackButReplacingAndClosingStillCleanUp() =
        runTest {
            val profile =
                DeviceProfile(
                    id = DeviceProfileId("pc"),
                    displayName = "PC",
                    localHost = HostAddress("127.0.0.1", 48291),
                    username = "local",
                    authMethod = AuthMethod.PrivateKey,
                    permissions = DevicePermissions(terminal = true),
                )
            val state = MutableStateFlow(AndroidHomeUiState(profiles = listOf(profile), selectedProfileId = profile.id))
            var idleCalls = 0
            val coordinator =
                TerminalCoordinator(
                    strings = { error("No error expected") },
                    state = state,
                    scope = this,
                    cleanupScope = this,
                    terminalClient =
                        object : SshTerminalClient {
                            override suspend fun connect(
                                profile: DeviceProfile,
                                routeHost: String,
                            ): TerminalSession = error("Route still pending")
                        },
                    reconnectionManager = ExponentialBackoffReconnectionManager(),
                    resolveRoute = { awaitCancellation() },
                    onProfileConnected = { _, _ -> error("Unexpected connection") },
                    onSessionStarted = { error("Unexpected session") },
                    onSessionIdle = { idleCalls++ },
                    updateState = { update -> state.value = update(state.value) },
                )
            coordinator.start()
            assertEquals(0, idleCalls)
            assertEquals(ConsoleConnection.Preparing, state.value.terminal.connectionStatus(false))
            assertEquals(ConsoleConnection.Connecting, state.value.terminal.connectionStatus(true))
            coordinator.start()
            assertEquals(1, idleCalls)
            coordinator.close()
            assertEquals(2, idleCalls)
            assertEquals(AndroidHomeScreenMode.Detail, state.value.screen)
        }

    @Test
    fun connectedSessionDoesNotWaitForAnotherFrame() {
        assertEquals(ConsoleConnection.Connected, TerminalUiState(connected = true).connectionStatus(false))
    }
}
