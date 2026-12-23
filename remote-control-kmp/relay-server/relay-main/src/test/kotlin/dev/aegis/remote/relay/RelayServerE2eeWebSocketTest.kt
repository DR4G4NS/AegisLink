package dev.aegis.remote.relay

import dev.aegis.remote.core.relay.RelayPayloadKind
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.url
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RelayServerE2eeWebSocketTest {
    @Test
    fun liveSocketsSurviveOldMarkerExpiryButCloseOnNewDeviceInvalidation() =
        testApplication {
            val now = AtomicLong(10_000L)
            val bus = InMemoryRelayRuntimeMessageBus(now::get)
            val registry = RelayIdentityTestFixtures.registry(clock = now::get, tokenTtlMillis = 3_600_000L)
            val source = RelayIdentityTestFixtures.register(registry, RelayIdentityTestFixtures.p256Identity(), now.get())
            val target = RelayIdentityTestFixtures.register(registry, RelayIdentityTestFixtures.identity(), now.get())
            val device = source.relayDeviceId
            val sessionId = assertNotNull(registry.createSession(device, target.relayDeviceId)).session.sessionId
            assertNotNull(registry.decideSession(sessionId, target.relayDeviceId, true))
            bus.invalidateDevice(device, TOKEN_ROTATED_CLOSE, 120_000L)
            // Join just before expiry so the 15-second participant leases stay valid.
            now.addAndGet(119_900L)
            application {
                relayServerModule(
                    registry = registry,
                    turnCredentialIssuer = null,
                    identityPolicy = RelayIdentityTestFixtures.policy,
                    runtimeConfig = RelayServerRuntimeConfig(messageBus = bus, clock = now::get),
                )
            }
            val ws = createClient { install(WebSockets) }
            try {
                val events =
                    ws.webSocketSession {
                        url("/devices/${device.value}/events")
                        header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                    }
                val signaling =
                    ws.webSocketSession {
                        url("/signaling/${sessionId.value}/${device.value}")
                        header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                    }

                suspend fun verifyDelivery(payload: String) {
                    assertTrue(bus.enqueueDeviceEvent(device, payload, 5_000L, 1))
                    assertTrue(bus.enqueueSessionFrame(sessionId, device, payload, 5_000L, 1))
                    for (socket in listOf(events, signaling)) {
                        val frame = withTimeout(3_000L) { socket.incoming.receive() as Frame.Text }
                        assertEquals(payload, frame.readText())
                    }
                }
                verifyDelivery("before-expiry")
                now.addAndGet(100L)
                verifyDelivery("after-expiry")

                bus.invalidateDevice(device, TOKEN_ROTATED_CLOSE, 120_000L)
                for (socket in listOf(events, signaling)) {
                    val reason = assertNotNull(withTimeout(3_000L) { socket.closeReason.await() })
                    assertEquals(1008.toShort(), reason.code)
                    assertEquals(TOKEN_ROTATED_CLOSE, reason.message)
                }
            } finally {
                ws.close()
            }
        }

    @Test
    fun relaysOpaqueCiphertextButRejectsPlaintextAndSpoofedMetadata() =
        testApplication {
            val now = 10_000L
            val registry = RelayIdentityTestFixtures.registry(clock = { now })
            val source =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.p256Identity(),
                    now,
                    displayName = "Android",
                    remoteAccessEnabled = false,
                )
            val target =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.identity(),
                    now,
                    displayName = "Desktop",
                    remoteAccessEnabled = true,
                )
            val rendezvous = assertNotNull(registry.createSession(source.relayDeviceId, target.relayDeviceId))
            val sessionId = rendezvous.session.sessionId
            assertNotNull(registry.decideSession(sessionId, target.relayDeviceId, true))
            val plaintextSessionId =
                assertNotNull(registry.createSession(source.relayDeviceId, target.relayDeviceId)).session.sessionId
            assertNotNull(registry.decideSession(plaintextSessionId, target.relayDeviceId, true))
            val spoofedSessionId =
                assertNotNull(registry.createSession(source.relayDeviceId, target.relayDeviceId)).session.sessionId
            assertNotNull(registry.decideSession(spoofedSessionId, target.relayDeviceId, true))
            application {
                relayServerModule(
                    registry = registry,
                    turnCredentialIssuer = null,
                    identityPolicy = RelayIdentityTestFixtures.policy,
                    runtimeConfig = RelayServerRuntimeConfig(clock = { now }),
                )
            }
            val wsClient = createClient { install(WebSockets) }
            val targetSocket =
                wsClient.webSocketSession {
                    url("/signaling/${sessionId.value}/${target.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${target.authToken}")
                }
            val sourceSocket =
                wsClient.webSocketSession {
                    url("/signaling/${sessionId.value}/${source.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                }
            val ciphertext = "{\"ciphertext\":\"AAECAwQ\",\"sequenceNumber\":0}"
            sourceSocket.send(
                Frame.Text(
                    relayJson.encodeToString(
                        RelayWebSocketEnvelope(
                            sessionId = sessionId,
                            senderRelayDeviceId = source.relayDeviceId,
                            payloadKind = RelayPayloadKind.E2EE_ENVELOPE,
                            payloadJson = ciphertext,
                        ),
                    ),
                ),
            )
            val relayed = withTimeout(2_000) { targetSocket.incoming.receive() as Frame.Text }
            val relayedEnvelope = relayJson.decodeFromString<RelayWebSocketEnvelope>(relayed.readText())
            assertEquals(RelayPayloadKind.E2EE_ENVELOPE, relayedEnvelope.payloadKind)
            assertEquals(ciphertext, relayedEnvelope.payloadJson)

            val plaintextSocket =
                wsClient.webSocketSession {
                    url("/signaling/${plaintextSessionId.value}/${source.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                }
            plaintextSocket.send(
                Frame.Text(
                    relayJson.encodeToString(
                        RelayWebSocketEnvelope(
                            sessionId = plaintextSessionId,
                            senderRelayDeviceId = source.relayDeviceId,
                            payloadKind = RelayPayloadKind.LEGACY_PLAINTEXT,
                            payloadJson = "v=0\\r\\nsecret-sdp",
                        ),
                    ),
                ),
            )
            assertEquals(1008.toShort(), withTimeout(2_000) { plaintextSocket.closeReason.await() }?.code)

            val spoofedSocket =
                wsClient.webSocketSession {
                    url("/signaling/${spoofedSessionId.value}/${source.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                }
            spoofedSocket.send(
                Frame.Text(
                    relayJson.encodeToString(
                        RelayWebSocketEnvelope(
                            sessionId = spoofedSessionId,
                            senderRelayDeviceId = target.relayDeviceId,
                            payloadKind = RelayPayloadKind.E2EE_ENVELOPE,
                            payloadJson = ciphertext,
                        ),
                    ),
                ),
            )
            assertEquals(1008.toShort(), withTimeout(2_000) { spoofedSocket.closeReason.await() }?.code)
            sourceSocket.close()
            targetSocket.close()
            wsClient.close()
        }

    @Test
    fun retainsOpaqueHandshakeUntilSecondParticipantJoins() =
        testApplication {
            val now = 20_000L
            val registry = RelayIdentityTestFixtures.registry(clock = { now })
            val source =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.p256Identity(),
                    now,
                    displayName = "Android",
                    remoteAccessEnabled = false,
                )
            val target =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.identity(),
                    now,
                    displayName = "Desktop",
                    remoteAccessEnabled = true,
                )
            val rendezvous = assertNotNull(registry.createSession(source.relayDeviceId, target.relayDeviceId))
            val sessionId = rendezvous.session.sessionId
            assertNotNull(registry.decideSession(sessionId, target.relayDeviceId, true))
            application {
                relayServerModule(
                    registry = registry,
                    turnCredentialIssuer = null,
                    identityPolicy = RelayIdentityTestFixtures.policy,
                    runtimeConfig = RelayServerRuntimeConfig(clock = { now }),
                )
            }
            val wsClient = createClient { install(WebSockets) }
            val sourceSocket =
                wsClient.webSocketSession {
                    url("/signaling/${sessionId.value}/${source.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                }
            val initPayload = "{\"opaqueHandshake\":\"ciphertext-only\"}"
            sourceSocket.send(
                Frame.Text(
                    relayJson.encodeToString(
                        RelayWebSocketEnvelope(
                            sessionId = sessionId,
                            senderRelayDeviceId = source.relayDeviceId,
                            payloadKind = RelayPayloadKind.E2EE_HANDSHAKE,
                            payloadJson = initPayload,
                        ),
                    ),
                ),
            )

            val targetSocket =
                wsClient.webSocketSession {
                    url("/signaling/${sessionId.value}/${target.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${target.authToken}")
                }
            val delivered = withTimeout(2_000) { targetSocket.incoming.receive() as Frame.Text }
            val envelope = relayJson.decodeFromString<RelayWebSocketEnvelope>(delivered.readText())
            assertEquals(RelayPayloadKind.E2EE_HANDSHAKE, envelope.payloadKind)
            assertEquals(initPayload, envelope.payloadJson)

            sourceSocket.close()
            targetSocket.close()
            wsClient.close()
        }

    @Test
    fun closesActiveSignalingSocketWhenSessionExpires() =
        testApplication {
            val now = System.currentTimeMillis()
            val registry =
                RelayIdentityTestFixtures.registry(
                    clock = { System.currentTimeMillis() },
                    tokenTtlMillis = 5_000L,
                    sessionTtlMillis = 1_500L,
                )
            val source =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.p256Identity(),
                    now,
                    displayName = "Android",
                    remoteAccessEnabled = false,
                )
            val target =
                RelayIdentityTestFixtures.register(
                    registry,
                    RelayIdentityTestFixtures.identity(),
                    now,
                    displayName = "Desktop",
                    remoteAccessEnabled = true,
                )
            val rendezvous = assertNotNull(registry.createSession(source.relayDeviceId, target.relayDeviceId))
            val sessionId = rendezvous.session.sessionId
            assertNotNull(registry.decideSession(sessionId, target.relayDeviceId, true))
            application {
                relayServerModule(
                    registry = registry,
                    turnCredentialIssuer = null,
                    identityPolicy = RelayIdentityTestFixtures.policy,
                )
            }
            val wsClient = createClient { install(WebSockets) }
            val socket =
                wsClient.webSocketSession {
                    url("/signaling/${sessionId.value}/${source.relayDeviceId.value}")
                    header(HttpHeaders.Authorization, "Bearer ${source.authToken}")
                }

            val reason = assertNotNull(withTimeout(5_000) { socket.closeReason.await() })
            assertEquals(1008.toShort(), reason.code)
            assertTrue(reason.message.contains("SES-7403"))
            wsClient.close()
        }
}
