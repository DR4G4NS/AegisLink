package dev.aegis.remote.desktop.agent

import dev.aegis.remote.relayclient.RelayEventStreamClosedException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopRelayReconnectPolicyTest {
    private val policy = BoundedDesktopRelayReconnectPolicy(offlineProbeMillis = 60_000L)

    @Test
    fun offlineProbeStartsOnlyAfterTheFastRetryBudget() {
        val errors = listOf(ConnectException(), UnknownHostException(), NoRouteToHostException(), SocketTimeoutException())
        errors.forEach { failure ->
            assertEquals(1_000L, policy.retryDelayFor(failure, 0))
            assertEquals(15_000L, policy.retryDelayFor(failure, 7))
            assertEquals(60_000L, policy.retryDelayFor(failure, 8))
            assertEquals(60_000L, policy.retryDelayFor(IOException(failure), 30))
            assertNull(BoundedDesktopRelayReconnectPolicy().retryDelayFor(failure, 8))
        }
    }

    @Test
    fun noPollingForIdentityRejectionsTlsOrRepeatedSocketClosures() {
        val tls = SSLHandshakeException("certificate").apply { initCause(SocketTimeoutException()) }
        assertNull(policy.retryDelayFor(tls, 0))
        assertNull(policy.retryDelayFor(tls, 8))
        assertNull(policy.retryDelayFor(IllegalArgumentException("identity"), 8))
        assertNull(policy.retryDelayFor(RelayEventStreamClosedException(), 8))
        assertNull(policy.retryDelayFor(IOException(), 8))
    }
}
