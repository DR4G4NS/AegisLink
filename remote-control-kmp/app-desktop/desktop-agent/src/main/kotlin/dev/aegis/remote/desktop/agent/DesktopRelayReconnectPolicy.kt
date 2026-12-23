package dev.aegis.remote.desktop.agent

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

interface DesktopRelayReconnectPolicy {
    val offlineProbeMillis: Long? get() = null

    fun shouldRetry(attempt: Int): Boolean

    fun nextDelayMillis(attempt: Int): Long
}

class BoundedDesktopRelayReconnectPolicy(
    private val baseDelayMillis: Long = 1_000,
    private val maxDelayMillis: Long = 15_000,
    private val maxAttempts: Int = 8,
    override val offlineProbeMillis: Long? = null,
) : DesktopRelayReconnectPolicy {
    override fun shouldRetry(attempt: Int): Boolean = attempt < maxAttempts

    override fun nextDelayMillis(attempt: Int): Long {
        val multiplier = 1L shl attempt.coerceIn(0, 16)
        return (baseDelayMillis * multiplier).coerceAtMost(maxDelayMillis)
    }
}

/** An unattended PC can recover after a long network outage. Never poll for an
 * identity error, a server rejection or a repeatedly closed event stream.
 */
internal fun DesktopRelayReconnectPolicy.retryDelayFor(
    failure: Throwable,
    attempt: Int,
): Long? {
    if (!failure.isRelayTransportFailure()) return null
    if (shouldRetry(attempt)) return nextDelayMillis(attempt)
    val offline =
        generateSequence(failure) { it.cause }.take(8).any {
            it is ConnectException || it is NoRouteToHostException || it is UnknownHostException || it is SocketTimeoutException
        }
    return offlineProbeMillis?.takeIf { offline && it > 0L }
}
