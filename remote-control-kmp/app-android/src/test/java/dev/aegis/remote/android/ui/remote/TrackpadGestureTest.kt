package dev.aegis.remote.android.ui.remote

import androidx.compose.ui.geometry.Offset
import dev.aegis.remote.android.home.AndroidHomeAction
import dev.aegis.remote.core.input.MouseButtonType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrackpadGestureTest {
    private val gesture = TrackpadGesture(Offset.Zero, touchSlop = 4f)

    @Test
    fun quickContinuousSwipeStartsEarlierAndCannotClick() {
        val swipe = TrackpadGesture(Offset.Zero, touchSlop = 8f)
        assertNull(swipe.move(Offset(3f, 0f), elapsedMillis = 12))
        assertEquals(AndroidHomeAction.TrackpadMove(2f, 0f), swipe.move(Offset(6f, 0f), elapsedMillis = 24))
        assertEquals(AndroidHomeAction.TrackpadMove(2f, 0f), swipe.move(Offset(8f, 0f), elapsedMillis = 36))
        assertNull(swipe.tap(dragLocked = false, longPress = false))
    }

    @Test
    fun shorterThresholdRequiresFastAlignedSamples() {
        val curved = TrackpadGesture(Offset.Zero, touchSlop = 8f)
        assertNull(curved.move(Offset(2f, 0f), elapsedMillis = 10))
        assertNull(curved.move(Offset(3f, 4f), elapsedMillis = 24))
        val slow = TrackpadGesture(Offset.Zero, touchSlop = 8f)
        assertNull(slow.move(Offset(3f, 0f), elapsedMillis = 24))
        assertNull(slow.move(Offset(5f, 0f), elapsedMillis = 54))
        val fast = TrackpadGesture(Offset.Zero, touchSlop = 8f)
        assertNull(fast.move(Offset(-3f, 0f), elapsedMillis = 15))
        assertEquals(AndroidHomeAction.TrackpadMove(-1f, 0f), fast.move(Offset(-5f, 0f), elapsedMillis = 29))
        assertNull(fast.tap(false, false))
    }

    @Test
    fun jitterReversalSlowAndPrecisionKeepTheAndroidThreshold() {
        assertNull(gesture.move(Offset(3f, 0f), elapsedMillis = 12))
        assertNull(gesture.move(Offset(-3f, 0f), elapsedMillis = 24))
        assertNull(gesture.move(Offset(-4f, 0f), elapsedMillis = 150))
        assertEquals(AndroidHomeAction.TrackpadClick(MouseButtonType.Left), gesture.tap(false, false))
        val precise = TrackpadGesture(Offset.Zero, touchSlop = 4f, precise = true)
        assertNull(precise.move(Offset(2f, 0f), elapsedMillis = 12))
        assertNull(precise.move(Offset(4f, 0f), elapsedMillis = 24))
    }

    @Test
    fun precisionReducesPointerTravelWithoutSlowingTwoFingerScroll() {
        val precise = TrackpadGesture(Offset.Zero, touchSlop = 4f, precise = true)
        assertEquals(AndroidHomeAction.TrackpadMove(4f, 0f), precise.move(Offset(12f, 0f)))
        assertNull(precise.move(Offset.Zero, Offset(20f, 0f)))
        assertEquals(AndroidHomeAction.TrackpadScroll(0f, 8f), precise.move(Offset(0f, 12f), Offset(20f, 12f)))
    }

    @Test
    fun smallMovementsRemainTapsAndLongPressRightClicks() {
        assertNull(gesture.move(Offset(2f, 2f)))
        assertEquals(AndroidHomeAction.TrackpadClick(MouseButtonType.Left), gesture.tap(dragLocked = false, longPress = false))
        assertEquals(AndroidHomeAction.TrackpadClick(MouseButtonType.Right), gesture.tap(dragLocked = false, longPress = true))
    }

    @Test
    fun movementPreservesOnlyTravelBeyondSlopAndNeverClicksOnRelease() {
        assertNull(gesture.move(Offset(3f, 0f)))
        assertEquals(AndroidHomeAction.TrackpadMove(8f, 0f), gesture.move(Offset(12f, 0f)))
        assertEquals(AndroidHomeAction.TrackpadMove(-1f, 0f), gesture.move(Offset(11f, 0f)))
        assertNull(gesture.tap(dragLocked = false, longPress = true))
    }

    @Test
    fun switchingFingerCountCannotJumpTheCursorOrTriggerAClickAfterMovement() {
        gesture.move(Offset(12f, 0f))
        assertNull(gesture.move(Offset(12f, 0f), Offset(220f, 36f)))
        assertNull(gesture.move(Offset(12f, 2f), Offset(220f, 38f)))
        assertNull(gesture.tap(dragLocked = false, longPress = false))
        assertEquals(AndroidHomeAction.TrackpadScroll(0f, 4f), gesture.move(Offset(12f, 8f), Offset(220f, 44f)))
        assertNull(gesture.move(Offset(12f, 20f)))
        assertNull(gesture.tap(dragLocked = false, longPress = false))
    }

    @Test
    fun dragLockSuppressesBothTapButtons() {
        assertNull(gesture.tap(dragLocked = true, longPress = false))
        assertNull(gesture.move(Offset.Zero, Offset(200f, 60f)))
        assertNull(gesture.tap(dragLocked = true, longPress = false))
        assertEquals(AndroidHomeAction.TrackpadClick(MouseButtonType.Right), gesture.tap(dragLocked = false, longPress = false))
    }
}
