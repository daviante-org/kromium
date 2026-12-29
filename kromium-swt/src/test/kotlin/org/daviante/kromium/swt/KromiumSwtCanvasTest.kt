package org.daviante.kromium.swt

import org.daviante.kromium.api.ui.KromiumUiFramework
import org.daviante.kromium.jcef.osr.JcefOsrComponent
import org.daviante.kromium.jcef.osr.JcefOsrPanelFactory
import org.eclipse.swt.graphics.ImageData
import org.eclipse.swt.graphics.PaletteData
import java.awt.Rectangle
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KromiumSwtCanvasTest {

    @Test
    fun testPaletteDataColorMapping() {
        val palette = PaletteData(0x0000FF00, 0x00FF0000, 0xFF000000.toInt())
        // BGRA bytes for pure Red: Blue=0, Green=0, Red=255, Alpha=255
        val redPixelBytes = byteArrayOf(0, 0, 255.toByte(), 255.toByte())
        val imgData = ImageData(1, 1, 32, palette, 4, redPixelBytes)
        val pixel = imgData.getPixel(0, 0)

        val red = (pixel and palette.redMask) ushr 8
        val green = (pixel and palette.greenMask) ushr 16
        val blue = (pixel and palette.blueMask) ushr 24

        assertEquals(255, red)
        assertEquals(0, green)
        assertEquals(0, blue)
    }

    @Test
    fun testPaletteDataBlueMapping() {
        val palette = PaletteData(0x0000FF00, 0x00FF0000, 0xFF000000.toInt())
        // BGRA bytes for pure Blue: Blue=255, Green=0, Red=0, Alpha=255
        val bluePixelBytes = byteArrayOf(255.toByte(), 0, 0, 255.toByte())
        val imgData = ImageData(1, 1, 32, palette, 4, bluePixelBytes)
        val pixel = imgData.getPixel(0, 0)

        val red = (pixel and palette.redMask) ushr 8
        val green = (pixel and palette.greenMask) ushr 16
        val blue = (pixel and palette.blueMask) ushr 24

        assertEquals(0, red)
        assertEquals(0, green)
        assertEquals(255, blue)
    }

    @Test
    fun testOsrComponentInterface() {
        val isOsr = JcefOsrComponent::class.java.isAssignableFrom(KromiumSwtCanvas::class.java)
        assertTrue(isOsr)
    }

    @Test
    fun testSwtCanvasRegistrationAndFactory() {
        KromiumSwtCanvas.registerFactory()
        assertTrue(JcefOsrPanelFactory.hasFactory(KromiumUiFramework.SWT))
    }

    @Test
    fun testSwtOsrBuffer() {
        val buffer = SwtOsrBuffer()
        val byteBuf = ByteBuffer.allocateDirect(16)
        buffer.onPaint(byteBuf, 2, 2, false)
        assertEquals(byteBuf, buffer.lastBuffer)
        assertEquals(2, buffer.lastWidth)
        assertEquals(2, buffer.lastHeight)
        assertEquals(false, buffer.isLastPopup)

        val rect = Rectangle(5, 10, 20, 30)
        buffer.setPopupBounds(rect)
        assertEquals(rect, buffer.popupBounds)
        buffer.setPopupVisible(true)
        assertEquals(true, buffer.isPopupVisible)

        assertEquals(null, buffer.lastCursorType)
        buffer.onCursorChange(java.awt.Cursor.HAND_CURSOR)
        assertEquals(java.awt.Cursor.HAND_CURSOR, buffer.lastCursorType)
    }

    @Test
    fun testToSwtCursorMapping() {
        assertEquals(org.eclipse.swt.SWT.CURSOR_ARROW, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.DEFAULT_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_CROSS, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.CROSSHAIR_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_IBEAM, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.TEXT_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_WAIT, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.WAIT_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENESW, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.SW_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENESW, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.NE_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENWSE, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.SE_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENWSE, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.NW_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENS, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.N_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZENS, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.S_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZEWE, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.W_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZEWE, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.E_RESIZE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_HAND, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.HAND_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_SIZEALL, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.MOVE_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_ARROW, KromiumSwtCanvas.toSwtCursor(java.awt.Cursor.CUSTOM_CURSOR))
        assertEquals(org.eclipse.swt.SWT.CURSOR_ARROW, KromiumSwtCanvas.toSwtCursor(30))
        assertEquals(org.eclipse.swt.SWT.CURSOR_ARROW, KromiumSwtCanvas.toSwtCursor(999))
    }

    @Test
    fun testCefCursorToAwtMapping() {
        val textCursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR)
        val defaultCursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.DEFAULT_CURSOR)
        val handCursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        val waitCursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR)
        val moveCursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR)

        assertEquals(defaultCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(java.awt.Cursor.DEFAULT_CURSOR))
        assertEquals(handCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(java.awt.Cursor.HAND_CURSOR))
        assertEquals(textCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(java.awt.Cursor.TEXT_CURSOR))
        assertEquals(waitCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(java.awt.Cursor.WAIT_CURSOR))
        assertEquals(moveCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(java.awt.Cursor.MOVE_CURSOR))
        assertEquals(defaultCursor, org.cef.browser.CefBrowserOsr.mapCefCursorToAwt(30))
    }

    @Test
    fun testSwtCanvasCursorAndEventsWhenDisplayAvailable() {
        val display = try {
            org.eclipse.swt.widgets.Display.getDefault()
        } catch (_: Throwable) {
            return
        }
        val shell = org.eclipse.swt.widgets.Shell(display)
        try {
            shell.setSize(200, 200)
            val canvas = KromiumSwtCanvas(shell)
            canvas.setSize(100, 100)
            shell.open()
            canvas.setFocus()

            val buffer = SwtOsrBuffer()
            buffer.onCursorChange(java.awt.Cursor.TEXT_CURSOR)
            val mockOsr = io.mockk.mockk<org.cef.browser.CefBrowserOsr>(relaxed = true)
            io.mockk.every { mockOsr.osrComponent } returns buffer

            canvas.attachCefOsr(mockOsr)
            while (display.readAndDispatch()) { /* drain asyncExec */ }
            assertEquals(display.getSystemCursor(org.eclipse.swt.SWT.CURSOR_IBEAM), canvas.cursor)

            canvas.onCursorChange(java.awt.Cursor.HAND_CURSOR)
            canvas.onCursorChange(java.awt.Cursor.HAND_CURSOR)
            while (display.readAndDispatch()) { /* drain asyncExec */ }
            assertEquals(display.getSystemCursor(org.eclipse.swt.SWT.CURSOR_HAND), canvas.cursor)

            // Reset widget cursor so MouseEnter restores lastCursorType
            canvas.cursor = display.getSystemCursor(org.eclipse.swt.SWT.CURSOR_ARROW)

            val mockBrowser = io.mockk.mockk<org.daviante.kromium.api.core.KromiumBrowser>(relaxed = true)
            io.mockk.every { mockBrowser.view.surface.unwrap(org.cef.browser.CefBrowser::class) } returns mockOsr
            canvas.attach(mockBrowser)
            while (display.readAndDispatch()) { /* drain asyncExec */ }

            for (eventType in listOf(
                org.eclipse.swt.SWT.MouseEnter,
                org.eclipse.swt.SWT.MouseMove,
                org.eclipse.swt.SWT.MouseDown,
                org.eclipse.swt.SWT.MouseUp,
                org.eclipse.swt.SWT.MouseDoubleClick,
                org.eclipse.swt.SWT.MouseExit
            )) {
                val evt = org.eclipse.swt.widgets.Event().apply {
                    widget = canvas
                    type = eventType
                    x = 10
                    y = 10
                    button = 1
                    count = 1
                }
                canvas.notifyListeners(eventType, evt)
            }
        } finally {
            if (!shell.isDisposed) {
                shell.dispose()
            }
        }
    }
}

