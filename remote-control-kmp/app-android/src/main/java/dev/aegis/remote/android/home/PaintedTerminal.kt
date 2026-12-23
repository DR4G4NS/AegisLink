package dev.aegis.remote.android.home

import dev.aegis.remote.core.terminal.TerminalFrame
import dev.aegis.remote.core.terminal.TerminalOutput
import dev.aegis.remote.core.terminal.TerminalTextBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.produceIn

internal data class PaintedTerminal(
    val epoch: Long,
    val frame: TerminalFrame,
)

/** Decode every packet in order. Only superseded, complete snapshots can be skipped by the UI. */
internal fun Flow<TerminalOutput>.terminalFrames(
    columns: () -> Int = { 80 },
    clearEpoch: () -> Long,
): Flow<PaintedTerminal> =
    flow {
        coroutineScope {
            val stream = this@terminalFrames.buffer(16).produceIn(this)
            var epoch = clearEpoch()
            var buffer = TerminalTextBuffer(maxLines = 1_000)
            var lastPaint = 0L
            while (true) {
                val received = stream.receiveCatching()
                received.exceptionOrNull()?.let { throw it }
                val first = received.getOrNull() ?: break
                // Interactive input paints immediately. Consecutive bursts share one frame.
                val elapsed = (System.nanoTime() - lastPaint) / 1_000_000
                if (elapsed in 0L..11L) delay(12L - elapsed)
                if (epoch != clearEpoch()) {
                    epoch = clearEpoch()
                    buffer = TerminalTextBuffer(maxLines = 1_000)
                }
                val width = columns()
                buffer.append(first.bytes.toString(Charsets.UTF_8), width)
                var remaining = 32
                while (remaining-- > 0) {
                    val extra = stream.tryReceive().getOrNull() ?: break
                    buffer.append(extra.bytes.toString(Charsets.UTF_8), width)
                }
                emit(PaintedTerminal(epoch, buffer.snapshot()))
                lastPaint = System.nanoTime()
            }
        }
    }.flowOn(Dispatchers.Default).conflate()
