package dev.aegis.remote.android.ui.remote

import androidx.compose.ui.geometry.Offset
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.core.input.MouseButtonType

/** A second finger starts a new scroll origin, never a jump of the mouse. */
internal class TrackpadGesture(
    down: Offset,
    private val touchSlop: Float,
    private val precise: Boolean = false,
) {
    private var previous = down
    private var scrolling = false
    private var moved = false
    private var pastSlop = false
    private var candidate = Offset.Zero

    fun move(
        first: Offset,
        second: Offset? = null,
        elapsedMillis: Long = Long.MAX_VALUE,
    ): AndroidHomeAction? {
        if (scrolling && second == null) return null
        val center = if (second == null) first else (first + second) / 2f
        if (second != null && !scrolling) {
            scrolling = true
            pastSlop = false
            previous = center
            return null
        }
        var delta = center - previous
        if (delta == Offset.Zero) return null
        if (!pastSlop) {
            val distance = delta.getDistance()
            val threshold = activationDistance(delta, elapsedMillis)
            if (distance <= threshold) return null
            delta *= (distance - threshold) / distance
            pastSlop = true
            moved = true
        }
        previous = center
        return if (scrolling) {
            AndroidHomeAction.TrackpadScroll(delta.x, delta.y)
        } else {
            val motion = if (precise) delta * 0.5f else delta
            AndroidHomeAction.TrackpadMove(motion.x, motion.y)
        }
    }

    // A quick, continuing stroke can start earlier. Keep the system tolerance
    // for a single noisy sample, a slow tap, precision mode and two-finger scroll.
    private fun activationDistance(
        delta: Offset,
        elapsedMillis: Long,
    ): Float {
        if (precise || scrolling || elapsedMillis !in 1L..60L) return touchSlop
        val prior = candidate
        candidate = delta
        val step = delta - prior
        val dot = prior.x * step.x + prior.y * step.y
        if (prior.getDistanceSquared() < touchSlop * touchSlop / 16f || dot <= 0f) return touchSlop
        // When both samples align within 30 degrees, a fast stroke can
        // start at half slop. Never infer motion from one sample or a reversal.
        val aligned = dot * dot >= 0.75f * prior.getDistanceSquared() * step.getDistanceSquared()
        val fast = elapsedMillis <= 36L && step.getDistanceSquared() >= touchSlop * touchSlop / 64f
        return touchSlop * if (fast && aligned) 0.5f else 0.625f
    }

    fun tap(
        dragLocked: Boolean,
        longPress: Boolean,
    ): AndroidHomeAction.TrackpadClick? =
        when {
            moved || dragLocked -> null
            scrolling || longPress -> AndroidHomeAction.TrackpadClick(MouseButtonType.Right)
            else -> AndroidHomeAction.TrackpadClick(MouseButtonType.Left)
        }
}
