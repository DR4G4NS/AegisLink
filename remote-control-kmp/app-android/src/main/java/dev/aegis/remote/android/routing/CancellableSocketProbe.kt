package dev.aegis.remote.android.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable

/** Close the socket on cancellation, without holding up a winning route if DNS is still blocked. */
internal suspend fun <T> Closeable.cancellableProbe(block: () -> T): T =
    suspendCancellableCoroutine { pending ->
        pending.invokeOnCancellation { runCatching { close() } }
        Dispatchers.IO.asExecutor().execute {
            if (pending.isActive) pending.resumeWith(runCatching(block))
        }
    }
