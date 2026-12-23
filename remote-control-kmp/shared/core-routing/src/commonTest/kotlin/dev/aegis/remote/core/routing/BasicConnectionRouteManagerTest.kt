package dev.aegis.remote.core.routing

import dev.aegis.remote.core.model.AuthMethod
import dev.aegis.remote.core.model.ConnectionRoute
import dev.aegis.remote.core.model.ConnectionRouteType
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.DeviceProfileId
import dev.aegis.remote.core.model.HostAddress
import dev.aegis.remote.core.model.RelayDeviceId
import dev.aegis.remote.core.model.RouteEvidence
import dev.aegis.remote.core.model.RouteHealth
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BasicConnectionRouteManagerTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun simultaneousProbesPreservePriorityAndOrdering() =
        runTest {
            val routes =
                BasicConnectionRouteManager(
                    healthChecker =
                        RouteHealthChecker { route ->
                            delay(if (route.type == ConnectionRouteType.Lan) 200L else 100L)
                            RouteHealth(route.type, available = true)
                        },
                    clock = { testScheduler.currentTime },
                )
            val diagnostics = routes.detectAvailableRoutes(profile())
            assertEquals(200L, diagnostics.testedAtEpochMillis)
            assertEquals(ConnectionRouteType.Lan, diagnostics.health.first().routeType)
            assertEquals(ConnectionRouteType.Lan, routes.selectBestRoute(profile(), diagnostics)?.type)
        }

    @Test
    fun selectsLanBeforeVpnAndRelayRoutes() =
        runTest {
            val manager =
                BasicConnectionRouteManager(
                    healthChecker = RouteHealthChecker { route -> RouteHealth(route.type, available = true) },
                    clock = { 100L },
                )
            val profile = profile()

            val diagnostics = manager.detectAvailableRoutes(profile)
            val selected = manager.selectBestRoute(profile, diagnostics)

            assertEquals(ConnectionRouteType.Lan, diagnostics.selectedRoute)
            assertEquals(ConnectionRouteType.Lan, selected?.type)
        }

    @Test
    fun vpnPreferenceIsPerProfileAndPreservesAllProbeResults() =
        runTest {
            val pc = profile()
            val manager =
                BasicConnectionRouteManager(
                    healthChecker = RouteHealthChecker { RouteHealth(it.type, available = true) },
                    clock = { 100L },
                    preferVpn = { it.id == pc.id },
                )
            val diagnostics = manager.detectAvailableRoutes(pc)
            assertEquals(
                listOf(
                    ConnectionRouteType.Lan,
                    ConnectionRouteType.Vpn,
                    ConnectionRouteType.StunDirect,
                    ConnectionRouteType.TurnRelay,
                    ConnectionRouteType.ReverseRelay,
                ),
                diagnostics.health.map { it.routeType },
            )
            assertEquals(ConnectionRouteType.Vpn, diagnostics.selectedRoute)
            assertEquals(ConnectionRouteType.Vpn, manager.selectBestRoute(pc, diagnostics)?.type)
            val other = pc.copy(id = DeviceProfileId("pc-2"))
            assertEquals(ConnectionRouteType.Lan, manager.selectBestRoute(other, manager.detectAvailableRoutes(other))?.type)
        }

    @Test
    fun unavailableVpnCannotDisplaceAReachableLanEvenWithAHint() =
        runTest {
            val manager =
                BasicConnectionRouteManager(
                    healthChecker = RouteHealthChecker { RouteHealth(it.type, available = it is ConnectionRoute.LanRoute, hint = true) },
                    clock = { 100L },
                    preferVpn = { true },
                )
            val diagnostics = manager.detectAvailableRoutes(profile())
            assertEquals(ConnectionRouteType.Lan, diagnostics.selectedRoute)
            assertIs<ConnectionRoute.LanRoute>(manager.selectBestRoute(profile(), diagnostics))
        }

    @Test
    fun fallsBackToTurnWhenLanVpnAndStunAreUnavailable() =
        runTest {
            val manager =
                BasicConnectionRouteManager(
                    healthChecker =
                        RouteHealthChecker { route ->
                            RouteHealth(route.type, available = route is ConnectionRoute.TurnRelayRoute)
                        },
                    clock = { 100L },
                )

            val diagnostics = manager.detectAvailableRoutes(profile())
            val selected = manager.selectBestRoute(profile(), diagnostics)

            assertEquals(ConnectionRouteType.TurnRelay, selected?.type)
        }

    @Test
    fun stunHintWithoutSelectedPairIsStillAttemptable() =
        runTest {
            val manager =
                BasicConnectionRouteManager(
                    healthChecker =
                        RouteHealthChecker { route ->
                            when (route) {
                                is ConnectionRoute.StunDirectRoute -> {
                                    RouteHealth(
                                        route.type,
                                        available = false,
                                        evidence = RouteEvidence.UnprovenHint,
                                        hint = true,
                                    )
                                }

                                else -> {
                                    RouteHealth(route.type, available = false)
                                }
                            }
                        },
                    clock = { 100L },
                )

            val diagnostics = manager.detectAvailableRoutes(profile())
            val selected = manager.selectBestRoute(profile(), diagnostics)

            assertEquals(ConnectionRouteType.StunDirect, selected?.type)
            assertEquals(false, diagnostics.health.first { it.routeType == ConnectionRouteType.StunDirect }.available)
        }

    @Test
    fun keepsGenericLanAndVpnRoutesSeparateFromSshPort() =
        runTest {
            val checkedRoutes = mutableListOf<ConnectionRoute>()
            val manager =
                BasicConnectionRouteManager(
                    healthChecker =
                        RouteHealthChecker { route ->
                            checkedRoutes += route
                            RouteHealth(route.type, available = false)
                        },
                    clock = { 100L },
                )

            manager.detectAvailableRoutes(profile())

            val lan = assertIs<ConnectionRoute.LanRoute>(checkedRoutes[0])
            val vpn = assertIs<ConnectionRoute.VpnRoute>(checkedRoutes[1])
            assertEquals(HostAddress("192.168.1.10"), lan.host)
            assertEquals(HostAddress("100.64.0.2"), vpn.host)
        }

    private fun profile() =
        DeviceProfile(
            id = DeviceProfileId("pc-1"),
            displayName = "Workstation",
            localHost = HostAddress("192.168.1.10"),
            vpnHost = HostAddress("100.64.0.2"),
            relayDeviceId = RelayDeviceId("relay-pc-1"),
            username = "ian",
            authMethod = AuthMethod.Password,
            remoteAccessEnabled = true,
        )
}
