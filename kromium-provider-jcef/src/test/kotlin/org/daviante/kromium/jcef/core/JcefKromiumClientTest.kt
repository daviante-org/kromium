package org.daviante.kromium.jcef.core

import io.mockk.mockk
import io.mockk.verify
import org.cef.CefClient
import org.cef.browser.CefBrowserOsr
import org.daviante.kromium.api.config.KromiumClientConfig
import org.daviante.kromium.api.error.KromiumException
import org.daviante.kromium.api.ui.KromiumUiFramework
import org.daviante.kromium.jcef.osr.JcefOsrComponent
import org.daviante.kromium.jcef.osr.JcefOsrComponentFactory
import org.daviante.kromium.jcef.osr.JcefOsrPanelFactory
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class JcefKromiumClientTest {

    @Test
    fun testCreateBrowserThrowsFrameworkRequiredWhenNoFrameworkSpecified() {
        val engine = mockk<JcefKromiumEngine>(relaxed = true)
        val cefClient = mockk<CefClient>(relaxed = true)
        val client = JcefKromiumClient(engine, cefClient, isHeadless = false, config = KromiumClientConfig.default())

        assertFailsWith<KromiumException.FrameworkRequired> {
            client.createBrowser("https://example.com")
        }
    }

    @Test
    fun testFocusHandlerAttachedOnlyForAwtBackedFrameworks() {
        val dummyComponent = object : JcefOsrComponent {
            override fun onPaint(buffer: java.nio.ByteBuffer?, width: Int, height: Int, isPopup: Boolean) {}
            override fun setPopupBounds(rect: java.awt.Rectangle?) {}
            override fun setPopupVisible(visible: Boolean) {}
            override fun getUiObject(): Any = javax.swing.JPanel()
        }
        val frameworks = listOf(
            KromiumUiFramework.SWING,
            KromiumUiFramework.AWT,
            KromiumUiFramework.COMPOSE,
            KromiumUiFramework.SWT,
            KromiumUiFramework.JAVAFX
        )
        val dummyFactory = object : JcefOsrComponentFactory {
            override fun supports(framework: KromiumUiFramework): Boolean = framework in frameworks
            override fun createComponent(browser: CefBrowserOsr?, config: KromiumClientConfig?): JcefOsrComponent = dummyComponent
        }

        frameworks.forEach { JcefOsrPanelFactory.register(it, dummyFactory) }
        try {
            val engine = mockk<JcefKromiumEngine>(relaxed = true)

            // Client initialized with AWT-backed framework attaches focus handler in init
            for (awtFramework in listOf(KromiumUiFramework.SWING, KromiumUiFramework.AWT, KromiumUiFramework.COMPOSE)) {
                val awtCefClient = mockk<CefClient>(relaxed = true)
                JcefKromiumClient(
                    engine,
                    awtCefClient,
                    isHeadless = false,
                    config = KromiumClientConfig.builder().framework(awtFramework).build()
                )
                verify(exactly = 1) { awtCefClient.addFocusHandler(any()) }
            }

            // Client initialized without framework transitions dynamically across non-AWT and AWT browsers
            val cefClient = mockk<CefClient>(relaxed = true)
            val client = JcefKromiumClient(engine, cefClient, isHeadless = false, config = KromiumClientConfig.default())
            verify(exactly = 0) { cefClient.addFocusHandler(any()) }

            // Non-AWT SWT browser -> still 0 focus handlers attached
            assertNotNull(client.createBrowser("https://example.com", KromiumClientConfig.builder().framework(KromiumUiFramework.SWT).build()))
            verify(exactly = 0) { cefClient.addFocusHandler(any()) }

            // AWT-backed SWING browser -> attaches focus handler; second AWT browser does not re-attach
            assertNotNull(client.createBrowser("https://example.com", KromiumClientConfig.builder().framework(KromiumUiFramework.SWING).build()))
            assertNotNull(client.createBrowser("https://example.com", KromiumClientConfig.builder().framework(KromiumUiFramework.AWT).build()))
            assertNotNull(client.createBrowser("https://example.com", KromiumClientConfig.builder().framework(KromiumUiFramework.COMPOSE).build()))
            verify(exactly = 1) { cefClient.addFocusHandler(any()) }

            // Switching to non-AWT JAVAFX browser -> detaches focus handler
            assertNotNull(client.createBrowser("https://example.com", KromiumClientConfig.builder().framework(KromiumUiFramework.JAVAFX).build()))
            verify(exactly = 1) { cefClient.removeFocusHandler() }
        } finally {
            frameworks.forEach { JcefOsrPanelFactory.unregister(it) }
        }
    }
}
