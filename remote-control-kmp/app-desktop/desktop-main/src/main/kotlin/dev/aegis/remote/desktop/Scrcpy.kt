package dev.aegis.remote.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal const val SCRCPY_VERSION = "5.1"
internal val windowsMirroring = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

internal enum class AndroidKey(
    val code: String,
) {
    Back("4"),
    Home("3"),
    Recents("187"),
}

private val serialPattern = Regex("""[a-zA-Z0-9_.:\[\]%-]{1,200}""")
private val columns = Regex("""\s+""")

internal data class AdbDevice(
    val serial: String,
    val model: String?,
    val status: String,
) {
    val windowTitle: String get() = "Aegis - Android $serial"
    val ready: Boolean get() = status == "device" && serialPattern.matches(serial) && !serial.startsWith('-')
}

internal fun parseAdbDevices(output: String): List<AdbDevice> =
    output
        .lineSequence()
        .dropWhile { !it.startsWith("List of devices attached") }
        .drop(1)
        .mapNotNull { line ->
            val fields = line.trim().split(columns)
            val serial = fields.first()
            val status = fields.getOrNull(1) ?: return@mapNotNull null
            if (!serialPattern.matches(serial) || serial.startsWith('-')) return@mapNotNull null
            val model =
                fields
                    .firstOrNull { it.startsWith("model:") }
                    ?.substringAfter(':')
                    ?.replace('_', ' ')
                    ?.takeIf { it.isNotBlank() }
            AdbDevice(serial, model, status)
        }.distinctBy { it.serial }
        .toList()

internal data class ScrcpyTools(
    val scrcpy: File,
    val adb: File,
) {
    fun devices(): List<AdbDevice> {
        val output = readCommand(adb, "devices", "-l")
        check(output.contains("List of devices attached"))
        return parseAdbDevices(output)
    }

    fun navigate(
        device: AdbDevice,
        key: AndroidKey,
    ) {
        require(device.ready)
        val result = readCommand(adb, "-s", device.serial, "shell", "input", "keyevent", key.code)
        check(result.isBlank())
    }

    fun command(
        device: AdbDevice,
        embedded: Boolean = windowsMirroring,
    ): ProcessBuilder {
        require(device.ready)
        val arguments =
            buildList {
                add(scrcpy.absolutePath)
                add("--serial=${device.serial}")
                add("--window-title=${device.windowTitle}")
                add("--no-clipboard-autosync")
                add("--no-audio")
                add("--max-size=1600")
                add("--max-fps=60")
                if (embedded) {
                    add("--background-color=#000000")
                    add("--window-borderless")
                    add("--no-window-aspect-ratio-lock")
                    add("--window-x=-30000")
                    add("--window-y=-30000")
                }
            }
        return ProcessBuilder(arguments).apply {
            environment()["ADB"] = adb.absolutePath
            environment()["SCRCPY_SERVER_PATH"] = File(scrcpy.parentFile, "scrcpy-server").absolutePath
            redirectOutput(ProcessBuilder.Redirect.DISCARD)
            redirectError(ProcessBuilder.Redirect.DISCARD)
        }
    }

    companion object {
        fun bundled(resources: String? = System.getProperty("compose.application.resources.dir")): ScrcpyTools? {
            val directory = File(resources ?: return null, "scrcpy")
            val suffix = if (windowsMirroring) ".exe" else ""
            val tools = ScrcpyTools(File(directory, "scrcpy$suffix"), File(directory, "adb$suffix"))
            return tools.takeIf { directory.isAbsolute && listOf(it.scrcpy, it.adb).all { file -> file.isFile && file.canExecute() } }
        }
    }
}

// Drain stdout concurrently so a long list of devices cannot fill the OS pipe.
private fun readCommand(
    executable: File,
    vararg arguments: String,
): String {
    val child =
        ProcessBuilder(executable.absolutePath, *arguments)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    return try {
        val output = CompletableFuture.supplyAsync { child.inputStream.bufferedReader().use { it.readText() } }
        check(child.waitFor(8, TimeUnit.SECONDS) && child.exitValue() == 0)
        output.get(1, TimeUnit.SECONDS)
    } finally {
        if (child.isAlive) child.destroyForcibly()
    }
}

internal suspend fun mirrorAndroid(
    tools: ScrcpyTools,
    device: AdbDevice,
    canvas: WindowsMirrorCanvas?,
): Int =
    withContext(Dispatchers.IO) {
        val process = tools.command(device, embedded = canvas != null).start()
        try {
            canvas?.bind(process, device.windowTitle)
            runInterruptible { process.waitFor() }
        } finally {
            stopMirrorProcess(process)
        }
    }

internal fun stopMirrorProcess(process: Process) {
    if (!process.isAlive) return
    process.destroy()
    if (!process.waitFor(700, TimeUnit.MILLISECONDS)) process.destroyForcibly()
}
