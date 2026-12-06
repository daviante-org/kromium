package org.daviante.kromium.jcef.bootstrap

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.daviante.kromium.api.bootstrap.KromiumEngineDownloadConfig
import org.daviante.kromium.api.bootstrap.KromiumEngineDownloadSource
import org.daviante.kromium.api.bootstrap.KromiumPlatformUrlResolver
import org.daviante.kromium.api.error.KromiumException
import org.daviante.kromium.core.platform.KromiumArchitecture
import org.daviante.kromium.core.platform.KromiumOperatingSystem
import org.daviante.kromium.core.platform.KromiumPlatformInfo
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JcefEngineDownloaderTest {

    private val allPlatforms = listOf(
        KromiumPlatformInfo(KromiumOperatingSystem.Windows, KromiumArchitecture.X64) to "windows-x64",
        KromiumPlatformInfo(KromiumOperatingSystem.Windows, KromiumArchitecture.Arm64) to "windows-aarch64",
        KromiumPlatformInfo(KromiumOperatingSystem.MacOS, KromiumArchitecture.X64) to "osx-x64",
        KromiumPlatformInfo(KromiumOperatingSystem.MacOS, KromiumArchitecture.Arm64) to "osx-aarch64",
        KromiumPlatformInfo(KromiumOperatingSystem.Linux, KromiumArchitecture.X64) to "linux-x64",
        KromiumPlatformInfo(KromiumOperatingSystem.Linux, KromiumArchitecture.Arm64) to "linux-aarch64"
    )

    private fun createMockClient(engine: MockEngine): HttpClient {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
        return HttpClient(engine) {
            install(ContentNegotiation) {
                json(json)
                json(json, ContentType("application", "vnd.github+json"))
            }
        }
    }

    @Test
    fun `default config resolves pinned JetBrains CDN URLs across all 6 platforms without calling GitHub API`() = runTest {
        var httpCalls = 0
        val mockEngine = MockEngine {
            httpCalls++
            respond(content = "Should not be called", status = HttpStatusCode.InternalServerError)
        }

        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.defaultSource())
            .build()

        for ((platform, slug) in allPlatforms) {
            val resolved = downloader.resolvePackageUrl(config, platform)
            val expected =
                "${JcefVersionConstants.JETBRAINS_JBR_CDN_BASE}/jbr_jcef-${JcefVersionConstants.JBR_VERSION}-$slug-${JcefVersionConstants.JBR_BUILD}.tar.gz"
            assertEquals(expected, resolved.bundleUrl)
            assertEquals("$expected.checksum", resolved.checksumUrl)
            assertFalse(resolved.isZip)
            assertEquals(".tar.gz", resolved.archiveExtension)
        }
        assertEquals(0, httpCalls, "Default source must not call GitHub API")
        downloader.close()
    }

    @Test
    fun `directUrl source resolves static and dynamic URLs and handles null resolver`() = runTest {
        val mockEngine = MockEngine { respond(content = "", status = HttpStatusCode.OK) }
        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val winPlatform = allPlatforms.first().first

        val staticConfig = KromiumEngineDownloadConfig.builder()
            .source(
                KromiumEngineDownloadSource.directUrl(
                    "https://cdn.example.com/jcef-win.zip",
                    "https://cdn.example.com/jcef-win.zip.checksum"
                )
            )
            .build()
        val resolvedStatic = downloader.resolvePackageUrl(staticConfig, winPlatform)
        assertEquals("https://cdn.example.com/jcef-win.zip", resolvedStatic.bundleUrl)
        assertEquals("https://cdn.example.com/jcef-win.zip.checksum", resolvedStatic.checksumUrl)
        assertTrue(resolvedStatic.isZip)
        assertEquals(".zip", resolvedStatic.archiveExtension)

        val nullResolverConfig = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.directUrl(KromiumPlatformUrlResolver { null }))
            .build()
        assertFailsWith<KromiumException.NoBundleAvailable> {
            downloader.resolvePackageUrl(nullResolverConfig, winPlatform)
        }
        downloader.close()
    }

    @Test
    fun `explicit GitHubRelease source sends User-Agent and resolves standard jbr_jcef across all 6 platforms`() = runTest {
        var capturedUserAgent: String? = null
        var capturedPath: String? = null

        val bodyLines = allPlatforms.joinToString("\\n") { (_, slug) ->
            val base = "https://cache-redirector.jetbrains.com/intellij-jbr"
            "| $slug | JBRSDK debug | $base/jbrsdk_jcef-25.0.5.1-$slug-b635.117_pdb.zip |" +
                "\\n| $slug | JBRSDK fastdebug | $base/jbr_jcef-25.0.5.1-$slug-fastdebug-b635.117.tar.gz |" +
                "\\n| $slug | JBRSDK JCEF | $base/jbrsdk_jcef-25.0.5.1-$slug-b635.117.tar.gz |" +
                "\\n| $slug | JBR JCEF | $base/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz | $base/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz.checksum |"
        }
        val releaseJson = """{"tag_name":"jbr-release-25.0.5.1b635.117","name":"Release 25.0.5.1b635.117","body":"$bodyLines","assets":[]}"""

        val mockEngine = MockEngine { request ->
            capturedUserAgent = request.headers[HttpHeaders.UserAgent]
            capturedPath = request.url.encodedPath
            respond(
                content = releaseJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/vnd.github+json")
            )
        }

        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.githubRelease(releaseTag = "jbr-release-25.0.5.1b635.117"))
            .build()

        for ((platform, slug) in allPlatforms) {
            val resolved = downloader.resolvePackageUrl(config, platform)
            assertNotNull(capturedUserAgent)
            assertTrue(capturedUserAgent!!.startsWith("Kromium/"))
            assertEquals("/repos/JetBrains/JetBrainsRuntime/releases/tags/jbr-release-25.0.5.1b635.117", capturedPath)
            assertEquals(
                "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz",
                resolved.bundleUrl
            )
            assertEquals(
                "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz.checksum",
                resolved.checksumUrl
            )
        }
        downloader.close()
    }

    @Test
    fun `GitHubRelease falls back to release assets and throws NoBundleAvailable when none match`() = runTest {
        val assetsJson = """
            {
              "tag_name": "v1.0.0",
              "name": "v1.0.0",
              "body": "No links in body",
              "assets": [
                {"name": "jcef-windows-x64.tar.gz", "browser_download_url": "https://example.com/jcef-windows-x64.tar.gz", "size": 100},
                {"name": "jcef-windows-x64.tar.gz.checksum", "browser_download_url": "https://example.com/jcef-windows-x64.tar.gz.checksum", "size": 64}
              ]
            }
        """.trimIndent()

        val mockEngine = MockEngine {
            respond(
                content = assetsJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/vnd.github+json")
            )
        }

        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.githubRelease())
            .build()

        val winResolved = downloader.resolvePackageUrl(config, allPlatforms.first().first)
        assertEquals("https://example.com/jcef-windows-x64.tar.gz", winResolved.bundleUrl)
        assertEquals("https://example.com/jcef-windows-x64.tar.gz.checksum", winResolved.checksumUrl)

        val macPlatform = KromiumPlatformInfo(KromiumOperatingSystem.MacOS, KromiumArchitecture.Arm64)
        assertFailsWith<KromiumException.NoBundleAvailable> {
            downloader.resolvePackageUrl(config, macPlatform)
        }
        downloader.close()
    }

    @Test
    fun `GitHubRelease throws DownloadFailed on HTTP 403 and HTTP 500`() = runTest {
        val winPlatform = allPlatforms.first().first
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.githubRelease())
            .build()

        for (status in listOf(HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests, HttpStatusCode.InternalServerError)) {
            val mockEngine = MockEngine { respond(content = "error", status = status) }
            val downloader = JcefEngineDownloader(createMockClient(mockEngine))
            assertFailsWith<KromiumException.DownloadFailed> {
                downloader.resolvePackageUrl(config, winPlatform)
            }
            downloader.close()
        }
    }

    @Test
    fun `downloadToFile verifies SHA-256 checksum and detects mismatch or HTTP errors`() = runTest {
        val payload = "kromium-test-bundle-payload".toByteArray()
        val validSha256 = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val mockEngine = MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/bundle.tar.gz") -> respond(
                    content = payload,
                    status = HttpStatusCode.OK
                )
                request.url.encodedPath.endsWith("/valid.checksum") -> respond(
                    content = "$validSha256  bundle.tar.gz",
                    status = HttpStatusCode.OK
                )
                request.url.encodedPath.endsWith("/bad.checksum") -> respond(
                    content = "0".repeat(64) + "  bundle.tar.gz",
                    status = HttpStatusCode.OK
                )
                else -> respond(content = "Not Found", status = HttpStatusCode.NotFound)
            }
        }

        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val tempFile = Files.createTempFile("kromium-dl-test-", ".tar.gz").toFile()
        try {
            // 1. Valid download + checksum
            downloader.downloadToFile(
                JcefEngineDownloader.ResolvedPackage(
                    "https://example.com/bundle.tar.gz",
                    "https://example.com/valid.checksum"
                ),
                tempFile
            ) {}
            assertEquals(payload.size.toLong(), tempFile.length())

            // 2. Checksum mismatch
            assertFailsWith<KromiumException.ChecksumMismatch> {
                downloader.downloadToFile(
                    JcefEngineDownloader.ResolvedPackage(
                        "https://example.com/bundle.tar.gz",
                        "https://example.com/bad.checksum"
                    ),
                    tempFile
                ) {}
            }

            // 3. Download without checksum
            downloader.downloadToFile(
                JcefEngineDownloader.ResolvedPackage("https://example.com/bundle.tar.gz", null),
                tempFile
            ) {}
            assertTrue(tempFile.exists())

            // 4. HTTP 404 failure
            assertFailsWith<KromiumException.DownloadFailed> {
                downloader.downloadToFile(
                    JcefEngineDownloader.ResolvedPackage("https://example.com/missing.tar.gz", null),
                    tempFile
                ) {}
            }
        } finally {
            tempFile.delete()
            downloader.close()
        }
    }

    @Test
    fun `manual source throws NoBundleAvailable`() = runTest {
        val mockEngine = MockEngine { respond(content = "", status = HttpStatusCode.OK) }
        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.manual())
            .build()

        assertFailsWith<KromiumException.NoBundleAvailable> {
            downloader.resolvePackageUrl(config, allPlatforms.first().first)
        }
        assertNull(config.installDir)
        downloader.close()
    }
}
