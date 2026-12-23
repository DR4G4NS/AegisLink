package dev.aegis.remote.android.home

import dev.aegis.remote.core.model.RelayDeviceId
import dev.aegis.remote.core.relay.RelayAuthToken
import dev.aegis.remote.core.relay.RelayDeviceEvent
import dev.aegis.remote.core.relay.RelayDeviceEventChannel
import dev.aegis.remote.core.relay.RelayRegistration
import dev.aegis.remote.core.session.ExponentialBackoffReconnectionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidRelayCoordinatorTest {
    private val policy = ExponentialBackoffReconnectionManager(baseDelayMillis = 100L, maxAttempts = 2)
    private val registration = RelayRegistration(RelayDeviceId("phone"), RelayAuthToken("test-only", 1_000L))
    private val registered =
        RelayUiState(
            relayUrl = "https://relay.example.test",
            phoneRelayDeviceId = "phone",
            registered = true,
            tokenExpiresAtEpochMillis = 1_000L,
            approvedSessionIdsByRelayDevice = mapOf("pc" to "session"),
            turnCredentialRef = "credential",
            lastSessionApproved = true,
        )

    @Test
    fun registrationChangesResetOnlyRelayCredentialsAndSessions() {
        val changes =
            listOf(
                registered.copy(relayUrl = "https://other.example.test"),
                registered.copy(phoneName = "New phone"),
                registered.copy(phoneRelayDeviceId = "new-phone"),
                registered.copy(enabled = !registered.enabled),
            )
        changes.forEach { draft ->
            val edited = registered.withRelayDraft(draft)
            assertFalse(edited.registered)
            assertFalse(edited.lastSessionApproved)
            assertTrue(edited.approvedSessionIdsByRelayDevice.isEmpty())
            assertNull(edited.tokenExpiresAtEpochMillis)
            assertNull(edited.turnCredentialRef)
        }
        assertEquals("", registered.withRelayDraft(changes.first()).phoneRelayDeviceId)
        val pcEdited = registered.withRelayDraft(registered.copy(pcRelayDeviceId = "pc-2", registered = false))
        assertTrue(pcEdited.registered)
        assertEquals(registered.approvedSessionIdsByRelayDevice, pcEdited.approvedSessionIdsByRelayDevice)
    }

    @Test
    fun failedRegistrationsNeverReopenEventsAndStopAtBackoffLimit() =
        runTest {
            val calls = mutableListOf<String>()
            monitorRelayEvents(
                policy,
                isCurrent = { true },
                register = {
                    calls += "register"
                    error("offline")
                },
                openEvents = {
                    calls += "open"
                    closedChannel()
                },
                onEvent = { error("No events expected") },
                onRestored = { error("No registration succeeded") },
                onDisconnected = { calls += "retry=$it" },
            )
            assertEquals(listOf("open", "retry=true", "register", "retry=true", "register", "retry=false"), calls)
            assertEquals(300L, testScheduler.currentTime)
        }

    @Test
    fun lateRegistrationFromPreviousHostCannotRestoreOrOpenEvents() =
        runTest {
            var current = true
            var opened = 0
            monitorRelayEvents(
                policy,
                isCurrent = { current },
                register = {
                    current = false
                    registration
                },
                openEvents = {
                    opened++
                    closedChannel()
                },
                onEvent = { error("No events expected") },
                onRestored = { error("Previous account must stay disconnected") },
                onDisconnected = { assertTrue(it) },
            )
            assertEquals(1, opened)
        }

    @Test
    fun cancellationClosesOnlyTheCurrentEventChannelWithoutRetrying() =
        runTest {
            var closed = false
            val channel =
                object : RelayDeviceEventChannel {
                    override val incoming = flow<RelayDeviceEvent> { awaitCancellation() }

                    override suspend fun close() {
                        closed = true
                    }
                }
            val monitor =
                launch {
                    monitorRelayEvents(
                        policy,
                        isCurrent = { true },
                        register = { error("No retry expected") },
                        openEvents = { channel },
                        onEvent = {},
                        onRestored = {},
                        onDisconnected = { error("User cancellation is not an outage") },
                    )
                }
            runCurrent()
            monitor.cancelAndJoin()
            assertTrue(closed)
        }

    private fun closedChannel(): RelayDeviceEventChannel =
        object : RelayDeviceEventChannel {
            override val incoming = emptyFlow<RelayDeviceEvent>()

            override suspend fun close() = Unit
        }
}
