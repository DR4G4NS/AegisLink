package dev.aegis.remote.android.home

import dev.aegis.remote.android.pairing.LanHostSyncOutcome
import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.ConnectionRoute
import dev.aegis.remote.core.model.DeviceId
import dev.aegis.remote.core.model.DevicePermissions
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.DevicePublicIdentity
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.SshCredentialsRef
import dev.aegis.remote.core.session.SshRoutePlan
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AuthorizedSshRouteTest {
    private val host = HostAddress("192.168.1.2", 22)
    private val plan = SshRoutePlan(ConnectionRoute.LanRoute(host), host)
    private val pc =
        DeviceProfile(
            id = DeviceProfileId("host"),
            displayName = "PC",
            localHost = host,
            username = "user",
            authMethod = AuthMethod.PrivateKey,
            permissions = DevicePermissions(terminal = true, sftp = true),
            pairedHostIdentity = DevicePublicIdentity(DeviceId("pc"), byteArrayOf(1)),
            localAgentCertificateFingerprint = "certificate",
            localProtocolTokenRef = SshCredentialsRef("token"),
            authorizedDeviceId = "phone",
        )

    @Test
    fun tcpAndAuthorizationOverlapButBothMustComplete() =
        runTest {
            for (tcpTime in listOf(20L, 200L)) {
                val start = testScheduler.currentTime
                val result =
                    resolve(
                        probe = {
                            delay(tcpTime)
                            plan
                        },
                    )
                assertEquals(plan, result)
                assertEquals(maxOf(100L, tcpTime), testScheduler.currentTime - start)
            }
        }

    @Test
    fun revocationCancelsProbeAndAppliesCleanupBeforeFailure() =
        runTest {
            var cancelled = false
            var unlinked = false
            assertFailsWith<IllegalStateException> {
                resolve(
                    outcome = LanHostSyncOutcome.HostUnlinked,
                    apply = { unlinked = it == LanHostSyncOutcome.HostUnlinked },
                    probe = {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled = true
                        }
                    },
                )
            }
            assertTrue(cancelled && unlinked)
            assertEquals(100L, testScheduler.currentTime)
        }

    @Test
    fun deniedPermissionsTakePriorityOverTcpFailure() =
        runTest {
            val denial = LanHostSyncOutcome.HostUpdated(pc.copy(permissions = DevicePermissions()))
            val error = assertFailsWith<IllegalStateException> { resolve(outcome = denial, probe = { error("TCP failed") }) }
            assertEquals("denied", error.message)
            assertEquals(100L, testScheduler.currentTime)
        }

    @Test
    fun deletedEditedOrRepairedProfilesInvalidateAPreviouslySuccessfulRoute() =
        runTest {
            val otherKey = DevicePublicIdentity(DeviceId("pc"), byteArrayOf(2))
            for (latest in listOf(null, pc.copy(pairedHostIdentity = otherKey), pc.copy(sshPort = 33), pc.copy(permissions = DevicePermissions()))) {
                assertFailsWith<IllegalStateException> { resolve(current = latest) }
            }
        }

    private suspend fun resolve(
        outcome: LanHostSyncOutcome = LanHostSyncOutcome.HostReachable,
        current: DeviceProfile? = pc,
        probe: suspend (DeviceProfile) -> SshRoutePlan = { plan },
        apply: (LanHostSyncOutcome) -> Unit = {},
    ) = authorizedSshRoute(
        profile = pc,
        probe = probe,
        authorize = {
            delay(100L)
            outcome
        },
        applyOutcome = { apply(it) },
        latest = { current },
        unavailable = { "unavailable" },
        denied = { "denied" },
    )
}
