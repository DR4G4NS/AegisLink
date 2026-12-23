package dev.aegis.remote.android.home

import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import dev.aegis.remote.android.webrtc.AndroidRtcLiveStats
import dev.aegis.remote.android.webrtc.usesCellularNetwork
import dev.aegis.remote.core.input.RemoteInputEvent
import dev.aegis.remote.core.model.ConnectionRouteType
import dev.aegis.remote.core.model.ConnectionStats
import dev.aegis.remote.core.model.MonitorId
import dev.aegis.remote.core.model.QualityMode
import dev.aegis.remote.core.model.VideoConfig
import dev.aegis.remote.core.session.AdaptiveQualitySessionController
import dev.aegis.remote.core.webrtc.DataChannelClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileVideoQualityTest {
    private val balanced =
        VideoConfig(1920, 1080, 60, 8_000, qualityMode = QualityMode.Balanced, monitorId = MonitorId("main"), routeType = ConnectionRouteType.Vpn)
    private val mobile = balanced.copy(width = 1280, height = 720, bitrateKbps = 1_500)
    private val poor = mobile.copy(width = 960, height = 540, fps = 30)
    private val stats = ConnectionStats(rttMs = 60, packetLossPercent = 0f, bitrateKbps = 90, routeType = ConnectionRouteType.Vpn)

    @Test
    fun vpnIsNotEvidenceOfCellularDataOnItsOwn() {
        assertTrue(usesCellularNetwork(setOf(TRANSPORT_CELLULAR, TRANSPORT_VPN)::contains))
        assertTrue(usesCellularNetwork(setOf(TRANSPORT_CELLULAR)::contains))
        assertFalse(usesCellularNetwork(setOf(TRANSPORT_VPN)::contains))
        assertFalse(usesCellularNetwork(setOf(TRANSPORT_WIFI, TRANSPORT_VPN)::contains))
        assertFalse(usesCellularNetwork(setOf(TRANSPORT_WIFI, TRANSPORT_VPN, TRANSPORT_CELLULAR)::contains))
        assertFalse(usesCellularNetwork(setOf(TRANSPORT_ETHERNET, TRANSPORT_VPN)::contains))
    }

    @Test
    fun initialAndManualBalancedMatchAndDoNotLockToIdleDesktopTraffic() {
        val quality = MobileVideoQuality(cellular = true)
        assertEquals(mobile, quality.adjust(balanced))
        assertEquals(mobile, quality.adjust(balanced.copy(fps = 30)))
        assertEquals(mobile, quality.adjust(balanced.copy(bitrateKbps = 90), stats))
        assertEquals(mobile, quality.adjust(balanced, stats.copy(availableOutgoingBitrateKbps = 8_000)))
        quality.cellular = false
        assertEquals(balanced, quality.adjust(balanced))
    }

    @Test
    fun otherModesRetainResolutionAndFrameRateWithinMobileLimit() {
        val quality = MobileVideoQuality(cellular = true)
        QualityMode.entries.filterNot { it == QualityMode.Balanced }.forEach { mode ->
            val chosen = balanced.copy(qualityMode = mode)
            assertEquals(chosen.copy(bitrateKbps = 1_500), quality.adjust(chosen))
            val limited = chosen.copy(bitrateKbps = 800)
            assertEquals(limited, quality.adjust(limited))
        }
    }

    @Test
    fun jitterDecodeLossOrLowCapacityCanReduceLoadWithoutChangingMode() {
        val quality = MobileVideoQuality(cellular = true)
        assertEquals(poor, quality.adjust(balanced, stats.copy(packetLossPercent = 4f)))
        assertEquals(poor.copy(bitrateKbps = 750), quality.adjust(balanced, stats.copy(availableOutgoingBitrateKbps = 815)))
        quality.receiver = AndroidRtcLiveStats(decodeMs = 20f)
        assertEquals(poor, quality.adjust(balanced, stats))
        quality.receiver = AndroidRtcLiveStats(jitterMs = 45f)
        assertEquals(poor, quality.adjust(balanced, stats))
    }

    @Test
    fun failedControlSendDoesNotMarkTheNewQualityAsApplied() =
        runTest {
            val sink = RecordingQualityChannel()
            val controller = AdaptiveQualitySessionController(dataChannelClient = sink)
            sink.open = false
            assertFailsWith<IllegalStateException> {
                controller.evaluateAndApply(QualityMode.Balanced, stats, mobile.monitorId) { mobile }
            }
            sink.open = true
            assertEquals(mobile, controller.evaluateAndApply(QualityMode.Balanced, stats, mobile.monitorId) { mobile })
            assertEquals(listOf(mobile), sink.sent)
        }

    @Test
    fun isolatedSpikeIsIgnoredAndSustainedRecoveryRestoresMotionDespiteVaryingTraffic() =
        runTest {
            var now = 0L
            val quality = MobileVideoQuality(cellular = true)
            val sink = RecordingQualityChannel()
            val controller = AdaptiveQualitySessionController(dataChannelClient = sink, clock = { now })
            controller.recordApplied(mobile)

            suspend fun sample(rtt: Long): VideoConfig? {
                now += 1_000L
                val measured = stats.copy(rttMs = rtt, bitrateKbps = rtt.toInt() * 3)
                return controller.evaluateAndApply(QualityMode.Balanced, measured, balanced.monitorId) { quality.adjust(it, measured) }
            }

            assertNull(sample(210))
            assertNull(sample(40))
            assertNull(sample(220))
            assertEquals(poor, sample(231))
            assertNull(sample(66))
            assertEquals(mobile, sample(57))
            assertEquals(listOf(poor, mobile), sink.sent)
        }
}

private class RecordingQualityChannel : DataChannelClient {
    val sent = mutableListOf<VideoConfig>()
    var open = true

    override suspend fun setQuality(config: VideoConfig) {
        check(open)
        sent += config
    }

    override suspend fun sendInput(event: RemoteInputEvent) = Unit

    override suspend fun sendClipboardText(text: String) = Unit

    override suspend fun selectMonitor(monitorId: MonitorId) = Unit

    override suspend fun sendPing(sentAtEpochMillis: Long) = Unit

    override suspend fun sendPong(
        pingSentAtEpochMillis: Long,
        receivedAtEpochMillis: Long,
    ) = Unit

    override suspend fun sendError(
        code: String,
        message: String,
    ) = Unit
}
