package dev.aegis.remote.android.home

import dev.aegis.remote.android.webrtc.AndroidRtcLiveStats
import dev.aegis.remote.core.model.ConnectionStats
import dev.aegis.remote.core.model.QualityMode
import dev.aegis.remote.core.model.VideoConfig
import dev.aegis.remote.core.quality.BalancedStrategy
import dev.aegis.remote.core.quality.RelaySaverStrategy

/** Session-local adjustments. The user's selected mode remains unchanged. */
internal class MobileVideoQuality(
    @Volatile var cellular: Boolean,
) {
    var receiver: AndroidRtcLiveStats? = null

    fun adjust(
        config: VideoConfig,
        sender: ConnectionStats? = null,
    ): VideoConfig {
        if (!cellular) return config
        // Actual transmitted bytes fall on a static desktop. Only a bandwidth estimate can cap the next burst.
        val capacity = sender?.availableOutgoingBitrateKbps?.takeIf { it > 0 }
        val link =
            ConnectionStats(
                routeType = config.routeType,
                networkType = "cellular",
                availableOutgoingBitrateKbps = capacity?.let { if (it < 250) it else it / 250 * 250 },
            )
        val balanced = BalancedStrategy().choose(link, config.monitorId)
        if (config.qualityMode != QualityMode.Balanced) {
            return config.copy(bitrateKbps = minOf(config.bitrateKbps, balanced.bitrateKbps))
        }
        if (sender == null || !sender.isStrained(capacity)) return balanced
        return RelaySaverStrategy().choose(link, config.monitorId).copy(qualityMode = QualityMode.Balanced)
    }

    private fun ConnectionStats.isStrained(capacity: Int?): Boolean =
        (rttMs ?: 0) > 180 ||
            (packetLossPercent ?: 0f) > 3f ||
            (receiver?.packetLossPercent ?: 0f) > 3f ||
            (receiver?.jitterMs ?: 0f) > 35f ||
            (receiver?.decodeMs ?: 0f) > 1_000f / 60f ||
            (capacity != null && capacity < 1_000)
}
