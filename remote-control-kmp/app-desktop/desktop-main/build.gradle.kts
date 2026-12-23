import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":app-desktop:desktop-agent"))
    implementation(project(":app-desktop:desktop-capture"))
    implementation(project(":app-desktop:desktop-clipboard"))
    implementation(project(":app-desktop:desktop-input"))
    implementation(project(":shared:core-model"))
    implementation(project(":shared:core-monitor"))
    implementation(project(":shared:core-pairing"))
    implementation(project(":shared:core-security"))
    implementation(project(":shared:core-storage"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.jna.platform)

    testImplementation(kotlin("test"))
}

// Only desktop runs and native distributions need the upstream tools. Keep tests and compilation offline.
val hostOs = System.getProperty("os.name").lowercase().substringBefore(' ')
val bundleScrcpy =
    hostOs in setOf("windows", "linux") &&
        System.getProperty("os.arch") in setOf("amd64", "x86_64") &&
        providers
            .gradleProperty("bundleScrcpy")
            .orElse("true")
            .get()
            .toBoolean()
val scrcpyResources = layout.buildDirectory.dir("generated/scrcpyResources")

if (bundleScrcpy) {
    val windows = hostOs == "windows"
    val versionTag = "v5.1"
    val archiveName = if (windows) "scrcpy-win64-$versionTag.zip" else "scrcpy-linux-x86_64-$versionTag.tar.gz"
    // Published in Genymobile/scrcpy at the matching tag, doc/windows.md and doc/linux.md.
    val sha256 =
        if (windows) {
            "c605b06a5875f54dcceecc499dcee0eca0e3102ecfacf738660c12dbcbdc78d4"
        } else {
            "2baf9aa7ce484f23fea9acde48dc9d339a271c04ba36df301a6741ffa96e769e"
        }
    val archive =
        rootProject.layout.buildDirectory
            .file("downloads/$archiveName")
            .get()
            .asFile
    val offline = gradle.startParameter.isOffline
    val verifyScrcpyArchive =
        tasks.register("verifyScrcpyArchive") {
            outputs.file(archive)
            outputs.upToDateWhen { false }
            doLast {
                val source =
                    if (archive.isFile) {
                        archive
                    } else {
                        check(!offline) { "Offline build requires $archive" }
                        val download = temporaryDir.resolve(archiveName)
                        val url = URI("https://github.com/Genymobile/scrcpy/releases/download/$versionTag/$archiveName")
                        val connection = url.toURL().openConnection()
                        connection.connectTimeout = 20_000
                        connection.readTimeout = 60_000
                        connection.getInputStream().use { input -> download.outputStream().use { input.copyTo(it) } }
                        download
                    }
                val digest = MessageDigest.getInstance("SHA-256").digest(source.readBytes())
                check(HexFormat.of().formatHex(digest) == sha256) { "SHA-256 mismatch for $source" }
                if (source != archive) Files.move(source.toPath(), archive.toPath())
            }
        }
    val prepareBundledScrcpy =
        tasks.register<Sync>("prepareBundledScrcpy") {
            dependsOn(verifyScrcpyArchive)
            from(if (windows) zipTree(archive) else tarTree(resources.gzip(archive)))
            into(scrcpyResources.map { it.dir("$hostOs-x64/scrcpy") })
            includeEmptyDirs = false
            // Retain the client, server, ADB, libraries, artwork and original license.
            exclude("**/*.bat", "**/*.vbs", "**/*.1")
            eachFile { path = name }
        }
    tasks.withType<Sync>().configureEach {
        if (name == "prepareAppResources") dependsOn(prepareBundledScrcpy)
    }

    if (!windows) {
        // Compose 1.6 copies app resources without the Unix mode bits. Package the repaired image.
        tasks.withType<AbstractJPackageTask>().configureEach {
            if (targetFormat == TargetFormat.AppImage) {
                doLast {
                    val tools = destinationDir.get().asFile.resolve("${packageName.get()}/lib/app/resources/scrcpy")
                    for (tool in listOf("scrcpy", "adb")) {
                        check(tools.resolve(tool).setExecutable(true, false)) { "Could not make $tool executable" }
                    }
                }
            } else if (targetFormat == TargetFormat.Deb || targetFormat == TargetFormat.Rpm) {
                val imageTask = if ("Release" in name) "createReleaseDistributable" else "createDistributable"
                val image = tasks.named<AbstractJPackageTask>(imageTask)
                appImage.set(image.flatMap { it.destinationDir.dir(it.packageName.get()) })
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.aegis.remote.desktop.MainKt"

        nativeDistributions {
            if (bundleScrcpy) appResourcesRootDir.set(scrcpyResources)
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Aegis Remote Desktop"
            packageVersion = project.version.toString()
            description = "Visible desktop agent for pairing and controlling an approved PC from Aegis Remote Control."
            copyright = "Copyright 2026 Aegis Remote Control contributors"
            vendor = "Aegis Remote Control"
            licenseFile.set(project.file("src/main/package/LICENSE.txt"))
            modules(
                "java.desktop",
                "java.logging",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.prefs",
                "java.sql",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )

            windows {
                iconFile.set(project.file("src/main/package/windows/aegis.ico"))
                menuGroup = "Aegis Remote Control"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "8d87fa7d-7c2d-4c23-9f29-4f3cb67fd6d1"
            }

            linux {
                iconFile.set(project.file("src/main/package/linux/aegis.png"))
                shortcut = true
                menuGroup = "Network"
                appCategory = "Network"
                debMaintainer = "Aegis Remote Control contributors"
                rpmLicenseType = "MIT"
            }
        }
    }
}
