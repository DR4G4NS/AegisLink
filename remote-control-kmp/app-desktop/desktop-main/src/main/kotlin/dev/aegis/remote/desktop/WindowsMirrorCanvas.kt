package dev.aegis.remote.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.BorderLayout
import java.awt.Canvas
import java.awt.Color
import java.awt.EventQueue
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyEvent
import java.util.concurrent.Executor
import javax.swing.JPanel
import javax.swing.Timer

private val edt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()

/** Owns one scrcpy window across replacements of the heavyweight AWT peer. */
internal class WindowsMirrorCanvas : Canvas() {
    private var mirror: Mirror? = null
    var ready by mutableStateOf(false)
        private set

    // SDL may resize itself on rotation without an AWT resize event.
    private val rotationCheck = Timer(500) { resizeMirror() }

    init {
        background = Color.BLACK
        addComponentListener(
            object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) = resizeMirror()
            },
        )
    }

    // Each SwingPanel owns a distinct container. Only a showing container may
    // claim the canvas. Disposing the previous frame cannot remove the new peer.
    fun createHost(): JPanel =
        JPanel(BorderLayout()).apply {
            background = Color.BLACK
            addHierarchyListener { event ->
                if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) {
                    EventQueue.invokeLater {
                        val canvas = this@WindowsMirrorCanvas
                        if (isShowing && canvas.parent !== this) {
                            add(canvas, BorderLayout.CENTER)
                            validate()
                        } else if (!isShowing && canvas.parent === this) {
                            remove(canvas)
                        }
                    }
                }
            }
        }

    suspend fun bind(
        process: Process,
        title: String,
    ) {
        val target =
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(15_000L) {
                    var found: Mirror? = null
                    while (process.isAlive && found == null) {
                        found = findMirror(process, title)
                        if (found == null) delay(100)
                    }
                    found
                }
            } ?: error("scrcpy window unavailable")
        withContext(edt) {
            check(mirror?.process?.isAlive != true && target.owned())
            // The user may have navigated away while the first frame was loading.
            if (isDisplayable) attach(target) else User32.INSTANCE.ShowWindow(target.handle, WinUser.SW_HIDE)
            mirror = target
            ready = true
        }
    }

    override fun addNotify() {
        super.addNotify()
        updateMirror(::attach)
    }

    override fun removeNotify() {
        rotationCheck.stop()
        // Detach before AWT destroys its peer and all native children.
        updateMirror { target ->
            val api = User32.INSTANCE
            val child = target.handle
            api.ShowWindow(child, WinUser.SW_HIDE)
            check(api.SetParent(child, null) == target.host)
            target.host = null
            val style = api.GetWindowLong(child, WinUser.GWL_STYLE)
            api.SetWindowLong(child, WinUser.GWL_STYLE, (style and WinUser.WS_CHILD.inv()) or WinUser.WS_POPUP)
        }
        super.removeNotify()
    }

    private fun updateMirror(action: (Mirror) -> Unit) {
        val target = mirror ?: return
        runCatching {
            check(target.owned())
            action(target)
        }.onFailure {
            rotationCheck.stop()
            mirror = null
            if (target.process.isAlive) target.process.destroy()
        }
    }

    private fun attach(target: Mirror) {
        val api = User32.INSTANCE
        val child = target.handle
        val host = HWND(checkNotNull(Native.getComponentPointer(this)))
        api.ShowWindow(child, WinUser.SW_HIDE)
        val style = api.GetWindowLong(child, WinUser.GWL_STYLE)
        val frame = WinUser.WS_POPUP or WinUser.WS_OVERLAPPEDWINDOW
        api.SetWindowLong(child, WinUser.GWL_STYLE, (style and frame.inv()) or WinUser.WS_CHILD)
        check(api.GetWindowLong(child, WinUser.GWL_STYLE) and WinUser.WS_CHILD != 0)
        api.SetParent(child, host)
        check(api.GetParent(child) == host)
        target.host = host
        fit(child, host, initial = true)
        rotationCheck.start()
    }

    private fun resizeMirror() {
        if (!isDisplayable) return
        updateMirror { target -> target.host?.let { fit(target.handle, it, initial = false) } }
    }

    private fun fit(
        child: HWND,
        host: HWND,
        initial: Boolean,
    ) {
        val api = User32.INSTANCE
        val bounds = RECT()
        check(api.GetClientRect(host, bounds))
        val showChild = initial || (isShowing && !api.IsWindowVisible(child))
        if (!showChild) {
            val current = RECT()
            check(api.GetClientRect(child, current))
            if (bounds.right == current.right && bounds.bottom == current.bottom) return
        }
        val flags = WinUser.SWP_NOZORDER or WinUser.SWP_NOACTIVATE
        val show = if (showChild) WinUser.SWP_FRAMECHANGED or WinUser.SWP_SHOWWINDOW else 0
        check(api.SetWindowPos(child, null, 0, 0, bounds.right.coerceAtLeast(1), bounds.bottom.coerceAtLeast(1), flags or show))
    }
}

private class Mirror(
    val process: Process,
    val handle: HWND,
) {
    var host: HWND? = null

    fun owned(): Boolean {
        val pid = IntByReference()
        return process.isAlive && User32.INSTANCE.GetWindowThreadProcessId(handle, pid) != 0 && pid.value == process.pid().toInt()
    }
}

private fun findMirror(
    process: Process,
    title: String,
): Mirror? {
    val api = User32.INSTANCE
    val text = CharArray(title.length + 2)
    var found: Mirror? = null
    api.EnumWindows(
        { handle, _ ->
            val window = Mirror(process, handle)
            if (window.owned() && api.IsWindowVisible(handle)) {
                if (api.GetWindowText(handle, text, text.size) == title.length && Native.toString(text) == title) found = window
            }
            found == null
        },
        null,
    )
    return found
}
