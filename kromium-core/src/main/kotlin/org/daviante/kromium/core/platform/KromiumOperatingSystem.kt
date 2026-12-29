package org.daviante.kromium.core.platform

import org.daviante.kromium.core.logging.KromiumLogger
import org.daviante.kromium.core.util.KromiumFileUtils

import java.io.File
import java.util.Locale

/**
 * Operating system identifier with platform-specific paths for CEF.
 */
sealed class KromiumOperatingSystem(val name: String, private vararg val aliases: String) {

    data object MacOS : KromiumOperatingSystem("mac", "mac", "darwin", "osx") {
        /**
         * Resolves the effective macOS JBR bundle root (`Contents/` when extracted from an official
         * JetBrains Runtime `.tar.gz` archive, or [installDir] itself when pre-flattened or pointed
         * directly at `Contents`).
         */
        fun resolveBundleRoot(installDir: File): File {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val contentsDir = KromiumFileUtils.resolveChild(safeBase, "Contents")
            return if (
                contentsDir != null &&
                contentsDir.isDirectory &&
                (File(contentsDir, "Frameworks").isDirectory || File(contentsDir, "Home").isDirectory)
            ) {
                contentsDir
            } else {
                safeBase
            }
        }

        /**
         * Resolves the actual directory where CEF frameworks and helper apps reside.
         * In JBR 25, they live inside cef_server.app/Contents/Frameworks.
         * In older JBR releases, they live directly under Frameworks.
         */
        private fun resolveCefFrameworksDir(installDir: File): File {
            val safeBase = resolveBundleRoot(installDir)
            val cefServerDir = KromiumFileUtils.resolveChild(safeBase, "Frameworks/cef_server.app/Contents/Frameworks")
            return if (cefServerDir != null && cefServerDir.exists()) {
                cefServerDir
            } else {
                KromiumFileUtils.resolveChild(safeBase, "Frameworks") ?: File(safeBase, "Frameworks")
            }
        }

        /**
         * Ensures required symbolic links exist under Frameworks/ so dyld can locate
         * Chromium Embedded Framework.framework and helper apps via standard rpath.
         */
        fun ensureMacFrameworkLinks(installDir: File) {
            val safeBase = resolveBundleRoot(installDir).canonicalFile
            if (safeBase.path.contains("..")) return

            val frameworksDir = File(safeBase, "Frameworks").canonicalFile
            if (!frameworksDir.canonicalPath.startsWith(safeBase.canonicalPath)) return

            val cefServerFrameworks = File(frameworksDir, "cef_server.app/Contents/Frameworks").canonicalFile
            if (!cefServerFrameworks.canonicalPath.startsWith(frameworksDir.canonicalPath)) return

            if (cefServerFrameworks.exists() && cefServerFrameworks.isDirectory) {
                frameworksDir.mkdirs()
                val children = cefServerFrameworks.listFiles() ?: emptyArray()
                for (child in children) {
                    val childName = child.name
                    if (childName.contains("..") || childName.contains("/") || childName.contains("\\")) continue
                    val symlinkFile = File(frameworksDir, childName).canonicalFile
                    if (!symlinkFile.canonicalPath.startsWith(frameworksDir.canonicalPath)) continue
                    val childCanonical = child.canonicalFile
                    if (!childCanonical.canonicalPath.startsWith(cefServerFrameworks.canonicalPath)) continue

                    val linkTarget = java.nio.file.Path.of("cef_server.app/Contents/Frameworks/$childName")
                    // Remove broken or dangling symlink if present
                    if (java.nio.file.Files.isSymbolicLink(symlinkFile.toPath()) && !symlinkFile.exists()) {
                        try { java.nio.file.Files.delete(symlinkFile.toPath()) } catch (_: Throwable) {}
                    }

                    if (!symlinkFile.exists() && !java.nio.file.Files.isSymbolicLink(symlinkFile.toPath())) {
                        try {
                            java.nio.file.Files.createSymbolicLink(symlinkFile.toPath(), linkTarget)
                        } catch (e: Exception) {
                            try {
                                if (childCanonical.isDirectory) {
                                    childCanonical.copyRecursively(symlinkFile, overwrite = true)
                                } else {
                                    java.nio.file.Files.copy(childCanonical.toPath(), symlinkFile.toPath())
                                }
                            } catch (t: Throwable) {
                                KromiumLogger.w("MacOS", "Failed to link or copy $childName to Frameworks", t)
                            }
                        }
                    }
                }

                val rootFrameworkLink = File(safeBase, "Chromium Embedded Framework.framework").canonicalFile
                if (!rootFrameworkLink.canonicalPath.startsWith(safeBase.canonicalPath)) return

                if (java.nio.file.Files.isSymbolicLink(rootFrameworkLink.toPath()) && !rootFrameworkLink.exists()) {
                    try { java.nio.file.Files.delete(rootFrameworkLink.toPath()) } catch (_: Throwable) {}
                }
                if (!rootFrameworkLink.exists() && !java.nio.file.Files.isSymbolicLink(rootFrameworkLink.toPath())) {
                    try {
                        java.nio.file.Files.createSymbolicLink(
                            rootFrameworkLink.toPath(),
                            java.nio.file.Path.of("Frameworks/cef_server.app/Contents/Frameworks/Chromium Embedded Framework.framework")
                        )
                    } catch (_: Exception) {}
                }
            }
        }

