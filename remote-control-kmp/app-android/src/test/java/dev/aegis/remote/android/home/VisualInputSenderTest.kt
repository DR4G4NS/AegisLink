package dev.aegis.remote.android.home

import dev.aegis.remote.core.input.MouseButtonType
import dev.aegis.remote.core.input.RemoteInputEvent
import dev.aegis.remote.core.input.RemoteInputEvent.MouseButton
import dev.aegis.remote.core.input.RemoteInputEvent.MouseMoveRelative
import dev.aegis.remote.core.input.RemoteInputLimits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(ExperimentalCoroutinesApi::class)
class VisualInputSenderTest {
    @Test
    fun sendsImmediatelyAndAddsOnlyMovesBehindTheBusySender() =
        runTest(UnconfinedTestDispatcher()) {
            val owner = Any()
            val sender = VisualInputSender(this, Mutex(), StandardTestDispatcher(testScheduler))
            val sent = mutableListOf<RemoteInputEvent>()
            val busy = CompletableDeferred<Unit>()

            fun submit(vararg events: RemoteInputEvent) {
                sender.submit(
                    owner = owner,
                    events = events.toList(),
                    isCurrent = { true },
                    send = {
                        sent += it
                        busy.await()
                    },
                    onFailure = { throw it },
                )
            }
            val first = MouseMoveRelative(1, 1)
            val press = MouseButton(MouseButtonType.Left, true)
            val release = MouseButton(MouseButtonType.Left, false)
            submit(first)
            runCurrent()
            assertEquals(listOf<RemoteInputEvent>(first), sent)
            submit(MouseMoveRelative(12, -10))
            submit(MouseMoveRelative(-2, 5))
            submit(press, release)
            submit(MouseMoveRelative(3, -4))
            submit(MouseMoveRelative(4, 9))
            busy.complete(Unit)
            runCurrent()
            assertEquals(listOf(first, MouseMoveRelative(10, -5), press, release, MouseMoveRelative(7, 5)), sent)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    fun replacementOrRevocationDiscardsPendingMotion() =
        runTest(UnconfinedTestDispatcher()) {
            val lock = Mutex(locked = true)
            val sender = VisualInputSender(this, lock, StandardTestDispatcher(testScheduler))
            val sent = mutableListOf<RemoteInputEvent>()
            var allowed = true

            fun move(
                owner: Any,
                delta: Int,
            ) {
                sender.submit(owner, listOf(MouseMoveRelative(delta, 0)), { allowed }, { sent += it }, { throw it })
            }
            val replacement = Any()
            move(Any(), 8)
            move(replacement, 2)
            lock.unlock()
            runCurrent()
            lock.lock()
            move(replacement, 4)
            allowed = false
            lock.unlock()
            runCurrent()
            assertEquals(listOf<RemoteInputEvent>(MouseMoveRelative(2, 0)), sent)
            assertFalse(lock.isLocked)
        }

    @Test
    fun invalidationBeforeTheWorkerRunsReleasesTheMutexWithoutSending() =
        runTest(UnconfinedTestDispatcher()) {
            val lock = Mutex()
            val sender = VisualInputSender(this, lock, StandardTestDispatcher(testScheduler))
            var sent = false
            sender.submit(Any(), listOf(MouseMoveRelative(2, 3)), { true }, { sent = true }, { throw it })
            sender.invalidate()
            runCurrent()
            assertFalse(sent)
            assertFalse(lock.isLocked)
        }

    @Test
    fun gestureBoundariesAndHostLimitsNeverLoseMotion() =
        runTest(UnconfinedTestDispatcher()) {
            val owner = Any()
            val lock = Mutex(locked = true)
            val sender = VisualInputSender(this, lock, StandardTestDispatcher(testScheduler))
            val sent = mutableListOf<RemoteInputEvent>()
            val moves =
                listOf<RemoteInputEvent>(
                    MouseMoveRelative(1, 0),
                    MouseMoveRelative(2, 0),
                    MouseMoveRelative(RemoteInputLimits().maxRelativeDelta, 0),
                )
            moves.forEachIndexed { index, move ->
                if (index == 1) sender.endMotion()
                sender.submit(owner, listOf(move), { true }, { sent += it }, { throw it })
            }
            lock.unlock()
            runCurrent()
            assertEquals(moves, sent)
        }
}
