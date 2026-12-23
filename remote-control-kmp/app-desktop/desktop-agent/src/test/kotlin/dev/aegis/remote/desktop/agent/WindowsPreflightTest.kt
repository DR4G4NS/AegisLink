package dev.aegis.remote.desktop.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

class WindowsPreflightTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun nonWindowsHostReportsUnsupportedOperatingSystem() {
        val report =
            WindowsPreflightDetector(
                osName = "Linux",
                architecture = "amd64",
            ).detect()

        assertEquals("Linux", report.operatingSystem)
        assertEquals(WindowsPreflightStatus.Unavailable, report.capabilities.getValue("operating-system").status)
    }

    @Test
    fun windowsHostReportsCoreCapabilitiesWhenDependenciesArePresent() {
        val home = temporaryHome()
        val scriptRoot = createOpenSshScriptTree(home.resolve("repo/packaging/windows/openssh"))
        val available =
            WindowsPreflightCapability(
                WindowsPreflightStatus.Available,
                "available",
                "No action required",
            )
        val report =
            WindowsPreflightDetector(
                osName = "Windows 11",
                architecture = "amd64",
                userHome = home,
                appData = home.resolve("AppData/Roaming").toString(),
                headless = false,
                portProbe = { true },
                openSshScriptDirectory = { scriptRoot },
                webrtcNativeProbe = { available },
                desktopDuplicationProbe = { _, _ -> available },
                sendInputProbe = { available },
                dpapiProbe = { available },
                networkCategories = { listOf("Private") },
            ).detect()

        assertEquals("windows", report.capabilities.getValue("operating-system").backend)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("network-profile").status)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("architecture").status)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("interactive-session").status)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("openssh-scripts").status)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("openssh-port").status)
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("data-directory").status)
    }

    @Test
    fun headlessWindowsSessionMarksInteractiveCapabilitiesUnavailable() {
        val unavailable =
            WindowsPreflightCapability(
                WindowsPreflightStatus.Unavailable,
                "unavailable",
                "Launch Aegis from an interactive Windows user session",
            )
        val report =
            WindowsPreflightDetector(
                osName = "Windows 11",
                architecture = "amd64",
                headless = true,
                portProbe = { true },
                openSshScriptDirectory = { null },
                webrtcNativeProbe = { unavailable },
                desktopDuplicationProbe = { _, _ -> unavailable },
                sendInputProbe = { unavailable },
                dpapiProbe = { unavailable },
                networkCategories = { listOf("Private") },
            ).detect()

        assertEquals(WindowsPreflightStatus.Unavailable, report.capabilities.getValue("interactive-session").status)
        assertEquals(WindowsPreflightStatus.Unavailable, report.capabilities.getValue("capture").status)
        assertEquals(WindowsPreflightStatus.Unavailable, report.capabilities.getValue("input").status)
        assertEquals(WindowsPreflightStatus.Unavailable, report.capabilities.getValue("clipboard").status)
    }

    @Test
    fun missingOpenSshScriptsAreReportedAsDegraded() {
        val available =
            WindowsPreflightCapability(
                WindowsPreflightStatus.Available,
                "available",
                "No action required",
            )
        val report =
            WindowsPreflightDetector(
                osName = "Windows 11",
                architecture = "amd64",
                headless = false,
                portProbe = { true },
                openSshScriptDirectory = { null },
                webrtcNativeProbe = { available },
                desktopDuplicationProbe = { _, _ -> available },
                sendInputProbe = { available },
                dpapiProbe = { available },
                networkCategories = { listOf("Private") },
            ).detect()

        assertEquals(WindowsPreflightStatus.Degraded, report.capabilities.getValue("openssh-scripts").status)
    }

    @Test
    fun occupiedOpenSshPortIsAvailableWhenManagedServiceIsRunning() {
        val available =
            WindowsPreflightCapability(
                WindowsPreflightStatus.Available,
                "available",
                "No action required",
            )
        val report =
            WindowsPreflightDetector(
                osName = "Windows 11",
                architecture = "amd64",
                headless = false,
                portProbe = { false },
                openSshScriptDirectory = { Path.of("C:/Program Files/Aegis Remote Desktop/provisioning/openssh") },
                webrtcNativeProbe = { available },
                desktopDuplicationProbe = { _, _ -> available },
                sendInputProbe = { available },
                dpapiProbe = { available },
                openSshServiceRunning = { true },
                networkCategories = { listOf("Private") },
            ).detect()

        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("openssh-port").status)
        assertTrue(
            report.capabilities
                .getValue("openssh-port")
                .cause
                .contains("AegisOpenSSH"),
        )
    }

    @Test
    fun publicOnlyNetworkProfileIsDegraded() {
        val report = detectorWithNetworkCategories(listOf("Public")).detect()
        val capability = report.capabilities.getValue("network-profile")
        assertEquals(WindowsPreflightStatus.Degraded, capability.status)
        assertEquals("NETWORK_PUBLIC", capability.cause)
    }

    @Test
    fun spanishPublicCategoryIsTreatedAsPublic() {
        val report = detectorWithNetworkCategories(listOf("Público")).detect()
        assertEquals(WindowsPreflightStatus.Degraded, report.capabilities.getValue("network-profile").status)
    }

    @Test
    fun mixedPrivateAndPublicNetworkStaysAvailable() {
        val report = detectorWithNetworkCategories(listOf("Public", "Private")).detect()
        assertEquals(WindowsPreflightStatus.Available, report.capabilities.getValue("network-profile").status)
    }

    @Test
    fun explicitAndPackagedScriptsTakePriorityOverInstalledScripts() {
        val home = temporaryHome()
        val explicit = createOpenSshScriptTree(home.resolve("override"))
        val packaged = createOpenSshScriptTree(home.resolve("portable/provisioning/openssh"))
        val repository = createOpenSshScriptTree(home.resolve("repo/packaging/windows/openssh"))
        val roots = listOf(home.resolve("portable"), home.resolve("repo"))

        assertEquals(explicit, selectWindowsOpenSshScriptDirectory(listOf(explicit), roots) { error("Unexpected lookup") })
        assertEquals(packaged, selectWindowsOpenSshScriptDirectory(emptyList(), roots) { error("Unexpected lookup") })
        assertEquals(repository, selectWindowsOpenSshScriptDirectory(emptyList(), roots.drop(1)) { null })
    }

    @Test
    fun portableZipCanUseACompleteSystemInstallation() {
        val home = temporaryHome()
        val programFiles = home.resolve("Program Files")
        val install = programFiles.resolve("Aegis Remote Desktop")
        val scripts = createOpenSshScriptTree(install.resolve("provisioning/openssh"))
        val portable = listOf(home.resolve("portable"))

        assertNull(selectWindowsOpenSshScriptDirectory(emptyList(), portable) { programFiles })
        Files.createFile(install.resolve("Aegis Remote Desktop.exe"))
        assertEquals(scripts.toRealPath(), selectWindowsOpenSshScriptDirectory(emptyList(), portable) { programFiles })
        createOpenSshScriptTree(home.resolve("repo/packaging/windows/openssh"))
        assertEquals(scripts.toRealPath(), selectWindowsOpenSshScriptDirectory(emptyList(), portable + listOf(home.resolve("repo"))) { programFiles })
        assertNull(selectWindowsOpenSshScriptDirectory(emptyList(), portable) { null })
        assertNull(selectWindowsOpenSshScriptDirectory(emptyList(), portable) { throw IOException("Unavailable") })
        Files.delete(scripts.resolve(WINDOWS_OPENSSH_SCRIPT_NAMES.first()))
        assertNull(selectWindowsOpenSshScriptDirectory(emptyList(), portable) { programFiles })
    }

    @Test
    fun installedScriptCannotRedirectToAnotherDirectory() {
        val home = temporaryHome()
        val programFiles = home.resolve("Program Files")
        val install = programFiles.resolve("Aegis Remote Desktop")
        val scripts = createOpenSshScriptTree(install.resolve("provisioning/openssh"))
        Files.createFile(install.resolve("Aegis Remote Desktop.exe"))
        val link = scripts.resolve(WINDOWS_OPENSSH_SCRIPT_NAMES.first())
        val otherScript = Files.move(link, home.resolve("other.ps1"))
        try {
            Files.createSymbolicLink(link, otherScript)
        } catch (error: IOException) {
            assumeNoException(error)
        } catch (error: UnsupportedOperationException) {
            assumeNoException(error)
        }
        assertNull(selectWindowsOpenSshScriptDirectory(emptyList(), emptyList()) { programFiles })
    }

    private fun detectorWithNetworkCategories(categories: List<String>): WindowsPreflightDetector {
        val available =
            WindowsPreflightCapability(
                WindowsPreflightStatus.Available,
                "available",
                "No action required",
            )
        return WindowsPreflightDetector(
            osName = "Windows 11",
            architecture = "amd64",
            headless = false,
            portProbe = { true },
            openSshScriptDirectory = { null },
            webrtcNativeProbe = { available },
            desktopDuplicationProbe = { _, _ -> available },
            sendInputProbe = { available },
            dpapiProbe = { available },
            networkCategories = { categories },
        )
    }

    private fun temporaryHome(): Path = temporaryFolder.newFolder().toPath()

    private fun createOpenSshScriptTree(directory: Path): Path {
        Files.createDirectories(directory)
        WINDOWS_OPENSSH_SCRIPT_NAMES.forEach { script ->
            Files.writeString(directory.resolve(script), "# test\n")
        }
        assertTrue(Files.isDirectory(directory))
        return directory
    }
}
