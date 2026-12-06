package org.daviante.kromium.jcef.bootstrap

import org.daviante.kromium.api.bootstrap.KromiumEngineDownloadConfig
import org.daviante.kromium.api.bootstrap.KromiumEngineDownloadSource
import org.daviante.kromium.api.download.KromiumDownloadProgress
import org.daviante.kromium.api.error.KromiumException
import org.daviante.kromium.core.logging.KromiumLogger
import org.daviante.kromium.core.platform.KromiumArchitecture
import org.daviante.kromium.core.platform.KromiumOperatingSystem
import org.daviante.kromium.core.platform.KromiumPlatformInfo
import org.daviante.kromium.core.platform.KromiumPlatformProvider
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.onDownload
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

private const val TAG = "JcefEngineDownloader"

class JcefEngineDownloader(
    private val client: HttpClient = defaultHttpClient()
) {

    data class ResolvedPackage(val bundleUrl: String, val checksumUrl: String?) {
        val isZip: Boolean get() = bundleUrl.endsWith(".zip", ignoreCase = true)
        val archiveExtension: String get() = if (isZip) ".zip" else ".tar.gz"
    }

    /**
     * Resolves the download URL for the JCEF engine bundle matching the current platform.
     *
     * @throws KromiumException.NoBundleAvailable if no compatible bundle is found
     * @throws KromiumException.DownloadFailed if resolving a remote release fails
     */
    suspend fun resolvePackageUrl(
        config: KromiumEngineDownloadConfig,
        platform: KromiumPlatformInfo = KromiumPlatformProvider.instance.current()
    ): ResolvedPackage {
        return when (val source = config.source) {
            is KromiumEngineDownloadSource.Default -> resolvePinnedJetBrainsCdn(platform)
            is KromiumEngineDownloadSource.Manual -> {
                throw KromiumException.NoBundleAvailable("Manual download source configured", null)
            }
            is KromiumEngineDownloadSource.DirectUrl -> {
                val resolvedUrl = source.bundleResolver.resolveUrl(platform)
                    ?: throw KromiumException.NoBundleAvailable("Direct URL resolver returned null for platform", null)
                val resolvedChecksum = source.checksumResolver?.resolveUrl(platform)
                KromiumLogger.d(TAG, "Using direct bundle URL from configuration: $resolvedUrl")
                ResolvedPackage(resolvedUrl, resolvedChecksum)
            }
            is KromiumEngineDownloadSource.GitHubRelease -> resolveFromGitHubRelease(source, platform)
        }
    }

    private fun resolvePinnedJetBrainsCdn(platform: KromiumPlatformInfo): ResolvedPackage {
        val osSlug = when (platform.os) {
            KromiumOperatingSystem.Windows -> "windows"
            KromiumOperatingSystem.MacOS -> "osx"
            KromiumOperatingSystem.Linux -> "linux"
        }
        val archSlug = when (platform.arch) {
            KromiumArchitecture.X64 -> "x64"
            KromiumArchitecture.Arm64 -> "aarch64"
        }
        val bundleUrl =
            "${JcefVersionConstants.JETBRAINS_JBR_CDN_BASE}/jbr_jcef-${JcefVersionConstants.JBR_VERSION}-$osSlug-$archSlug-${JcefVersionConstants.JBR_BUILD}.tar.gz"
        KromiumLogger.d(TAG, "Resolved pinned JetBrains CDN bundle URL: $bundleUrl")
        return ResolvedPackage(bundleUrl, "$bundleUrl.checksum")
    }

    private suspend fun resolveFromGitHubRelease(
        github: KromiumEngineDownloadSource.GitHubRelease,
        platform: KromiumPlatformInfo
    ): ResolvedPackage {
        val endpoint = if (github.releaseTag.isNullOrBlank()) {
            "${github.apiBaseUrl}/repos/${github.repoOwner}/${github.repoName}/releases/latest"
        } else {
            "${github.apiBaseUrl}/repos/${github.repoOwner}/${github.repoName}/releases/tags/${github.releaseTag}"
        }

        KromiumLogger.d(TAG, "Fetching release info from: $endpoint")

        val response = client.get(endpoint) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, USER_AGENT)
            header("X-GitHub-Api-Version", GITHUB_API_VERSION)
        }

        if (response.status.value == 403 || response.status.value == 429) {
            throw KromiumException.DownloadFailed(
                endpoint,
                IllegalStateException("GitHub API rate limit exceeded (HTTP ${response.status.value}). Try again later or use the default/DirectUrl source.")
            )
        } else if (!response.status.isSuccess()) {
            throw KromiumException.DownloadFailed(
                endpoint,
                IllegalStateException("Failed to fetch release info: HTTP ${response.status.value}")
            )
        }

        val release: JcefGitHubRelease = response.body()

        val osKeywords = when (platform.os) {
            KromiumOperatingSystem.Windows -> listOf("windows", "win")
            KromiumOperatingSystem.MacOS -> listOf("osx", "mac", "darwin")
            KromiumOperatingSystem.Linux -> listOf("linux")
        }
        val archKeywords = when (platform.arch) {
            KromiumArchitecture.X64 -> listOf("x64", "x86_64")
            KromiumArchitecture.Arm64 -> listOf("aarch64", "arm64")
        }

        // 1. Scan release body markdown links for direct jcef package URLs
        val urlRegex = "https?://[-a-zA-Z0-9+&@#/%?=~_|!:.;]*[-a-zA-Z0-9+&@#/%=~_|]".toRegex()
        val allUrls = urlRegex.findAll(release.body).map { it.value }.distinct().toList()

        val matchedUrls = allUrls.filter { url ->
            isCandidateJcefArtifact(url, osKeywords, archKeywords)
        }

        if (matchedUrls.isNotEmpty()) {
            val bestUrl = matchedUrls.sortedWith(
                compareBy<String> { if (it.contains("sdk", ignoreCase = true)) 1 else 0 }
                    .thenBy { if (it.endsWith(".tar.gz", ignoreCase = true)) 0 else 1 }
            ).first()
            KromiumLogger.d(TAG, "Resolved package URL: $bestUrl")

            val checksumUrl = allUrls.firstOrNull { it.equals("$bestUrl.checksum", ignoreCase = true) }
            return ResolvedPackage(bestUrl, checksumUrl)
        }

        // 2. Fallback to release assets
        val matchedAssets = release.assets.filter { asset ->
            isCandidateJcefArtifact(asset.name, osKeywords, archKeywords)
        }

        if (matchedAssets.isNotEmpty()) {
            val matchedAsset = matchedAssets.sortedWith(
                compareBy<JcefGitHubRelease.Asset> { if (it.name.contains("sdk", ignoreCase = true)) 1 else 0 }
                    .thenBy { if (it.name.endsWith(".tar.gz", ignoreCase = true)) 0 else 1 }
            ).first()

            if (matchedAsset.downloadUrl.isNotBlank()) {
                KromiumLogger.d(TAG, "Resolved package URL from assets: ${matchedAsset.downloadUrl}")
                val checksumAsset = release.assets.firstOrNull {
                    it.name.equals("${matchedAsset.name}.checksum", ignoreCase = true)
                }
                return ResolvedPackage(matchedAsset.downloadUrl, checksumAsset?.downloadUrl)
            }
        }

        throw KromiumException.NoBundleAvailable("${platform.os} ${platform.arch}", github.releaseTag)
    }

    private fun isCandidateJcefArtifact(
        urlOrName: String,
        osKeywords: List<String>,
        archKeywords: List<String>
    ): Boolean {
        if (urlOrName.isBlank()) return false
        val lower = urlOrName.lowercase()
        if (!lower.contains("jcef")) return false
        if (!(lower.endsWith(".tar.gz") || lower.endsWith(".zip"))) return false
        if (lower.endsWith(".checksum")) return false
        if (lower.contains("_diz") || lower.contains("_pdb") || lower.contains("fastdebug") || lower.contains("musl")) {
            return false
        }
        return osKeywords.any { lower.contains(it) } && archKeywords.any { lower.contains(it) }
    }

    /**
     * Downloads a file from [downloadUrl] to [targetFile] with progress reporting.
     *
     * Uses a 256KB buffer for optimal I/O throughput on large bundles.
     *
     * @throws KromiumException.DownloadFailed on HTTP errors or I/O failures
     * @throws KromiumException.ChecksumMismatch if verification fails
     */
    suspend fun downloadToFile(
        resolvedPackage: ResolvedPackage,
        targetFile: File,
        onProgress: (KromiumDownloadProgress) -> Unit
    ) {
        val downloadUrl = resolvedPackage.bundleUrl
        try {
            val response = client.prepareGet(downloadUrl) {
                header(HttpHeaders.UserAgent, USER_AGENT)
                onDownload { bytesSentTotal, contentLength ->
                    val fraction = if (contentLength != null && contentLength > 0) {
                        (bytesSentTotal.toFloat() / contentLength.toFloat()).coerceIn(0.0f, 1.0f)
                    } else {
                        0.0f
                    }
                    onProgress(KromiumDownloadProgress(bytesSentTotal, contentLength, fraction))
                }
            }.execute { httpResponse ->
                if (!httpResponse.status.isSuccess()) {
                    throw KromiumException.DownloadFailed(
                        downloadUrl,
                        RuntimeException("HTTP ${httpResponse.status.value}")
                    )
                }

                val channel: ByteReadChannel = httpResponse.bodyAsChannel()
                val buffer = ByteArray(256 * 1024) // 256KB buffer for large bundles
                FileOutputStream(targetFile).use { output ->
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read > 0) {
                            output.write(buffer, 0, read)
                        }
                    }
                }
                httpResponse.status.isSuccess()
            }

            if (!response) {
                throw KromiumException.DownloadFailed(downloadUrl)
            }

            // Verify checksum if provided
            if (resolvedPackage.checksumUrl != null) {
                verifyChecksum(resolvedPackage.checksumUrl, targetFile)
            } else {
                KromiumLogger.w(TAG, "No checksum URL available for $downloadUrl — skipping verification.")
            }
        } catch (e: KromiumException) {
            throw e
        } catch (e: Throwable) {
            throw KromiumException.DownloadFailed(downloadUrl, e)
        }
    }

    private suspend fun verifyChecksum(checksumUrl: String, file: File) {
        KromiumLogger.d(TAG, "Fetching checksum from: $checksumUrl")
        val checksumContent = try {
            client.get(checksumUrl) {
                header(HttpHeaders.UserAgent, USER_AGENT)
            }.bodyAsText()
        } catch (e: Exception) {
            KromiumLogger.w(TAG, "Failed to download checksum file, skipping verification", e)
            return
        }

        // The checksum file typically format is: `<hash>  <filename>` or just `<hash>`
        val expectedHash = checksumContent.trim().substringBefore(" ").substringBefore("\t")
        if (expectedHash.isBlank()) {
            KromiumLogger.w(TAG, "Checksum file was empty or malformed, skipping verification.")
            return
        }

        val algorithm = when (expectedHash.length) {
            128 -> "SHA-512"
            64 -> "SHA-256"
            40 -> "SHA-1"
            32 -> "MD5"
            else -> "SHA-256"
        }

        KromiumLogger.d(TAG, "Computing $algorithm for downloaded archive...")
        val actualHash = computeDigest(file, algorithm)

        if (!expectedHash.equals(actualHash, ignoreCase = true)) {
            file.delete()
            throw KromiumException.ChecksumMismatch(expectedHash, actualHash)
        }
        KromiumLogger.i(TAG, "Checksum verified successfully ($algorithm): $actualHash")
    }

    private fun computeDigest(file: File, algorithm: String): String {
        val digest = java.security.MessageDigest.getInstance(algorithm)
        file.inputStream().use { fis ->
            val buffer = ByteArray(256 * 1024)
            var bytesRead: Int
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Closes the underlying HTTP client to release connection pool threads.
     * Call this after download operations are complete.
     */
    fun close() {
        try {
            client.close()
        } catch (e: Throwable) {
            KromiumLogger.w(TAG, "Error closing HTTP client", e)
        }
    }

    companion object {
        private const val GITHUB_API_VERSION = "2022-11-28"
        private const val USER_AGENT = "Kromium/${JcefVersionConstants.JCEF_VERSION} (https://github.com/daviante-org/kromium)"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            followRedirects = true
            install(ContentNegotiation) {
                json(json)
                json(json, ContentType("application", "vnd.github+json"))
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 300_000 // 5 minutes
                connectTimeoutMillis = 30_000
                socketTimeoutMillis = 60_000
            }
        }
    }
}
