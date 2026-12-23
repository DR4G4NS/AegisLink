package dev.aegis.remote.desktop.webrtc

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowsCaptureTimerTest {
    private val calls = mutableListOf<Int>()

    private fun fake(status: Int = 0) =
        object : MultimediaTimer {
            override fun timeBeginPeriod(period: Int): Int {
                calls += period
                return status
            }

            override fun timeEndPeriod(period: Int): Int {
                calls += -period
                return 0
            }
        }

    @Test
    fun pairsRequestsAcrossRepeatedSettingsAndClosure() {
        val timer = WindowsCaptureTimer { fake() }
        timer.update(24)
        timer.update(60)
        timer.update(60)
        timer.update(30)
        timer.update(60)
        timer.close()
        timer.close()
        assertEquals(listOf(1, -1, 1, -1), calls)
    }

    @Test
    fun unavailableOrRefusedPrecisionDoesNotBreakCaptureOrReleaseSomeoneElsesRequest() {
        WindowsCaptureTimer { throw UnsatisfiedLinkError() }.use { it.update(60) }
        WindowsCaptureTimer { fake(97) }.use { it.update(60) }
        assertEquals(listOf(1), calls)
    }
}
