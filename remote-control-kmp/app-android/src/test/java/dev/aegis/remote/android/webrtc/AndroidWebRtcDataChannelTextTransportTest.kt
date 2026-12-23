package dev.aegis.remote.android.webrtc

import dev.aegis.remote.core.webrtc.MAX_OUTBOUND_BUFFERED_AMOUNT_BYTES
import dev.aegis.remote.protocol.MAX_PROTOCOL_TEXT_PAYLOAD_BYTES
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AndroidWebRtcDataChannelTextTransportTest {
    @Test
    fun closingDuringSendWaitsForNativeReturnAndDisposesOnce() =
        runTest {
            val handle = FakeAndroidDataChannelHandle()
            val transport = AndroidWebRtcDataChannelTextTransport(handle)
            handle.duringSend = {
                launch(start = CoroutineStart.UNDISPATCHED) { transport.close() }
                assertEquals(0, handle.closes)
            }
            transport.sendText("moving")
            transport.close()
            assertEquals(1, handle.closes)
            assertFailsWith<IllegalStateException> { transport.sendText("stale") }
            assertEquals(listOf("moving"), handle.sent)
        }

    @Test
    fun inboundFailureBlocksNewInputBeforeCollectorDisposesChannel() =
        runTest {
            val handle = FakeAndroidDataChannelHandle()
            val transport = AndroidWebRtcDataChannelTextTransport(handle)
            handle.receive("a".repeat(MAX_PROTOCOL_TEXT_PAYLOAD_BYTES + 1))
            assertEquals(0, handle.closes)
            assertFailsWith<IllegalStateException> { transport.sendText("stale") }
            transport.close()
            assertEquals(1, handle.closes)
        }

    @Test
    fun utf8BytesAreUsedForCapacityAndTransmission() =
        runTest {
            val text = "á😀"
            val bytes = text.encodeToByteArray()
            val exact = MAX_OUTBOUND_BUFFERED_AMOUNT_BYTES - bytes.size
            val handle = FakeAndroidDataChannelHandle(exact)
            AndroidWebRtcDataChannelTextTransport(handle).sendText(text)
            assertEquals(listOf(text), handle.sent)
            val full = FakeAndroidDataChannelHandle(exact + 1)
            AndroidWebRtcDataChannelTextTransport(full, dropWhenOverCapacity = true).sendText(text)
            assertEquals(emptyList(), full.sent)
        }

    @Test
    fun multibytePayloadStillRespectsTheProtocolLimit() =
        runTest {
            val handle = FakeAndroidDataChannelHandle(0)
            val transport = AndroidWebRtcDataChannelTextTransport(handle)
            val limit = "á".repeat(MAX_PROTOCOL_TEXT_PAYLOAD_BYTES / 2)
            transport.sendText(limit)
            assertFailsWith<IllegalArgumentException> { transport.sendText(limit + "x") }
            assertEquals(listOf(limit), handle.sent)
        }

    @Test
    fun pointerDropsWhenBufferedAmountExceedsCap() =
        runTest {
            val handle = FakeAndroidDataChannelHandle(bufferedAmount = 256L * 1_024L)
            val transport = AndroidWebRtcDataChannelTextTransport(handle, dropWhenOverCapacity = true)

            transport.sendText("pointer-burst")

            assertEquals(emptyList(), handle.sent)
        }

    @Test
    fun controlRejectsWhenBufferedAmountExceedsCap() =
        runTest {
            val handle = FakeAndroidDataChannelHandle(bufferedAmount = 256L * 1_024L)
            val transport = AndroidWebRtcDataChannelTextTransport(handle, dropWhenOverCapacity = false)

            assertFailsWith<IllegalStateException> { transport.sendText("control") }
            assertEquals(emptyList(), handle.sent)
        }

    @Test
    fun controlSendsWhenBufferHasRoom() =
        runTest {
            val handle = FakeAndroidDataChannelHandle(bufferedAmount = 0)
            val transport = AndroidWebRtcDataChannelTextTransport(handle)

            transport.sendText("control")

            assertEquals(listOf("control"), handle.sent)
        }
}

private class FakeAndroidDataChannelHandle(
    private val bufferedAmount: Long = 0L,
) : AndroidDataChannelHandle {
    private var observer: AndroidDataChannelObserver? = null
    val sent = mutableListOf<String>()
    var duringSend: () -> Unit = {}
    var closes = 0

    fun receive(payload: String) = checkNotNull(observer).onMessage(payload)

    override fun register(observer: AndroidDataChannelObserver) {
        this.observer = observer
    }

    override fun unregister() = Unit

    override fun sendText(payload: String): Boolean {
        duringSend()
        sent += payload
        return true
    }

    override fun bufferedAmountBytes(): Long = bufferedAmount

    override fun close() {
        closes++
    }
}