        fun getFrameworkPath(installDir: File, inFrameworks: Boolean = false): String {
            val safeBase = resolveBundleRoot(installDir)
            val baseDir = if (inFrameworks) resolveCefFrameworksDir(safeBase) else safeBase
            val frameworkFile = KromiumFileUtils.resolveChild(baseDir, "Chromium Embedded Framework.framework")
                ?: File(baseDir, "Chromium Embedded Framework.framework")
            return frameworkFile.canonicalPath
        }

        fun getMainBundlePath(installDir: File): String {
            val frameworksDir = resolveCefFrameworksDir(installDir)
            val bundleFile = KromiumFileUtils.resolveChild(frameworksDir, "jcef Helper.app")
                ?: File(frameworksDir, "jcef Helper.app")
            return bundleFile.canonicalPath
        }

        override fun getResourcesPath(installDir: File): String {
            return "${getFrameworkPath(installDir, true)}/Resources"
        }

        override fun getBrowserPath(installDir: File): String {
            val frameworksDir = resolveCefFrameworksDir(installDir)
            val helperFile = KromiumFileUtils.resolveChild(frameworksDir, "jcef Helper.app/Contents/MacOS/jcef Helper")
                ?: File(frameworksDir, "jcef Helper.app/Contents/MacOS/jcef Helper")
            return helperFile.canonicalPath
        }

