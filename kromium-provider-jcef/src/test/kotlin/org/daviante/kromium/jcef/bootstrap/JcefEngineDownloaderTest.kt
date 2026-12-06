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
import org.daviante.kromium.api.error.KromiumException
import org.daviante.kromium.core.platform.KromiumArchitecture
import org.daviante.kromium.core.platform.KromiumOperatingSystem
import org.daviante.kromium.core.platform.KromiumPlatformInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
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
        val config = KromiumEngineDownloadConfig.builder().build()

        for ((platform, slug) in allPlatforms) {
            val resolved = downloader.resolvePackageUrl(config, platform)
            val expected =
                "${JcefVersionConstants.JETBRAINS_JBR_CDN_BASE}/jbr_jcef-${JcefVersionConstants.JBR_VERSION}-$slug-${JcefVersionConstants.JBR_BUILD}.tar.gz"
            assertEquals(expected, resolved.bundleUrl)
            assertEquals("$expected.checksum", resolved.checksumUrl)
        }
        assertEquals(0, httpCalls, "Default source must not call GitHub API")
    }

    @Test
    fun `explicit GitHubRelease source sends User-Agent and resolves standard jbr_jcef across all 6 platforms`() = runTest {
        var capturedUserAgent: String? = null

        val bodyLines = allPlatforms.joinToString("\\n") { (_, slug) ->
            val base = "https://cache-redirector.jetbrains.com/intellij-jbr"
            "| $slug | JBRSDK debug | $base/jbrsdk_jcef-25.0.5.1-$slug-b635.117_pdb.zip |" +
                "\\n| $slug | JBRSDK JCEF | $base/jbrsdk_jcef-25.0.5.1-$slug-b635.117.tar.gz |" +
                "\\n| $slug | JBR JCEF | $base/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz | $base/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz.checksum |"
        }
        val releaseJson = """{"tag_name":"jbr-release-25.0.5.1b635.117","name":"Release 25.0.5.1b635.117","body":"$bodyLines","assets":[]}"""

        val mockEngine = MockEngine { request ->
            capturedUserAgent = request.headers[HttpHeaders.UserAgent]
            respond(
                content = releaseJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/vnd.github+json")
            )
        }

        val downloader = JcefEngineDownloader(createMockClient(mockEngine))
        val config = KromiumEngineDownloadConfig.builder()
            .source(KromiumEngineDownloadSource.githubRelease())
            .build()

        for ((platform, slug) in allPlatforms) {
            val resolved = downloader.resolvePackageUrl(config, platform)
            assertNotNull(capturedUserAgent)
            assertTrue(capturedUserAgent!!.startsWith("Kromium/"))
            assertEquals(
                "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz",
                resolved.bundleUrl
            )
            assertEquals(
                "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-25.0.5.1-$slug-b635.117.tar.gz.checksum",
                resolved.checksumUrl
            )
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
    }
}
