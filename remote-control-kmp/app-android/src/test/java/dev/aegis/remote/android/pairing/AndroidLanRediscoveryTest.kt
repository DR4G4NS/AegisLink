package dev.aegis.remote.android.pairing

import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.DeviceId
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.DevicePublicIdentity
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.stableAdvertisedEndpoints
import dev.aegis.remote.core.pairing.LanAuthorizationStatus
import dev.aegis.remote.core.pairing.LanRegisterRequest
import dev.aegis.remote.core.pairing.LanRegisterResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.cert.Certificate
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidLanRediscoveryTest {
    private val urls = listOf("lan", "tailscale")
    private val pin = Base64.getEncoder().encodeToString(ByteArray(32) { 1 })
    private val request = LanRegisterRequest("pc", "phone")
    private val active =
        LanRegisterResponse(
            fingerprint = request.fingerprint,
            tlsPin = pin,
            port = 48291,
            pairingUrl = "https://127.0.0.1:48291",
            host = "127.0.0.1",
            authorizationStatus = LanAuthorizationStatus.ACTIVE,
        )
    private val profile =
        DeviceProfile(
            id = DeviceProfileId("profile"),
            displayName = "PC",
            localHost = HostAddress("127.0.0.1", 48291),
            vpnHost = HostAddress("127.0.0.1", 52119),
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            pairedHostIdentity = DevicePublicIdentity(DeviceId(request.fingerprint), byteArrayOf(1)),
            authorizedDeviceId = request.authorizedDeviceId,
            localAgentCertificateFingerprint = pin,
        )

    @Test
    fun remoteCheckUsesOnlyTheConfiguredPortEvenWhenLanHasTheSameIp() =
        runBlocking<Unit> {
            val attempts = mutableListOf<URI>()
            val client =
                AndroidLocalPairingClient(
                    openProbeConnection = { uri ->
                        attempts += uri
                        if (uri.port == 52119) throw SocketTimeoutException()
                        ProbeConnection(uri, Json.encodeToString(active))
                    },
                )
            val outcome = AndroidLanRediscovery(client).probeAuthorization(profile, remoteOnly = true)
            assertEquals(LanHostSyncOutcome.Ignored, outcome)
            assertEquals(listOf(URI("https://127.0.0.1:52119/lan/register")), attempts)
        }

    @Test
    fun remoteCheckSupportsIpv6WithAndWithoutBrackets() =
        runBlocking<Unit> {
            val attempts = mutableListOf<URI>()
            val client =
                AndroidLocalPairingClient(
                    openProbeConnection = { uri ->
                        attempts += uri
                        ProbeConnection(uri, Json.encodeToString(active))
                    },
                )
            for (host in listOf("::1", "[::1]")) {
                val candidate = profile.copy(localHost = HostAddress("::1", 48291), vpnHost = HostAddress(host, 52119))
                val outcome = AndroidLanRediscovery(client).probeAuthorization(candidate, remoteOnly = true)
                assertEquals(LanHostSyncOutcome.HostReachable, outcome)
            }
            assertEquals(List(2) { URI("https://[::1]:52119/lan/register") }, attempts)
        }

    @Test
    fun remoteCheckNeedsAnActiveAuthorizationForThePinnedHost() =
        runBlocking<Unit> {
            val wrongPin = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })
            val outcomes =
                listOf(
                    active.copy(authorizationStatus = LanAuthorizationStatus.UNKNOWN) to LanHostSyncOutcome.Ignored,
                    active.copy(authorizationStatus = LanAuthorizationStatus.REVOKED) to LanHostSyncOutcome.HostUnlinked,
                    active.copy(authorizationStatus = LanAuthorizationStatus.NOT_FOUND) to LanHostSyncOutcome.HostUnlinked,
                    active.copy(tlsPin = wrongPin) to LanHostSyncOutcome.Ignored,
                    active to LanHostSyncOutcome.HostReachable,
                )
            for ((reply, expected) in outcomes) {
                val client = AndroidLocalPairingClient(openProbeConnection = { ProbeConnection(it, Json.encodeToString(reply)) })
                assertEquals(expected, AndroidLanRediscovery(client).probeAuthorization(profile, remoteOnly = true))
            }
        }

    @Test
    fun absentOrInvalidRemoteAddressNeverFallsBackToLan() =
        runBlocking<Unit> {
            val attempts = mutableListOf<URI>()
            val client =
                AndroidLocalPairingClient(
                    openProbeConnection = { uri ->
                        attempts += uri
                        ProbeConnection(uri, Json.encodeToString(active))
                    },
                )
            for (host in listOf(null, HostAddress("127.0.0.1", 0), HostAddress("::1", 65536))) {
                val outcome = AndroidLanRediscovery(client).probeAuthorization(profile.copy(vpnHost = host), remoteOnly = true)
                assertEquals(LanHostSyncOutcome.Ignored, outcome)
            }
            assertTrue(attempts.isEmpty())
        }

    @Test
    fun preferredTailscaleStartsImmediatelyAndDoesNotDuplicateAdvertisedRoutes() =
        runTest {
            val pc = profile.copy(vpnHost = HostAddress("100.64.0.2", 52119))
            val routes = pc.copy(advertisedEndpoints = pc.stableAdvertisedEndpoints())
            val remote = "https://100.64.0.2:52119"
            assertEquals(listOf(active.pairingUrl, remote), routes.authorizationUrls(preferRemote = false))
            val attempts = mutableListOf<String>()
            val result =
                firstLanAuthorization(routes.authorizationUrls(preferRemote = true)) {
                    attempts += it
                    delay(20L)
                    active
                }
            assertEquals(active, result)
            assertEquals(listOf(remote), attempts)
            assertEquals(20L, testScheduler.currentTime)
        }

    @Test
    fun unknownFromPreferredMagicDnsImmediatelyChecksLanForRevocation() =
        runTest {
            val pc = profile.copy(vpnHost = HostAddress("pc.example.ts.net", null))
            val attempts = mutableListOf<String>()
            val result =
                firstLanAuthorization(pc.authorizationUrls(preferRemote = true)) {
                    attempts += it
                    val status = if (it == active.pairingUrl) LanAuthorizationStatus.REVOKED else LanAuthorizationStatus.UNKNOWN
                    active.copy(authorizationStatus = status)
                }
            assertEquals(listOf("https://pc.example.ts.net:48291", active.pairingUrl), attempts)
            assertEquals(LanAuthorizationStatus.REVOKED, result?.authorizationStatus)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun samePinReusesTransportButRechecksAuthorizationAndReplacesTransportAfterPinChange() =
        runBlocking<Unit> {
            val opened = mutableListOf<ProbeConnection>()
            val client =
                AndroidLocalPairingClient(
                    openProbeConnection = { uri ->
                        val response = if (opened.isEmpty()) active else active.copy(authorizationStatus = LanAuthorizationStatus.REVOKED)
                        ProbeConnection(uri, Json.encodeToString(response)).also { opened += it }
                    },
                )
            val discovery = AndroidLanRediscovery(client)
            val replacement = profile.copy(localAgentCertificateFingerprint = Base64.getEncoder().encodeToString(ByteArray(32) { 2 }))
            assertEquals(LanHostSyncOutcome.HostReachable, discovery.probeAuthorization(profile))
            assertEquals(LanHostSyncOutcome.HostUnlinked, discovery.probeAuthorization(profile, remoteOnly = true))
            assertEquals(LanHostSyncOutcome.Ignored, discovery.probeAuthorization(replacement, remoteOnly = true))
            assertEquals(3, opened.size)
            assertSame(opened[0].sslSocketFactory, opened[1].sslSocketFactory)
            assertSame(opened[0].hostnameVerifier, opened[1].hostnameVerifier)
            assertNotSame(opened[1].sslSocketFactory, opened[2].sslSocketFactory)
        }

    @Test
    fun fastLanSkipsTheOverlay() =
        runTest {
            val attempts = mutableListOf<String>()
            val response =
                firstLanAuthorization(urls) {
                    attempts += it
                    delay(25)
                    active
                }
            assertEquals(active, response)
            assertEquals(listOf("lan"), attempts)
            assertEquals(25L, testScheduler.currentTime)
        }

    @Test
    fun immediateLanFailureStartsTheOverlayWithoutWaiting() =
        runTest {
            val result =
                firstLanAuthorization(urls) {
                    if (it == "lan") throw SocketTimeoutException()
                    active
                }
            assertEquals(active, result)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun singleRoutePreservesRevocationUnknownAndCancellation() =
        runTest {
            val single = listOf("lan")
            val revoked = active.copy(authorizationStatus = LanAuthorizationStatus.REVOKED)
            assertEquals(revoked, firstLanAuthorization(single) { revoked })
            assertNull(firstLanAuthorization(single) { active.copy(authorizationStatus = LanAuthorizationStatus.UNKNOWN) })
            assertFailsWith<CancellationException> {
                firstLanAuthorization(single) { throw CancellationException("closed") }
            }
        }

    @Test
    fun responsiveOverlayCancelsAnUnresponsiveLan() =
        runTest {
            var cancelled = false
            val response =
                firstLanAuthorization(urls) {
                    if (it == "lan") {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled = true
                        }
                    }
                    delay(40)
                    active
                }
            assertEquals(active, response)
            assertTrue(cancelled)
            assertEquals(AUTHORIZATION_FALLBACK_DELAY_MS + 40L, testScheduler.currentTime)
        }

    @Test
    fun failedRoutesAreSkippedWithoutRetries() =
        runTest {
            val attempts = mutableListOf<String>()
            val response =
                firstLanAuthorization(urls) {
                    attempts += it
                    if (it == "lan") throw SocketTimeoutException()
                    null
                }
            assertNull(response)
            assertEquals(urls, attempts)
        }

    @Test
    fun cancellationIsNotTreatedAsAnUnreachableHost() =
        runTest {
            assertFailsWith<CancellationException> {
                firstLanAuthorization(urls) { throw CancellationException("closed") }
            }
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun simultaneousRevocationTakesPriorityOverActive() =
        runTest {
            for (status in listOf(LanAuthorizationStatus.REVOKED, LanAuthorizationStatus.NOT_FOUND)) {
                val result =
                    firstLanAuthorization(urls) {
                        if (it == "lan") {
                            delay(AUTHORIZATION_FALLBACK_DELAY_MS)
                            active
                        } else {
                            active.copy(authorizationStatus = status)
                        }
                    }
                assertEquals(status, result?.authorizationStatus)
            }
        }

    @Test
    fun registerUsesPresenceTimeoutAndDisconnectsABlockedRead() =
        runBlocking<Unit> {
            val connection = ProbeConnection(URI(active.pairingUrl))
            val client = AndroidLocalPairingClient(readTimeoutMillis = 1_200, openProbeConnection = { connection })
            val job = launch { client.registerLan(active.pairingUrl, request, pin) }
            withTimeout(5_000) { connection.readStarted.await() }
            assertEquals("POST", connection.requestMethod)
            assertEquals(1_200, connection.readTimeout)
            job.cancelAndJoin()
            assertTrue(connection.disconnected.await(2, TimeUnit.SECONDS))
        }

    @Test
    fun probingAnotherPcDoesNotChangeTheSelectedCertificate() =
        runBlocking<Unit> {
            val otherPin = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })
            val other = active.copy(fingerprint = "other", tlsPin = otherPin, pairingUrl = "https://127.0.0.2:48291")
            val opened = mutableListOf<ProbeConnection>()
            val client =
                AndroidLocalPairingClient(
                    openProbeConnection = { uri ->
                        val reply = if (uri.host == "127.0.0.2") other else active
                        ProbeConnection(uri, Json.encodeToString(reply)).also { opened += it }
                    },
                )
            client.pinServerFingerprint("SHA256:${pin.trimEnd('=')}")
            assertEquals(other, client.registerLan(other.pairingUrl, request.copy(fingerprint = "other"), otherPin))
            assertEquals(active, client.registerLan(active.pairingUrl, request))
            assertNotSame(opened[0].sslSocketFactory, opened[1].sslSocketFactory)
        }

    @Test
    fun anotherHostsResponseCannotRevokeThisPhone() =
        runBlocking<Unit> {
            val revoked = active.copy(authorizationStatus = LanAuthorizationStatus.REVOKED)
            val otherPin = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })
            for (wrong in listOf(revoked.copy(fingerprint = "other"), revoked.copy(tlsPin = otherPin))) {
                val client = AndroidLocalPairingClient(openProbeConnection = { ProbeConnection(it, Json.encodeToString(wrong)) })
                assertFailsWith<IllegalStateException> { client.registerLan(active.pairingUrl, request, pin) }
            }
        }
}

private class ProbeConnection(
    uri: URI,
    private val response: String? = null,
) : HttpsURLConnection(uri.toURL()) {
    val readStarted = CompletableDeferred<Unit>()
    val disconnected = CountDownLatch(1)

    override fun getResponseCode(): Int {
        readStarted.complete(Unit)
        if (response != null) return HTTP_OK
        check(disconnected.await(6, TimeUnit.SECONDS))
        throw SocketException("closed")
    }

    override fun getInputStream() = checkNotNull(response).byteInputStream()

    override fun getOutputStream() = ByteArrayOutputStream()

    override fun disconnect() = disconnected.countDown()

    override fun usingProxy() = false

    override fun connect() = Unit

    override fun getCipherSuite(): String = error("No network")

    override fun getLocalCertificates(): Array<Certificate>? = null

    override fun getServerCertificates(): Array<Certificate> = error("No network")
}