        override fun getServerPath(installDir: File): String? {
            val safeBase = resolveBundleRoot(installDir)
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "Frameworks/cef_server.app/Contents/MacOS/cef_server"),
                KromiumFileUtils.resolveChild(safeBase, "cef_server.app/Contents/MacOS/cef_server"),
                KromiumFileUtils.resolveChild(safeBase, "bin/cef_server")
            ).filterNotNull()
            return candidates.firstOrNull { it.exists() }?.canonicalPath
        }

        override fun getFixedArgs(installDir: File, args: Collection<String>): Collection<String> {
            return (listOf(
                "--framework-dir-path=${getFrameworkPath(installDir, true)}",
                "--main-bundle-path=${getMainBundlePath(installDir)}",
                "--browser-subprocess-path=${getBrowserPath(installDir)}"
            ) + args)
        }
    }

    data object Linux : KromiumOperatingSystem("linux", "linux") {
        override fun getBrowserPath(installDir: File): String {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "lib/jcef_helper"),
                KromiumFileUtils.resolveChild(safeBase, "bin/jcef_helper"),
                KromiumFileUtils.resolveChild(safeBase, "jcef_helper")
            ).filterNotNull()
            return (candidates.firstOrNull { it.exists() } ?: File(safeBase, "lib/jcef_helper")).canonicalPath
        }

        override fun getServerPath(installDir: File): String? {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "bin/cef_server"),
                KromiumFileUtils.resolveChild(safeBase, "lib/cef_server"),
                KromiumFileUtils.resolveChild(safeBase, "cef_server")
            ).filterNotNull()
            return candidates.firstOrNull { it.exists() }?.canonicalPath
        }

        override fun getFixedArgs(installDir: File, args: Collection<String>): Collection<String> {
            val subProcessArg = "--browser-subprocess-path=${getBrowserPath(installDir)}"
            return if (args.any { it.startsWith("--browser-subprocess-path=") }) {
                args
            } else {
                listOf(subProcessArg) + args
            }
        }

        override fun getResourcesPath(installDir: File): String {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "lib/resources.pak")?.parentFile,
                KromiumFileUtils.resolveChild(safeBase, "resources.pak")?.parentFile,
                KromiumFileUtils.resolveChild(safeBase, "bin/resources.pak")?.parentFile
            ).filterNotNull()
            return (candidates.firstOrNull { it.exists() } ?: File(safeBase, "lib")).canonicalPath
        }
    }

    data object Windows : KromiumOperatingSystem("windows", "win", "windows") {
        override fun getBrowserPath(installDir: File): String {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "bin/jcef_helper.exe"),
                KromiumFileUtils.resolveChild(safeBase, "jcef_helper.exe"),
                KromiumFileUtils.resolveChild(safeBase, "bin/jcef_helper"),
                KromiumFileUtils.resolveChild(safeBase, "jcef_helper")
            ).filterNotNull()
            return (candidates.firstOrNull { it.exists() } ?: File(safeBase, "bin/jcef_helper.exe")).canonicalPath
        }

        override fun getServerPath(installDir: File): String? {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "bin/cef_server.exe"),
                KromiumFileUtils.resolveChild(safeBase, "cef_server.exe"),
                KromiumFileUtils.resolveChild(safeBase, "bin/cef_server"),
                KromiumFileUtils.resolveChild(safeBase, "cef_server")
            ).filterNotNull()
            return candidates.firstOrNull { it.exists() }?.canonicalPath
        }

        override fun getFixedArgs(installDir: File, args: Collection<String>): Collection<String> {
            val subProcessArg = "--browser-subprocess-path=${getBrowserPath(installDir)}"
            return if (args.any { it.startsWith("--browser-subprocess-path=") }) {
                args
            } else {
                listOf(subProcessArg) + args
            }
        }

        override fun getResourcesPath(installDir: File): String {
            val safeBase = KromiumFileUtils.sanitizeDirectory(installDir) ?: installDir.canonicalFile
            val candidates = listOf(
                KromiumFileUtils.resolveChild(safeBase, "bin/resources.pak")?.parentFile,
                KromiumFileUtils.resolveChild(safeBase, "resources.pak")?.parentFile,
                KromiumFileUtils.resolveChild(safeBase, "lib/resources.pak")?.parentFile
            ).filterNotNull()
            return (candidates.firstOrNull { it.exists() } ?: File(safeBase, "bin")).canonicalPath
        }
    }

    fun matches(osName: String): Boolean {
        val lower = osName.lowercase(Locale.ENGLISH)
        return aliases.any { lower.startsWith(it) || lower.contains(it) }
    }

    val isMacOS: Boolean get() = this is MacOS
    val isLinux: Boolean get() = this is Linux
    val isWindows: Boolean get() = this is Windows

    open fun getFixedArgs(installDir: File, args: Collection<String>): Collection<String> = args

    open fun getServerPath(installDir: File): String? = null

    open fun getResourcesPath(installDir: File): String = installDir.canonicalPath

    open fun getBrowserPath(installDir: File): String = File(installDir, "jcef_helper").canonicalPath

    val dynamicLibraryExtension: String
        get() = when (this) {
            Windows -> ".dll"
            Linux -> ".so"
            MacOS -> ".dylib"
        }

    override fun toString(): String = when (this) {
        MacOS -> "MacOS"
        Linux -> "Linux"
        Windows -> "Windows"
    }

    companion object {
        fun fromSystem(osName: String = System.getProperty("os.name") ?: ""): KromiumOperatingSystem? {
            return when {
                MacOS.matches(osName) -> MacOS
                Linux.matches(osName) -> Linux
                Windows.matches(osName) -> Windows
                else -> null
            }
        }
    }
}

