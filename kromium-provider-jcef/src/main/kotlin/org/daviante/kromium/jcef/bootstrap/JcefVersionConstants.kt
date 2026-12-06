package org.daviante.kromium.jcef.bootstrap

/**
 * Constants representing the specific JCEF and JetBrains Runtime (JBR) build versions
 * this provider is compiled against.
 */
internal object JcefVersionConstants {
    const val JCEF_VERSION = "150.0.14"
    const val CEF_VERSION = "150.0.14+g7c1aa68+chromium-150.0.7871.129"
    const val CHROMIUM_VERSION = "150.0.7871.129"
    const val BUILD_METADATA = "api-1.21-263-b21"

    const val JETBRAINS_JBR_CDN_BASE = "https://cache-redirector.jetbrains.com/intellij-jbr"
    @Suppress("kotlin:S1313") // JetBrains Runtime version string, not an IPv4 address
    const val JBR_VERSION = "25.0.5.1" // NOSONAR
    const val JBR_BUILD = "b635.117"
}
