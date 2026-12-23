package dev.aegis.remote.android.routing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class CancellableSocketProbeTest {
    @Test
    fun cancelledProbeDoesNotWaitForBlockingNameResolution() =
        runBlocking<Unit> {
            val started = CompletableDeferred<Unit>()
            val closed = CountDownLatch(1)
            val release = CountDownLatch(1)
            val socket = Closeable { closed.countDown() }
            val job =
                launch(Dispatchers.IO) {
                    socket.cancellableProbe {
                        started.complete(Unit)
                        release.await(6, TimeUnit.SECONDS)
                    }
                }
            try {
                withTimeout(3_000) {
                    started.await()
                    job.cancelAndJoin()
                }
                assertEquals(0L, closed.count)
            } finally {
                release.countDown()
            }
        }

    @Test
    fun cancellationClosesTheSocketBeforeItsReadTimeout() =
        runBlocking<Unit> {
            val started = CompletableDeferred<Unit>()
            val closed = CountDownLatch(1)
            val socket = Closeable { closed.countDown() }
            val job =
                launch(Dispatchers.IO) {
                    socket.cancellableProbe {
                        started.complete(Unit)
                        closed.await(6, TimeUnit.SECONDS)
                    }
                }
            withTimeout(3_000) {
                started.await()
                job.cancelAndJoin()
            }
            assertEquals(0L, closed.count)
        }
}
