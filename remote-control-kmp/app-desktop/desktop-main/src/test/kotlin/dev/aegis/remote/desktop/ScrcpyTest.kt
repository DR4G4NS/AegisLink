package dev.aegis.remote.desktop

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScrcpyTest {
    private val tools = ScrcpyTools(File("local tools/scrcpy"), File("local tools/adb"))
    private val phone = AdbDevice("ABC-0123", "Pixel 9", "device")
    private val tablet = AdbDevice("192.168.1.20:42190", "Pixel Tablet", "device")

    @Test
    fun parsesUsbWirelessAndUnavailableDevicesWithoutDaemonNoise() {
        val devices =
            parseAdbDevices(
                """
                * daemon started successfully
                List of devices attached
                ABC-0123    device product:test model:Pixel_9 transport_id:1
                192.168.1.20:42190 device model:Pixel_Tablet transport_id:2
                ABC-0123    device
                abc123 unauthorized
                emulator-5554 offline
                """.trimIndent(),
            )
        assertEquals(listOf(phone, tablet), devices.filter { it.ready })
        assertEquals(listOf("unauthorized", "offline"), devices.filterNot { it.ready }.map { it.status })
        assertTrue(parseAdbDevices("List of devices attached\r\n\r\n").isEmpty())
    }

    @Test
    fun selectsOneSpecificSerialWithoutShellOrAutomaticClipboard() {
        listOf(phone, tablet).forEach { target ->
            val builder = tools.command(target)
            assertEquals(tools.scrcpy.absolutePath, builder.command().first())
            assertEquals(listOf("--serial=${target.serial}"), builder.command().filter { it.startsWith("--serial") })
            assertEquals(tools.adb.absolutePath, builder.environment()["ADB"])
            assertTrue("--no-clipboard-autosync" in builder.command())
            assertTrue("--no-audio" in builder.command())
        }
        assertFailsWith<IllegalArgumentException> { tools.command(phone.copy(status = "unauthorized")) }
        assertFailsWith<IllegalArgumentException> { tools.command(phone.copy(serial = "bad --tcpip")) }
    }

    @Test
    fun embeddedSessionsHaveUniqueTitlesEvenOnTheSamePort() {
        val similar = tablet.copy(serial = "192.168.1.21:42190")
        val first = tools.command(tablet, embedded = true).command()
        assertTrue("--window-title=${tablet.windowTitle}" in first)
        assertTrue("--window-borderless" in first)
        assertTrue("--background-color=#000000" in first)
        assertFalse("--window-title=${similar.windowTitle}" in first)
        assertFalse("--window-borderless" in tools.command(tablet, embedded = false).command())
        assertEquals(null, ScrcpyTools.bundled(null))
        assertEquals(null, ScrcpyTools.bundled("relative-path"))
    }

    @Test
    fun gridFitsPortraitAndLandscapeWorkspaces() {
        assertEquals(1, mirrorColumns(1, 840f, 530f))
        assertEquals(2, mirrorColumns(2, 840f, 530f))
        assertEquals(3, mirrorColumns(3, 840f, 530f))
        assertEquals(2, mirrorColumns(4, 840f, 530f))
        assertEquals(1, mirrorColumns(2, 285f, 560f))
    }

    @Test
    fun multipleSessionsCanStopIndependentlyAndCannotBeDuplicated() =
        runBlocking {
            val launches = mutableListOf<String>()
            val control =
                AndroidControl(this, tools) { _, target, _ ->
                    launches += target.serial
                    awaitCancellation()
                }
            control.start(phone)
            control.start(phone)
            control.start(tablet)
            control.start(phone.copy(serial = "other", status = "unauthorized"))
            yield()
            assertEquals(listOf(phone.serial, tablet.serial), launches)
            assertEquals(2, control.activeCount)
            val selected = control.active.first { it.device == phone }
            control.showFullscreen(selected)
            assertEquals(phone, control.fullscreen?.device)
            control.stop(phone)
            yield()
            assertEquals(null, control.fullscreen)
            control.showFullscreen(selected)
            assertEquals(null, control.fullscreen)
            assertFalse(control.running(phone))
            assertTrue(control.running(tablet))
            control.stopAll()
            yield()
            assertEquals(0, control.activeCount)
        }

    @Test
    fun failedStartAndImmediateCancellationReleaseTheSerial() =
        runBlocking {
            val control = AndroidControl(this, tools) { _, _, _ -> 1 }
            control.start(phone)
            control.stop(phone)
            yield()
            assertFalse(control.running(phone))
            control.start(phone)
            yield()
            assertTrue(control.failed(phone))
            assertEquals(0, control.activeCount)
            control.start(tablet)
            yield()
            assertTrue(control.failed(phone))
            assertTrue(control.failed(tablet))
        }
}
