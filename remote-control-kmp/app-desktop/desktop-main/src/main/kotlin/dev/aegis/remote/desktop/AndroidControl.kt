package dev.aegis.remote.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AndroidSession(
    val device: AdbDevice,
    val canvas: WindowsMirrorCanvas?,
    val job: Job,
) {
    var navigating by mutableStateOf(false)
    var navigationFailed by mutableStateOf(false)
}

// Sessions belong to the application. Switching pages or hiding the window only detaches the views.
internal class AndroidControl(
    private val scope: CoroutineScope,
    private val tools: ScrcpyTools? = ScrcpyTools.bundled(),
    private val mirror: suspend (ScrcpyTools, AdbDevice, WindowsMirrorCanvas?) -> Int = ::mirrorAndroid,
) {
    private val sessions = mutableStateMapOf<String, AndroidSession>()
    private val failures = mutableStateMapOf<String, Boolean>()
    val activeCount: Int get() = sessions.size
    val hasEmbeddedScreens: Boolean get() = windowsMirroring && sessions.isNotEmpty()
    val singleEmbeddedScreen: Boolean get() = windowsMirroring && sessions.size == 1
    val active: List<AndroidSession> get() = sessions.values.sortedBy { it.device.serial }
    var fullscreen by mutableStateOf<AndroidSession?>(null)
        private set
    var devices by mutableStateOf(emptyList<AdbDevice>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun refresh() {
        if (busy) return
        if (tools == null) {
            error = "android.missing"
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                devices = withContext(Dispatchers.IO) { tools.devices() }
                failures.keys.retainAll(devices.map { it.serial }.toSet())
            } catch (_: Exception) {
                ensureActive()
                devices = emptyList()
                error = "android.scan_error"
            } finally {
                busy = false
            }
        }
    }

    fun running(device: AdbDevice): Boolean = device.serial in sessions

    fun failed(device: AdbDevice): Boolean = device.serial in failures

    fun start(device: AdbDevice) {
        if (tools == null || running(device) || !device.ready) return
        failures.remove(device.serial)
        val canvas = if (windowsMirroring) WindowsMirrorCanvas() else null
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (mirror(tools, device, canvas) != 0) failures[device.serial] = true
                } catch (_: Exception) {
                    ensureActive()
                    failures[device.serial] = true
                }
            }
        sessions[device.serial] = AndroidSession(device, canvas, job)
        job.invokeOnCompletion {
            if (fullscreen?.device?.serial == device.serial) fullscreen = null
            sessions.remove(device.serial)
        }
        job.start()
    }

    fun showFullscreen(session: AndroidSession?) {
        if (session == null || sessions[session.device.serial] === session) fullscreen = session
    }

    fun navigate(
        session: AndroidSession,
        key: AndroidKey,
    ) {
        if (tools == null || session.navigating) return
        if (sessions[session.device.serial] !== session || !session.job.isActive) return
        session.navigating = true
        session.navigationFailed = false
        scope.launch(session.job) {
            try {
                withContext(Dispatchers.IO) { tools.navigate(session.device, key) }
            } catch (_: Exception) {
                ensureActive()
                session.navigationFailed = true
            } finally {
                session.navigating = false
            }
        }
    }

    fun stop(device: AdbDevice) {
        sessions[device.serial]?.job?.cancel()
    }

    fun stopAll() = active.forEach { it.job.cancel() }
}
