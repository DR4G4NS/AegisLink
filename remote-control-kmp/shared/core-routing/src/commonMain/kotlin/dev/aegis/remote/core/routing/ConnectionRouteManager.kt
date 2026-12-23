package dev.aegis.remote.core.routing

import dev.aegis.remote.core.model.ConnectionRoute
import dev.aegis.remote.core.model.ConnectionRouteType
import dev.aegis.remote.core.model.DeviceProfile
import dev.aegis.remote.core.model.RouteDiagnostics
import dev.aegis.remote.core.model.RouteHealth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

private const val SSH_PREFERENCE_GRACE_MS = 150L

interface ConnectionRouteManager {
    suspend fun detectAvailableRoutes(profile: DeviceProfile): RouteDiagnostics

    /** Called with SSH ports, after authorization. A single reachable endpoint is enough. */
    suspend fun probeSshRoutes(profile: DeviceProfile): RouteDiagnostics = detectAvailableRoutes(profile)

    suspend fun selectBestRoute(
        profile: DeviceProfile,
        diagnostics: RouteDiagnostics,
    ): ConnectionRoute?
}

fun interface RouteHealthChecker {
    suspend fun check(route: ConnectionRoute): RouteHealth
}

class BasicConnectionRouteManager(
    private val healthChecker: RouteHealthChecker,
    private val clock: () -> Long,
    private val preferVpn: (DeviceProfile) -> Boolean = { false },
) : ConnectionRouteManager {
    override suspend fun detectAvailableRoutes(profile: DeviceProfile): RouteDiagnostics {
        val candidates = profile.candidateRoutes()
        // A profile has at most five independent probes. Keep their display order
        // and route priorities regardless of the order in which they answer.
        val health = coroutineScope { candidates.map { async { healthChecker.check(it) } }.awaitAll() }
        return profile.diagnostics(health)
    }

    override suspend fun probeSshRoutes(profile: DeviceProfile): RouteDiagnostics {
        val vpn = profile.vpnHost?.let(ConnectionRoute::VpnRoute) ?: return detectAvailableRoutes(profile)
        val lan = ConnectionRoute.LanRoute(profile.localHost)
        val health = if (preferVpn(profile)) probeSsh(vpn, lan) else probeSsh(lan, vpn)
        return profile.diagnostics(health)
    }

    // Only socket probes race. Keep the normal timeout if neither endpoint has answered yet.
    private suspend fun probeSsh(
        primary: ConnectionRoute,
        fallback: ConnectionRoute,
    ): List<RouteHealth> =
        coroutineScope {
            val preferred = async { healthChecker.check(primary) }
            val other = async { healthChecker.check(fallback) }
            val first =
                select<RouteHealth> {
                    preferred.onAwait { it }
                    other.onAwait { result ->
                        if (!result.available) return@onAwait result
                        withTimeoutOrNull(SSH_PREFERENCE_GRACE_MS) { preferred.await() }?.takeIf { it.available } ?: result
                    }
                }
            if (!first.available) return@coroutineScope listOf(preferred.await(), other.await())
            preferred.cancel()
            other.cancel()
            listOf(first)
        }

    private fun DeviceProfile.diagnostics(health: List<RouteHealth>): RouteDiagnostics {
        val vpnFirst = prefersAvailableVpn(health)
        val selected =
            health
                .filter { it.isProvenAvailable() }
                .minByOrNull { typePriority(it.routeType, vpnFirst) }
                ?.routeType
                ?: health
                    .filter { it.isAttemptable() }
                    .minByOrNull { typePriority(it.routeType, vpnFirst) }
                    ?.routeType

        return RouteDiagnostics(
            testedAtEpochMillis = clock(),
            health = health,
            selectedRoute = selected,
            failureReason = if (selected == null) "No connection route is currently available" else null,
        )
    }

    override suspend fun selectBestRoute(
        profile: DeviceProfile,
        diagnostics: RouteDiagnostics,
    ): ConnectionRoute? {
        val vpnFirst = profile.prefersAvailableVpn(diagnostics.health)
        val availableTypes =
            diagnostics.health
                .filter { it.isAttemptable() }
                .map { it.routeType }
                .toSet()
        return profile
            .candidateRoutes()
            .filter { it.type in availableTypes }
            .minByOrNull { typePriority(it.type, vpnFirst) }
    }

    private fun DeviceProfile.prefersAvailableVpn(health: List<RouteHealth>): Boolean = vpnHost != null && preferVpn(this) && health.any { it.routeType == ConnectionRouteType.Vpn && it.available }

    private fun DeviceProfile.candidateRoutes(): List<ConnectionRoute> =
        buildList {
            add(ConnectionRoute.LanRoute(localHost))
            vpnHost?.let { add(ConnectionRoute.VpnRoute(it)) }
            relayDeviceId?.let {
                add(ConnectionRoute.StunDirectRoute(it))
                add(ConnectionRoute.TurnRelayRoute(it))
                if (remoteAccessEnabled) add(ConnectionRoute.ReverseRelayRoute(it))
            }
        }

    private fun typePriority(
        type: ConnectionRouteType,
        vpnFirst: Boolean,
    ): Int =
        when (type) {
            ConnectionRouteType.Lan -> 10
            ConnectionRouteType.Vpn -> if (vpnFirst) 5 else 20
            ConnectionRouteType.StunDirect -> 30
            ConnectionRouteType.TurnRelay -> 40
            ConnectionRouteType.ReverseRelay -> 50
            ConnectionRouteType.ManualSsh -> 60
        }
}
