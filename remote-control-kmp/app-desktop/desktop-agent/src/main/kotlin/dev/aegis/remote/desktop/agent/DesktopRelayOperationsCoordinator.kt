package dev.aegis.remote.desktop.agent

import dev.aegis.remote.core.model.RelayConfig
import dev.aegis.remote.core.model.RelayDeviceId
import dev.aegis.remote.core.relay.RelayRegistration
import dev.aegis.remote.core.security.KeyRotationReason
import dev.aegis.remote.core.storage.AppSettingsRepository
import dev.aegis.remote.core.storage.RelayConfigRepository
import dev.aegis.remote.relayclient.RelayIdentityRotationPendingException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val DESKTOP_RELAY_PAUSED_KEY = "desktop.relay.paused"

internal data class DesktopRelayOperationsDependencies(
    val state: StateFlow<DesktopAgentState>,
    val scope: CoroutineScope,
    val clock: () -> Long,
    val reconnectionPolicy: DesktopRelayReconnectPolicy,
    val connectorProvider: () -> DesktopRelayConnector?,
    val setConnector: (DesktopRelayConnector?) -> Unit,
    val relayConfigOwnedBySettings: () -> Boolean,
    val setRelayConfigOwnedBySettings: (Boolean) -> Unit,
    val remoteAccessEnabled: () -> Boolean,
    val setRemoteAccessEnabled: (Boolean) -> Unit,
    val settingsRepository: AppSettingsRepository,
    val relayConfigRepository: RelayConfigRepository,
    val relayConnectorFactory: (RelayConfig) -> DesktopRelayConnector,
    val relaySessionCoordinator: DesktopRelaySessionCoordinator,
    val updateState: ((DesktopAgentState) -> DesktopAgentState) -> Unit,
)

