package dev.aegis.remote.desktop.webrtc

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.win32.StdCallLibrary
import java.nio.file.Path

/** A short Windows timer tick matters for the native capture thread's sub-frame sleeps. */
internal class WindowsCaptureTimer(
    private val load: () -> MultimediaTimer? = ::loadTimer,
) : AutoCloseable {
    private var active: MultimediaTimer? = null

    @Synchronized
    fun update(fps: Int) {
        if (fps <= 30) {
            close()
        } else if (active == null) {
            // A missing API or unsupported resolution must never prevent a session.
            active = runCatching { load()?.takeIf { it.timeBeginPeriod(TICK_MS) == 0 } }.getOrNull()
        }
    }

    @Synchronized
    override fun close() {
        val timer = active ?: return
        active = null
        runCatching { timer.timeEndPeriod(TICK_MS) }
    }

    private companion object {
        const val TICK_MS = 1
    }
}

internal interface MultimediaTimer : StdCallLibrary {
    fun timeBeginPeriod(period: Int): Int

    fun timeEndPeriod(period: Int): Int
}

private fun loadTimer(): MultimediaTimer? {
    if (!Platform.isWindows()) return null
    val root = System.getenv("SystemRoot") ?: return null
    val library = Path.of(root, "System32", "winmm.dll")
    if (!library.isAbsolute) return null
    return Native.load(library.toString(), MultimediaTimer::class.java)
}
