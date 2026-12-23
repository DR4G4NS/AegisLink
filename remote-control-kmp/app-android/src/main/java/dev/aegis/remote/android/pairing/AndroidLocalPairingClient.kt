package dev.aegis.remote.android.pairing

import dev.aegis.remote.core.pairing.LanRegisterRequest
import dev.aegis.remote.core.pairing.LanRegisterResponse
import dev.aegis.remote.core.pairing.LocalPairingClient
import dev.aegis.remote.core.pairing.LocalPairingPayload
import dev.aegis.remote.core.pairing.LocalPairingRequestBody
import dev.aegis.remote.core.pairing.LocalPairingResponse
import dev.aegis.remote.core.pairing.LocalPairingStatusResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

class AndroidLocalPairingClient(
    private val json: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        },
    private val connectTimeoutMillis: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMillis: Int = READ_TIMEOUT_MS,
    private val submitReadTimeoutMillis: Int = SUBMIT_READ_TIMEOUT_MS,
    private val openProbeConnection: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection },
) : LocalPairingClient {
    private class PinnedTls(
        val fingerprint: String,
        val factory: SSLSocketFactory,
        val verifier: HostnameVerifier,
    )

    // Publish both checks together, including when the operator switches to another QR.
    @Volatile
    private var pinnedTls: PinnedTls? = null

    private var cachedTls: PinnedTls? = null

    @Synchronized
    override fun pinServerFingerprint(fingerprint: String): LocalPairingClient = apply { pinnedTls = tlsFor(fingerprint) }

    // Each probe keeps its own immutable snapshot, even when two PCs share a rediscovery client.
    @Synchronized
    private fun tlsFor(fingerprint: String): PinnedTls {
        val normalized = normalizeCertificateFingerprint(fingerprint)
        cachedTls?.takeIf { it.fingerprint == normalized }?.let { return it }
        val trustManager = pinnedCertificateTrustManager(normalized)
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
        val tls =
            PinnedTls(normalized, context.socketFactory) { _, session ->
                val certificate = session.peerCertificates.firstOrNull() as? X509Certificate ?: return@PinnedTls false
                matchesCertificateFingerprint(certificate.encoded, normalized)
            }
        cachedTls = tls
        return tls
    }

    override suspend fun fetchPayload(pairingUrl: String): LocalPairingPayload =
        probe {
            endpoint(pairingUrl, "/pairing/payload")
        }

    override suspend fun requestPairing(
        pairingUrl: String,
        request: LocalPairingRequestBody,
    ): LocalPairingResponse =
        withContext(Dispatchers.IO) {
            post(endpoint(pairingUrl, "/pairing/requests"), json.encodeToString(request))
        }

    override suspend fun getPairingStatus(
        pairingUrl: String,
        requestId: String,
    ): LocalPairingStatusResponse =
        probe {
            require(requestId.matches(REQUEST_ID_PATTERN)) { "Invalid local pairing request id" }
            endpoint(pairingUrl, "/pairing/requests/$requestId")
        }

    suspend fun registerLan(
        pairingUrl: String,
        request: LanRegisterRequest,
        expectedPin: String? = null,
    ): LanRegisterResponse =
        withContext(Dispatchers.IO) {
            val pin = expectedPin?.let(::tlsFor) ?: pinnedTls ?: error("LOCAL_TLS_FINGERPRINT_REQUIRED")
            val response =
                probe<LanRegisterResponse>(pin, json.encodeToString(request)) {
                    endpoint(pairingUrl, "/lan/register", pairedHost = pin)
                }
            check(response.fingerprint == request.fingerprint && normalizeCertificateFingerprint(response.tlsPin) == pin.fingerprint) {
                "LOCAL_TLS_FINGERPRINT_MISMATCH"
            }
            response
        }

    // Opening a URL may block on DNS. Keep that work off the caller and disconnect any in-flight read.
    private suspend inline fun <reified T> probe(
        pin: PinnedTls? = pinnedTls,
        body: String? = null,
        crossinline endpoint: () -> URI,
    ): T =
        suspendCancellableCoroutine { result ->
            HTTP_IO.execute {
                if (!result.isActive) return@execute
                result.resumeWith(
                    runCatching {
                        val connection = openProbeConnection(endpoint())
                        result.invokeOnCancellation {
                            HTTP_IO.execute { runCatching { connection.disconnect() } }
                        }
                        try {
                            if (!result.isActive) return@execute
                            connection.requestMethod = if (body == null) "GET" else "POST"
                            connection.configure(readTimeoutMillis, pin)
                            if (body != null) connection.writeJson(body)
                            connection.readJson<T>(decodeClientErrorBody = body != null)
                        } finally {
                            connection.disconnect()
                        }
                    },
                )
            }
        }

    private inline fun <reified T> post(
        uri: URI,
        body: String,
    ): T {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            // Creating a request is intentionally not retried: once the body reaches the PC,
            // retrying it could create a second approval card. Keep the original response
            // alive longer instead so a briefly busy desktop can return the one request id.
            connection.configure(submitReadTimeoutMillis)
            connection.writeJson(body)
            connection.readJson(decodeClientErrorBody = true)
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.writeJson(body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setFixedLengthStreamingMode(bytes.size)
        outputStream.use { output -> output.write(bytes) }
    }

    private fun HttpURLConnection.configure(
        responseTimeoutMillis: Int,
        pin: PinnedTls? = pinnedTls,
    ) {
        connectTimeout = connectTimeoutMillis
        readTimeout = responseTimeoutMillis
        instanceFollowRedirects = false
        useCaches = false
        setRequestProperty("Accept", "application/json")
        if (this is HttpsURLConnection) {
            checkNotNull(pin) { "LOCAL_TLS_FINGERPRINT_REQUIRED" }
            sslSocketFactory = pin.factory
            hostnameVerifier = pin.verifier
        }
    }

    private inline fun <reified T> HttpURLConnection.readJson(decodeClientErrorBody: Boolean = false): T {
        val code = responseCode
        val stream = if (code in 200..299) inputStream else errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use(::readBoundedText).orEmpty()
        if (code !in 200..299) {
            if (decodeClientErrorBody && code in 400..499 && body.isNotBlank()) {
                runCatching { json.decodeFromString<T>(body) }.getOrNull()?.let { structuredError ->
                    return structuredError
                }
            }
            val serverMessage = jsonMessage(body)
            val message =
                when {
                    code in 300..399 -> "Pairing server redirects are not allowed"
                    !serverMessage.isNullOrBlank() -> serverMessage
                    body.isNotBlank() -> body.take(256)
                    else -> "Pairing server returned an empty error response"
                }
            throw LocalPairingHttpException(code, message)
        }
        require(body.isNotBlank()) { "Pairing server returned an empty response" }
        return runCatching { json.decodeFromString<T>(body) }
            .getOrElse { error -> throw IllegalStateException("Pairing server returned invalid JSON", error) }
    }

    private fun jsonMessage(body: String): String? =
        runCatching {
            json
                .parseToJsonElement(body)
                .jsonObject["message"]
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()

    private fun endpoint(
        baseUrl: String,
        path: String,
        pairedHost: PinnedTls? = null,
    ): URI {
        val base = normalizeLocalPairingBaseUrl(baseUrl, allowPublicAddress = pairedHost != null)
        return URI(base.scheme, null, base.host, base.port, path, null, null)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val SUBMIT_READ_TIMEOUT_MS = 30_000
        private const val MAX_RESPONSE_CHARS = 64 * 1024
        private val HTTP_IO = Dispatchers.IO.asExecutor()
        private val REQUEST_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")

        private fun readBoundedText(reader: java.io.BufferedReader): String {
            val buffer = CharArray(2_048)
            val result = StringBuilder()
            while (result.length <= MAX_RESPONSE_CHARS) {
                val count = reader.read(buffer)
                if (count < 0) break
                result.append(buffer, 0, count)
            }
            require(result.length <= MAX_RESPONSE_CHARS) { "Pairing server response is too large" }
            return result.toString()
        }
    }
}

internal fun matchesCertificateFingerprint(
    certificateDer: ByteArray,
    expectedBase64: String,
): Boolean {
    val expected = decodeCertificateFingerprint(expectedBase64) ?: return false
    val actual = MessageDigest.getInstance("SHA-256").digest(certificateDer)
    return MessageDigest.isEqual(expected, actual)
}

internal fun pinnedCertificateTrustManager(fingerprint: String): X509TrustManager {
    val expected = normalizeCertificateFingerprint(fingerprint)
    return object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

        override fun checkClientTrusted(
            chain: Array<X509Certificate>,
            authType: String,
        ) {
            // This client-only trust manager pins the PC. It never authorizes a TLS client.
            throw java.security.cert.CertificateException("LOCAL_TLS_CLIENT_CERTIFICATE_UNSUPPORTED")
        }

        override fun checkServerTrusted(
            chain: Array<X509Certificate>,
            authType: String,
        ) {
            val certificate = chain.firstOrNull() ?: throw java.security.cert.CertificateException("LOCAL_TLS_CERTIFICATE_MISSING")
            if (!matchesCertificateFingerprint(certificate.encoded, expected)) {
                throw java.security.cert.CertificateException("LOCAL_TLS_FINGERPRINT_MISMATCH")
            }
        }
    }
}

internal fun normalizeCertificateFingerprint(fingerprint: String): String {
    val digest = decodeCertificateFingerprint(fingerprint.trim().removePrefix("SHA256:"))
    require(digest != null && digest.size == 32) {
        "Invalid local TLS certificate fingerprint"
    }
    return Base64.getEncoder().withoutPadding().encodeToString(digest)
}

private fun decodeCertificateFingerprint(value: String): ByteArray? =
    runCatching { Base64.getDecoder().decode(value) }
        .recoverCatching { Base64.getUrlDecoder().decode(value) }
        .getOrNull()

class LocalPairingHttpException(
    val statusCode: Int,
    val serverMessage: String,
) : IllegalStateException("Pairing failed (HTTP $statusCode): $serverMessage")

internal data class LocalPairingPollingPolicy(
    val deadlineMillis: Long = 240_000L,
    val pollIntervalMillis: Long = 1_000L,
    val maximumRetryDelayMillis: Long = 4_000L,
) {
    init {
        require(deadlineMillis > 0) { "Pairing polling deadline must be positive" }
        require(pollIntervalMillis > 0) { "Pairing polling interval must be positive" }
        require(maximumRetryDelayMillis >= pollIntervalMillis) {
            "Maximum pairing retry delay must not be shorter than the polling interval"
        }
    }

    // Keep early approvals responsive, then return to one status check per second.
    fun intervalAt(elapsedMillis: Long): Long = if (elapsedMillis < 5_000L) minOf(pollIntervalMillis, 350L) else pollIntervalMillis
}

internal sealed interface LocalPairingPollingEvent {
    data class Pending(
        val response: LocalPairingStatusResponse,
    ) : LocalPairingPollingEvent

    data class RetryingConnection(
        val failure: Throwable,
        val consecutiveFailureCount: Int,
        val nextDelayMillis: Long,
    ) : LocalPairingPollingEvent
}

internal sealed interface LocalPairingPollingOutcome {
    data class Terminal(
        val response: LocalPairingStatusResponse,
    ) : LocalPairingPollingOutcome

    data class DeadlineExceeded(
        val lastNetworkFailure: Throwable?,
    ) : LocalPairingPollingOutcome
}

/**
 * Polls one already-created desktop request until it reaches a terminal decision.
 *
 * Only idempotent status reads are retried. A transient timeout therefore never submits a
 * duplicate approval request. Cancellation is always propagated so leaving the screen cannot
 * be misreported as a pairing failure.
 */
internal suspend fun awaitLocalPairingDecision(
    client: LocalPairingClient,
    pairingUrl: String,
    requestId: String,
    policy: LocalPairingPollingPolicy = LocalPairingPollingPolicy(),
    monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    onEvent: (LocalPairingPollingEvent) -> Unit = {},
): LocalPairingPollingOutcome {
    val startedAt = monotonicMillis()
    var nextDelayMillis = policy.intervalAt(0L)
    var consecutiveFailures = 0
    var lastNetworkFailure: Throwable? = null

    while (true) {
        val elapsed = (monotonicMillis() - startedAt).coerceAtLeast(0L)
        val remaining = policy.deadlineMillis - elapsed
        if (remaining <= 0L) {
            return LocalPairingPollingOutcome.DeadlineExceeded(lastNetworkFailure)
        }
        delay(nextDelayMillis.coerceAtMost(remaining))
        if (monotonicMillis() - startedAt >= policy.deadlineMillis) {
            return LocalPairingPollingOutcome.DeadlineExceeded(lastNetworkFailure)
        }

        val response =
            try {
                client.getPairingStatus(pairingUrl, requestId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (!failure.isTransientLocalPairingFailure()) throw failure
                lastNetworkFailure = failure
                consecutiveFailures += 1
                nextDelayMillis =
                    (policy.pollIntervalMillis shl consecutiveFailures.coerceAtMost(5))
                        .coerceAtMost(policy.maximumRetryDelayMillis)
                onEvent(
                    LocalPairingPollingEvent.RetryingConnection(
                        failure = failure,
                        consecutiveFailureCount = consecutiveFailures,
                        nextDelayMillis = nextDelayMillis,
                    ),
                )
                continue
            }

        consecutiveFailures = 0
        lastNetworkFailure = null
        nextDelayMillis = policy.intervalAt(monotonicMillis() - startedAt)
        if (response.status == dev.aegis.remote.core.pairing.LocalPairingRequestStatus.Pending) {
            onEvent(LocalPairingPollingEvent.Pending(response))
            continue
        }
        return LocalPairingPollingOutcome.Terminal(response)
    }
}

internal fun Throwable.isTransientLocalPairingFailure(): Boolean =
    when (this) {
        is SSLPeerUnverifiedException -> {
            false
        }

        is IOException -> {
            cause !is java.security.cert.CertificateException
        }

        is LocalPairingHttpException -> {
            statusCode == 408 || statusCode == 425 ||
                statusCode == 429 || statusCode in 500..599
        }

        else -> {
            cause?.takeIf { it !== this }?.isTransientLocalPairingFailure() == true
        }
    }

internal data class VerifiedLocalPairingEndpoint(
    val pairingUrl: String,
    val payload: LocalPairingPayload,
)

private const val PAIRING_CANDIDATE_STAGGER_MS = 200L

internal suspend fun resolveVerifiedLocalPairingEndpoint(
    pairingUrls: List<String>,
    expectedAgentFingerprint: String,
    expectedPairingCode: String,
    client: LocalPairingClient,
): VerifiedLocalPairingEndpoint {
    val candidates =
        pairingUrls
            .map { normalizeLocalPairingBaseUrl(it).toString() }
            .distinct()
    require(candidates.isNotEmpty()) { "Desktop pairing URL is required" }
    currentCoroutineContext().ensureActive()
    val pinnedClient = client.pinServerFingerprint(expectedAgentFingerprint)
    // Only GET challenges race. The signed QR caps the candidate count at eight.
    // Give the preferred LAN a head start and cancel the remaining probes on the first verified reply.
    val probes =
        channelFlow {
            candidates.forEachIndexed { index, candidate ->
                launch {
                    delay(index * PAIRING_CANDIDATE_STAGGER_MS)
                    send(candidate to runCatching { pinnedClient.fetchPayload(candidate) })
                }
            }
        }
    var lastConnectionFailure: Throwable? = null
    var identityFailure: Throwable? = null
    val verified =
        probes.firstOrNull { (candidate, result) ->
            val payload =
                result.getOrElse { error ->
                    if (error is CancellationException) throw error
                    lastConnectionFailure = error
                    return@firstOrNull false
                }
            identityFailure =
                when {
                    payload.agentFingerprint != expectedAgentFingerprint -> {
                        IllegalArgumentException("Desktop agent fingerprint does not match the scanned QR code at $candidate")
                    }

                    payload.pairingCode != expectedPairingCode -> {
                        IllegalArgumentException("Desktop pairing code changed at $candidate. Scan the current QR code again")
                    }

                    else -> {
                        return@firstOrNull true
                    }
                }
            false
        }
    if (verified != null) return VerifiedLocalPairingEndpoint(verified.first, verified.second.getOrThrow())
    throw identityFailure ?: IllegalStateException(
        "Could not reach the PC using any of the ${candidates.size} local network addresses in the QR code",
        lastConnectionFailure,
    )
}

internal fun normalizeLocalPairingBaseUrl(
    rawUrl: String,
    allowPublicAddress: Boolean = false,
): URI {
    val trimmed = rawUrl.trim().trimEnd('/')
    require(trimmed.isNotBlank()) { "Desktop pairing URL is required" }
    val withScheme = if (SCHEME_PATTERN.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
    val uri =
        runCatching { URI(withScheme) }
            .getOrElse { error -> throw IllegalArgumentException("Invalid desktop pairing URL", error) }
    val scheme = uri.scheme?.lowercase()
    require(scheme == "https") { "Local pairing URL must use HTTPS" }
    require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
        "Local pairing URL must not contain credentials, a query, or a fragment"
    }
    require(uri.path.isNullOrBlank() || uri.path == "/") { "Local pairing URL must not contain a path" }
    val host = requireNotNull(uri.host) { "Local pairing URL is missing a host" }
    require(uri.port == -1 || uri.port in 1..65_535) { "Local pairing URL has an invalid port" }
    // HTTPS is required above; an absent port always resolves to its standard port.
    val port = if (uri.port == -1) 443 else uri.port
    val addresses =
        runCatching { InetAddress.getAllByName(host).toList() }
            .getOrElse { error -> throw IllegalArgumentException("Could not resolve the desktop pairing host", error) }
    require(
        addresses.isNotEmpty() && addresses.none { it.isAnyLocalAddress || it.isMulticastAddress } &&
            (allowPublicAddress || addresses.all(::isAllowedLocalAddress)),
    ) {
        "Local pairing is allowed only on a private LAN or loopback address"
    }
    return URI(scheme, null, host, port, null, null, null)
}

private fun isAllowedLocalAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isMulticastAddress) return false
    if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
    if (address is Inet6Address) {
        val first = address.address.first().toInt() and 0xff
        return first and 0xfe == 0xfc
    }
    if (address is Inet4Address) {
        val bytes = address.address
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return first == 100 && second in 64..127
    }
    return false
}

private val SCHEME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