internal class DesktopRelayOperationsCoordinator(
    private val dependencies: DesktopRelayOperationsDependencies,
) {
    private val state = dependencies.state
    private val scope = dependencies.scope
    private val clock = dependencies.clock
    private val reconnectionPolicy = dependencies.reconnectionPolicy
    private val connectorProvider = dependencies.connectorProvider
    private val setConnector = dependencies.setConnector
    private val relayConfigOwnedBySettings = dependencies.relayConfigOwnedBySettings
    private val setRelayConfigOwnedBySettings = dependencies.setRelayConfigOwnedBySettings
    private val remoteAccessEnabled = dependencies.remoteAccessEnabled
    private val setRemoteAccessState = dependencies.setRemoteAccessEnabled
    private val relayConfigRepository = dependencies.relayConfigRepository
    private val relayConnectorFactory = dependencies.relayConnectorFactory
    private val relaySessionCoordinator = dependencies.relaySessionCoordinator
    private val updateState = dependencies.updateState
    private val connectionMutex = Mutex()
    private var connectionJob: Job? = null
    private var stopped = false

    fun remoteSessionCoordinator(): DesktopRemoteSessionCoordinator? = relaySessionCoordinator.remoteSessionCoordinator()

    @Synchronized
    fun stop() {
        stopped = true
        stopEventMonitoring()
    }

    @Synchronized
    private fun stopEventMonitoring(): Job? =
        connectionJob.also {
            it?.cancel()
            connectionJob = null
        }

    @Synchronized
    fun setRelayPaused(paused: Boolean) {
        val current = state.value
        if (stopped || current.relayConfigurationBusy || paused == current.relayPaused) return
        if (current.relayUrl == null) return
        val previous = stopEventMonitoring()
        updateState {
            it.copy(
                relayPaused = true,
                relayConnected = false,
                relayConfigurationBusy = true,
                pendingRelaySessions = emptyList(),
                relayConfigurationMessageCode = RelayConfigurationMessageCode.Paused,
                relayConfigurationMessage = "Relay en pausa",
                relayConfigurationMessageContext = emptyMap(),
            )
        }
        scope.launch {
            val result =
                runCatching {
                    previous?.join()
                    if (paused) closeRelaySessionResourcesForIdentityChange()
                    dependencies.settingsRepository.putBoolean(DESKTOP_RELAY_PAUSED_KEY, paused)
                }
            currentCoroutineContext().ensureActive()
            updateState {
                if (result.isFailure) {
                    it.copy(
                        relayConfigurationBusy = false,
                        relayConfigurationMessageCode = RelayConfigurationMessageCode.SaveFailed,
                        relayConfigurationMessage = "No se pudo guardar la pausa del relay",
                    )
                } else {
                    it.copy(relayConfigurationBusy = false, relayPaused = paused)
                }
            }
            if (!paused && result.isSuccess) registerIfConfigured()
        }
    }

    @Synchronized
    fun retryRelayConnection() {
        val current = state.value
        if (current.relayConnected || current.relayConfigurationMessageCode == RelayConfigurationMessageCode.Connecting) return
        registerIfConfigured()
    }

    fun approveRelaySession(sessionIdValue: String) = relaySessionCoordinator.approveRelaySession(sessionIdValue)

    fun rejectRelaySession(sessionIdValue: String) = relaySessionCoordinator.rejectRelaySession(sessionIdValue)

    fun setRemoteAccessEnabled(enabled: Boolean) {
        if (state.value.relayPaused || state.value.relayConfigurationBusy) return
        val connector = connectorProvider()
        if (connector == null) {
            updateState {
                it
                    .copy(remoteAccessEnabled = false, pendingRelaySessions = emptyList())
                    .withLog(
                        clock(),
                        "warn",
                        "Cannot ${if (enabled) "enable" else "disable"} remote access because relay is not configured in Settings",
                        AgentLogEventCode.RelayConfigurationChanged,
                        mapOf("action" to "remote-access-unavailable"),
                    )
            }
            return
        }
        setRemoteAccessState(enabled)
        updateState {
            it
                .copy(remoteAccessEnabled = enabled, pendingRelaySessions = if (enabled) it.pendingRelaySessions else emptyList())
                .withLog(
                    clock(),
                    "info",
                    "Remote access ${if (enabled) "enabled" else "disabled"} locally; updating relay registration",
                    AgentLogEventCode.RelayConfigurationChanged,
                    mapOf("action" to "remote-access-changed", "enabled" to enabled.toString()),
                )
        }
        scope.launch {
            runCatching { persistActiveRelayConfigIfOwned() }
                .onFailure { error ->
                    updateState {
                        it.withLog(
                            clock(),
                            "error",
                            "Failed to persist remote-access setting: ${error.message}",
                            AgentLogEventCode.RelayConfigurationChanged,
                            mapOf("action" to "remote-access-persist-failed"),
                            error,
                        )
                    }
                }
            registerIfConfigured()
        }
    }

    fun configureRelay(
        relayUrl: String,
        relayDeviceId: String,
    ) {
        if (state.value.relayConfigurationBusy) return
        val normalizedUrl = relayUrl.trim().trimEnd('/')
        val normalizedDeviceId = relayDeviceId.trim()
        val validationError = validateRelayConfiguration(normalizedUrl, normalizedDeviceId)
        if (validationError != null) {
            updateState {
                it.copy(
                    relayConfigurationBusy = false,
                    relayConfigurationMessage = validationError.fallbackMessage,
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.ValidationFailed,
                    relayConfigurationMessageContext = mapOf("reason" to validationError.reason.name),
                )
            }
            return
        }
        val config =
            RelayConfig(
                relayUrl = normalizedUrl,
                deviceId = normalizedDeviceId.takeIf { it.isNotBlank() }?.let(::RelayDeviceId),
                enabled = remoteAccessEnabled(),
            )
        updateState {
            it.copy(
                relayConfigurationBusy = true,
                relayConfigurationMessage = "Guardando configuración del relay…",
                relayConfigurationMessageCode = RelayConfigurationMessageCode.Saving,
                relayConfigurationMessageContext = emptyMap(),
            )
        }
        scope.launch {
            runCatching {
                relayConfigRepository.saveRelayConfig(config)
                stopEventMonitoring()?.join()
                connectorProvider()?.close()
                setConnector(relayConnectorFactory(config))
                setRelayConfigOwnedBySettings(true)
            }.onSuccess {
                updateState {
                    it
                        .copy(
                            relayConnected = false,
                            relayUrl = normalizedUrl,
                            relayDeviceId = config.deviceId?.value,
                            relayConfigurationBusy = false,
                            relayConfigurationMessage = if (it.relayPaused) "Relay en pausa" else "Configuración guardada. Conectando con el relay…",
                            relayConfigurationMessageCode =
                                if (it.relayPaused) RelayConfigurationMessageCode.Paused else RelayConfigurationMessageCode.SavedConnecting,
                            relayConfigurationMessageContext = emptyMap(),
                            pendingRelaySessions = emptyList(),
                        ).withLog(
                            clock(),
                            "info",
                            "Relay configuration updated from desktop Settings",
                            AgentLogEventCode.RelayConfigurationChanged,
                            mapOf("action" to "updated", "relayUrl" to normalizedUrl),
                        )
                }
                registerIfConfigured()
            }.onFailure { error ->
                updateState {
                    it
                        .copy(
                            relayConfigurationBusy = false,
                            relayConfigurationMessage = "No se pudo guardar el relay: ${error.message ?: "error desconocido"}",
                            relayConfigurationMessageCode = RelayConfigurationMessageCode.SaveFailed,
                            relayConfigurationMessageContext = mapOf("errorType" to error.javaClass.simpleName),
                        ).withLog(
                            clock(),
                            "error",
                            "Failed to update relay configuration: ${error.message}",
                            AgentLogEventCode.RelayConfigurationChanged,
                            mapOf("action" to "update-failed"),
                            error,
                        )
                }
            }
        }
    }

    fun clearRelayConfiguration() {
        if (state.value.relayConfigurationBusy) return
        updateState {
            it.copy(
                relayConfigurationBusy = true,
                relayConfigurationMessage = "Quitando configuración del relay…",
                relayConfigurationMessageCode = RelayConfigurationMessageCode.Removing,
                relayConfigurationMessageContext = emptyMap(),
            )
        }
        scope.launch {
            runCatching {
                stopEventMonitoring()?.join()
                closeRelaySessionResourcesForIdentityChange()
                connectorProvider()?.takeIf { state.value.relayConnected }?.revokeIdentity()?.also {
                    updateState { current ->
                        current.withLog(
                            clock(),
                            "warn",
                            "Relay identity revoked before removing its configuration",
                            AgentLogEventCode.RelayIdentityChanged,
                            mapOf("action" to "revoked"),
                        )
                    }
                }
                relayConfigRepository.saveRelayConfig(RelayConfig(relayUrl = "", enabled = false))
                if (state.value.relayPaused) dependencies.settingsRepository.putBoolean(DESKTOP_RELAY_PAUSED_KEY, false)
                connectorProvider()?.close()
                setConnector(null)
                setRelayConfigOwnedBySettings(false)
                setRemoteAccessState(false)
            }.onSuccess {
                updateState {
                    it
                        .copy(
                            relayConnected = false,
                            relayUrl = null,
                            relayPaused = false,
                            relayDeviceId = null,
                            relayConfigurationBusy = false,
                            relayConfigurationMessage = "Relay eliminado. Aegis permanece disponible en la red local.",
                            relayConfigurationMessageCode = RelayConfigurationMessageCode.Removed,
                            relayConfigurationMessageContext = emptyMap(),
                            remoteAccessEnabled = false,
                            pendingRelaySessions = emptyList(),
                        ).withLog(
                            clock(),
                            "info",
                            "Relay configuration removed from desktop Settings",
                            AgentLogEventCode.RelayConfigurationChanged,
                            mapOf("action" to "removed"),
                        )
                }
            }.onFailure { error ->
                updateState {
                    it.copy(
                        relayConfigurationBusy = false,
                        relayConfigurationMessage = "No se pudo quitar el relay: ${error.message ?: "error desconocido"}",
                        relayConfigurationMessageCode = RelayConfigurationMessageCode.RemoveFailed,
                        relayConfigurationMessageContext = mapOf("errorType" to error.javaClass.simpleName),
                    )
                }
            }
        }
    }

    @Suppress("LongMethod")
    fun rotateRelayIdentity() {
        if (state.value.relayPaused || state.value.relayConfigurationBusy) return
        val connector = connectorProvider()
        val resumingPreparedRotation = state.value.relayConfigurationMessageCode == RelayConfigurationMessageCode.IdentityRotationPending
        if (connector == null || (!state.value.relayConnected && !resumingPreparedRotation)) {
            updateState {
                it.copy(
                    relayConfigurationBusy = false,
                    relayConfigurationMessage = "IDN-1012: connect the relay before rotating its identity",
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.IdentityRotationFailed,
                    relayConfigurationMessageContext = emptyMap(),
                )
            }
            return
        }
        val previous = stopEventMonitoring()
        updateState {
            it
                .copy(
                    relayConfigurationBusy = true,
                    relayConfigurationMessage = "Rotating relay identity…",
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.IdentityRotating,
                    relayConfigurationMessageContext = emptyMap(),
                    pendingRelaySessions = emptyList(),
                ).withLog(
                    clock(),
                    "warn",
                    "Relay identity rotation started; active remote sessions are being closed",
                    AgentLogEventCode.RelayIdentityChanged,
                    mapOf("action" to "rotation-started"),
                )
        }
        scope.launch {
            runCatching {
                previous?.join()
                closeRelaySessionResourcesForIdentityChange()
                connector.rotateIdentity(
                    reason = KeyRotationReason.UserRequested,
                    displayName = desktopDisplayName(),
                    remoteAccessEnabled = remoteAccessEnabled(),
                )
            }.onSuccess { result ->
                relaySessionCoordinator.setRemoteSessionCoordinator(
                    DesktopRemoteSessionCoordinator(
                        localIdentity = result.identity.publicIdentity,
                        relayUrl = connector.relayUrl,
                        clock = clock,
                    ),
                )
                updateState {
                    it
                        .copy(
                            relayConnected = true,
                            relayDeviceId = result.registration.relayDeviceId.value,
                            relayConfigurationBusy = false,
                            relayConfigurationMessage = "Relay identity rotated and confirmed",
                            relayConfigurationMessageCode = RelayConfigurationMessageCode.IdentityRotated,
                            relayConfigurationMessageContext =
                                mapOf(
                                    "keyGeneration" to
                                        result.identity.publicIdentity.keyGeneration
                                            .toString(),
                                ),
                        ).withLog(
                            clock(),
                            "info",
                            "Relay identity rotation completed at key generation ${result.identity.publicIdentity.keyGeneration}",
                            AgentLogEventCode.RelayIdentityChanged,
                            mapOf(
                                "action" to "rotation-completed",
                                "keyGeneration" to
                                    result.identity.publicIdentity.keyGeneration
                                        .toString(),
                                "operationId" to result.operationId.take(12),
                            ),
                        )
                }
                runCatching { persistActiveRelayConfigIfOwned() }
                    .onFailure { error ->
                        updateState {
                            it.withLog(
                                clock(),
                                "error",
                                "Failed to persist relay configuration after identity rotation: ${error.message}",
                                AgentLogEventCode.RelayConfigurationChanged,
                                mapOf("action" to "device-id-persist-failed"),
                                error,
                            )
                        }
                    }
                registerIfConfigured(alreadyRegistered = true)
            }.onFailure { error ->
                val pending = error is RelayIdentityRotationPendingException
                updateState {
                    it
                        .copy(
                            relayConnected = false,
                            relayConfigurationBusy = false,
                            relayConfigurationMessage = error.message ?: "IDN-1012: relay identity rotation failed",
                            relayConfigurationMessageCode =
                                if (pending) {
                                    RelayConfigurationMessageCode.IdentityRotationPending
                                } else {
                                    RelayConfigurationMessageCode.IdentityRotationFailed
                                },
                            relayConfigurationMessageContext =
                                (error as? RelayIdentityRotationPendingException)
                                    ?.let { pendingError -> mapOf("operationId" to pendingError.operationId.take(12)) }
                                    .orEmpty(),
                        ).withLog(
                            clock(),
                            "error",
                            error.message ?: "Relay identity rotation failed",
                            AgentLogEventCode.RelayIdentityChanged,
                            mapOf("action" to if (pending) "rotation-pending" else "rotation-failed"),
                            error,
                        )
                }
            }
        }
    }

    private suspend fun closeRelaySessionResourcesForIdentityChange() {
        relaySessionCoordinator.closeRelaySessionResourcesForIdentityChange()
    }

    private suspend fun persistActiveRelayConfigIfOwned() {
        if (!relayConfigOwnedBySettings()) return
        val connector = connectorProvider() ?: return
        relayConfigRepository.saveRelayConfig(
            RelayConfig(
                relayUrl = connector.relayUrl,
                deviceId =
                    state.value.relayDeviceId
                        ?.takeIf { it.isNotBlank() }
                        ?.let(::RelayDeviceId),
                enabled = remoteAccessEnabled(),
            ),
        )
    }

    private fun rebuildStoredConnector(): DesktopRelayConnector? {
        val current = state.value
        val url = current.relayUrl ?: return null
        if (!relayConfigOwnedBySettings()) return null
        val config = RelayConfig(relayUrl = url, deviceId = current.relayDeviceId?.let(::RelayDeviceId), enabled = remoteAccessEnabled())
        return runCatching { relayConnectorFactory(config) }
            .onFailure { publishConnectionFailure(it, null) }
            .getOrNull()
            ?.also(setConnector)
    }

    @Synchronized
    fun registerIfConfigured(alreadyRegistered: Boolean = false) {
        if (stopped || state.value.relayPaused || state.value.relayConfigurationBusy) return
        val connector = connectorProvider() ?: rebuildStoredConnector() ?: return
        val invalid = validateRelayConfiguration(connector.relayUrl, state.value.relayDeviceId.orEmpty())
        if (invalid != null) {
            updateState {
                it.copy(
                    relayConnected = false,
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.ValidationFailed,
                    relayConfigurationMessage = invalid.fallbackMessage,
                    relayConfigurationMessageContext = mapOf("reason" to invalid.reason.name),
                )
            }
            return
        }
        stopEventMonitoring()
        if (!alreadyRegistered) {
            updateState {
                it.copy(
                    relayConnected = false,
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.Connecting,
                    relayConfigurationMessage = "Conectando con el relay…",
                    relayConfigurationMessageContext = emptyMap(),
                    pendingRelaySessions = emptyList(),
                )
            }
        }
        val coordinator =
            DesktopRelayCoordinator(
                connector = connector,
                reconnectionPolicy = reconnectionPolicy,
                register = { register(connector) },
                onConnected = ::publishRegistration,
                onFailure = ::publishConnectionFailure,
                onEvent = relaySessionCoordinator::onRelayDeviceEvent,
            )
        connectionJob =
            scope.launch {
                connectionMutex.withLock { coordinator.monitor(alreadyRegistered) }
            }
    }

    private suspend fun register(connector: DesktopRelayConnector): RelayRegistration {
        val registration = connector.register(desktopDisplayName(), remoteAccessEnabled())
        val identity = connector.localPublicIdentity()
        currentCoroutineContext().ensureActive()
        relaySessionCoordinator.setRemoteSessionCoordinator(
            DesktopRemoteSessionCoordinator(localIdentity = identity, relayUrl = connector.relayUrl, clock = clock),
        )
        if (relayConfigOwnedBySettings() && state.value.relayDeviceId != registration.relayDeviceId.value) {
            runCatching {
                relayConfigRepository.saveRelayConfig(
                    RelayConfig(relayUrl = connector.relayUrl, deviceId = registration.relayDeviceId, enabled = remoteAccessEnabled()),
                )
            }.onFailure { error ->
                currentCoroutineContext().ensureActive()
                updateState {
                    it.withLog(
                        clock(),
                        "error",
                        "Failed to persist registered relay id",
                        AgentLogEventCode.RelayConfigurationChanged,
                        mapOf("action" to "device-id-persist-failed"),
                        error,
                    )
                }
            }
        }
        return registration
    }

    private fun publishRegistration(
        registration: RelayRegistration,
        reconnecting: Boolean,
    ) {
        val id = registration.relayDeviceId.value
        updateState {
            if (it.relayPaused || it.relayConfigurationBusy) return@updateState it
            it
                .copy(
                    relayConnected = true,
                    relayDeviceId = id,
                    relayConfigurationMessage = "Relay conectado",
                    relayConfigurationMessageCode = RelayConfigurationMessageCode.Connected,
                    relayConfigurationMessageContext = emptyMap(),
                ).withLog(
                    clock(),
                    "info",
                    if (reconnecting) "Relay event stream re-registered" else "Registered with relay as $id",
                    AgentLogEventCode.RelayConnectionChanged,
                    mapOf("action" to if (reconnecting) "reregistered" else "registered", "relayDeviceId" to id),
                )
        }
    }

    private fun publishConnectionFailure(
        error: Throwable,
        retryMillis: Long?,
    ) {
        val code =
            when {
                error is RelayIdentityRotationPendingException -> RelayConfigurationMessageCode.IdentityRotationPending
                retryMillis != null -> RelayConfigurationMessageCode.Reconnecting
                else -> RelayConfigurationMessageCode.ConnectionFailed
            }
        val transport = error.isRelayTransportFailure()
        val context =
            buildMap {
                put("errorType", error.javaClass.simpleName)
                if (transport) put("reason", "transport")
                if (retryMillis != null) put("retrySeconds", ((retryMillis + 999) / 1000).toString())
                if (error is RelayIdentityRotationPendingException) put("operationId", error.operationId.take(12))
            }
        updateState {
            if (it.relayPaused || it.relayConfigurationBusy) return@updateState it
            val failed =
                it.copy(
                    relayConnected = false,
                    pendingRelaySessions = emptyList(),
                    relayConfigurationMessage = if (retryMillis != null) "Reconectando con el relay…" else "No se pudo conectar con el relay",
                    relayConfigurationMessageCode = code,
                    relayConfigurationMessageContext = context,
                )
            if (retryMillis != null) return@updateState failed
            failed.withLog(
                clock(),
                if (transport) "warn" else "error",
                "Relay registration failed",
                AgentLogEventCode.RelayConnectionChanged,
                mapOf("action" to if (transport) "reconnect-exhausted" else "registration-failed"),
                error,
            )
        }
    }
}
