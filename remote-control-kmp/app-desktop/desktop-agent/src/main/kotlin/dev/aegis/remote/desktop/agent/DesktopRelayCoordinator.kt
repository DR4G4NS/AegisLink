package dev.aegis.remote.desktop.agent

import dev.aegis.remote.core.relay.RelayDeviceEvent
import dev.aegis.remote.core.relay.RelayRegistration
import dev.aegis.remote.relayclient.RelayEventStreamClosedException
import dev.aegis.remote.relayclient.RelayIdentityRotationPendingException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.FileSystemException
import javax.net.ssl.SSLException

/** Registration and the event socket share a bounded fast retry budget.
 * A failed registration must never be followed by a socket using stale credentials.
 */
internal class DesktopRelayCoordinator(
    private val connector: DesktopRelayConnector,
    private val reconnectionPolicy: DesktopRelayReconnectPolicy,
    private val register: suspend () -> RelayRegistration,
    private val onConnected: (RelayRegistration, Boolean) -> Unit,
    private val onFailure: (Throwable, Long?) -> Unit,
    private val onEvent: (RelayDeviceEvent) -> Unit,
) {
    suspend fun monitor(alreadyRegistered: Boolean) {
        var attempt = 0
        var needsRegistration = !alreadyRegistered
        while (true) {
            currentCoroutineContext().ensureActive()
            val result =
                runCatching {
                    val registration = if (needsRegistration) withTimeout(RELAY_HANDSHAKE_TIMEOUT) { register() } else null
                    currentCoroutineContext().ensureActive()
                    val events = withTimeout(RELAY_HANDSHAKE_TIMEOUT) { connector.openDeviceEvents() }
                    currentCoroutineContext().ensureActive()
                    if (registration != null) onConnected(registration, attempt > 0)
                    events.collect { event ->
                        currentCoroutineContext().ensureActive()
                        attempt = 0
                        onEvent(event)
                    }
                }
            withContext(NonCancellable) {
                withTimeoutOrNull(DESKTOP_SHUTDOWN_TIMEOUT_MILLIS) { runCatching { connector.closeDeviceEvents() } }
            }
            val failure = result.exceptionOrNull() ?: return
            currentCoroutineContext().ensureActive()
            val wait = reconnectionPolicy.retryDelayFor(failure, attempt)
            onFailure(failure, wait)
            if (wait == null) return
            delay(wait)
            needsRegistration = true
            attempt += 1
        }
    }
}

internal fun Throwable.isRelayTransportFailure(): Boolean {
    if (this is RelayIdentityRotationPendingException) return false
    val causes = generateSequence(this) { it.cause }.take(8).toList()
    if (causes.any { it is SSLException || it is FileSystemException || it is FileNotFoundException }) return false
    return causes.any { it is IOException || it is TimeoutCancellationException || it is RelayEventStreamClosedException }
}

private const val RELAY_HANDSHAKE_TIMEOUT = 30_000L
