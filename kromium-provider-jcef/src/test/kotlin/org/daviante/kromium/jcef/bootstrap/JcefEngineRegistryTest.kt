package org.daviante.kromium.jcef.bootstrap

import org.daviante.kromium.core.platform.KromiumArchitecture
import org.daviante.kromium.core.platform.KromiumOperatingSystem
import org.daviante.kromium.core.platform.KromiumPlatformInfo
import org.daviante.kromium.core.platform.KromiumPlatformProvider
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JcefEngineRegistryTest {

    @Test
    fun testDefaultInstallDir() {
        val dir = JcefEngineRegistry.defaultInstallDir()
        assertNotNull(dir, "Default install dir must not be null")
        assertTrue(
            dir.path.contains("jcef", ignoreCase = true) || dir.path.contains("kromium", ignoreCase = true),
            "Install directory path should reflect its purpose"
        )
    }

    @Test
    fun testInstallationMarking() {
        val tempDir = Files.createTempDirectory("kromium-test-registry").toFile()

        try {
            assertFalse(JcefEngineRegistry.isInstalled(tempDir), "Should not be installed initially")

            JcefEngineRegistry.markInstalled(tempDir)

            // Single partial binary should NOT qualify as fully installed
            File(tempDir, "jcef.dll").createNewFile()
            File(tempDir, "libcef.so").createNewFile()
            val platform = KromiumPlatformProvider.instance.current()
            if (platform.os == KromiumOperatingSystem.Windows || platform.os == KromiumOperatingSystem.Linux) {
                assertFalse(JcefEngineRegistry.isInstalled(tempDir), "Should NOT be installed when only one required library is present")
            }

            // Create complete dummy files to simulate a real installation based on OS
            File(tempDir, "libcef.dll").createNewFile()
            File(tempDir, "libjcef.so").createNewFile()
            val macDir = File(tempDir, "Chromium Embedded Framework.framework")
            macDir.mkdirs()

            assertTrue(JcefEngineRegistry.isInstalled(tempDir), "Should be installed after marking and placing complete binaries")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testMacOsContentsBundleDetectionAcrossAllPlatforms() {
        val originalProvider = KromiumPlatformProvider.instance
        KromiumPlatformProvider.instance = object : KromiumPlatformProvider {
            override fun current(): KromiumPlatformInfo =
                KromiumPlatformInfo(KromiumOperatingSystem.MacOS, KromiumArchitecture.Arm64)
        }
        try {
            val emptyDir = Files.createTempDirectory("kromium-test-mac-empty").toFile()
            try {
                assertFalse(JcefEngineRegistry.isInstalled(emptyDir))
            } finally {
                emptyDir.deleteRecursively()
            }

            val rootFrameworkDir = Files.createTempDirectory("kromium-test-mac-root").toFile()
            try {
                File(rootFrameworkDir, "Chromium Embedded Framework.framework").mkdirs()
                assertTrue(JcefEngineRegistry.isInstalled(rootFrameworkDir))
            } finally {
                rootFrameworkDir.deleteRecursively()
            }

            val directFrameworksDir = Files.createTempDirectory("kromium-test-mac-frameworks").toFile()
            try {
                File(directFrameworksDir, "Contents/Frameworks/Chromium Embedded Framework.framework").mkdirs()
                assertTrue(JcefEngineRegistry.isInstalled(directFrameworksDir))
            } finally {
                directFrameworksDir.deleteRecursively()
            }

            val nestedServerDir = Files.createTempDirectory("kromium-test-mac-cefserver").toFile()
            try {
                File(nestedServerDir, "Contents/Frameworks/cef_server.app/Contents/Frameworks/Chromium Embedded Framework.framework").mkdirs()
                assertTrue(JcefEngineRegistry.isInstalled(nestedServerDir))
            } finally {
                nestedServerDir.deleteRecursively()
            }
        } finally {
            KromiumPlatformProvider.instance = originalProvider
        }
    }

    @Test
    fun testBootstrapperInstallDirAndJawtResolutionHelpers() {
        val tempDir = Files.createTempDirectory("kromium-test-bootstrap-helpers").toFile()
        try {
            File(tempDir, "Contents/Frameworks").mkdirs()
            assertEquals(
                File(tempDir, "Contents").canonicalPath,
                JcefBootstrapper.resolveEffectiveInstallDir(tempDir, KromiumOperatingSystem.MacOS).canonicalPath
            )
            assertEquals(
                tempDir.canonicalPath,
                JcefBootstrapper.resolveEffectiveInstallDir(tempDir, KromiumOperatingSystem.Linux).canonicalPath
            )

            // 1. jawt succeeds via host JVM
            val calls = mutableListOf<String>()
            JcefBootstrapper.loadLibraryPreferringHostJawt(
                libName = "jawt",
                loadHostLibrary = { calls.add("host:$it") },
                loadBundledLibrary = { calls.add("bundled:$it"); true }
            )
            assertEquals(listOf("host:jawt"), calls)

            // 2. jawt falls back to bundled library when host throws
            calls.clear()
            JcefBootstrapper.loadLibraryPreferringHostJawt(
                libName = "JAWT",
                loadHostLibrary = { throw UnsatisfiedLinkError("no host jawt") },
                loadBundledLibrary = { calls.add("bundled:$it"); true }
            )
            assertEquals(listOf("bundled:JAWT"), calls)

            // 3. non-jawt prefers bundled library first
            calls.clear()
            JcefBootstrapper.loadLibraryPreferringHostJawt(
                libName = "jcef",
                loadHostLibrary = { calls.add("host:$it") },
                loadBundledLibrary = { calls.add("bundled:$it"); true }
            )
            assertEquals(listOf("bundled:jcef"), calls)

            // 4. non-jawt falls back to host when bundled returns false
            calls.clear()
            JcefBootstrapper.loadLibraryPreferringHostJawt(
                libName = "jcef",
                loadHostLibrary = { calls.add("host:$it") },
                loadBundledLibrary = { calls.add("bundled:$it"); false }
            )
            assertEquals(listOf("bundled:jcef", "host:jcef"), calls)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
