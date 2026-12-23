package dev.aegis.remote.desktop

import java.awt.Point
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopTrayTest {
    private val screen = Rectangle(0, 0, 1920, 1040)

    @Test
    fun menuOpensAboveAndLeftOfABottomRightTrayIcon() {
        val position = trayMenuPosition(Point(1880, 1030), widthDp = 288, heightDp = 500, screen = screen)
        assertEquals(Point(1880 - 288, 1030 - 500), position)
    }

    @Test
    fun menuOpensBelowAndRightOfATopLeftPanelIcon() {
        val position = trayMenuPosition(Point(40, 10), widthDp = 288, heightDp = 500, screen = screen)
        assertEquals(Point(40, 10), position)
    }

    @Test
    fun menuIsClampedInsideTheUsableScreenArea() {
        val position = trayMenuPosition(Point(2500, 3000), widthDp = 288, heightDp = 500, screen = screen)
        assertEquals(Point(1920 - 288, 1040 - 500), position)
    }

    @Test
    fun menuHeightFollowsEntryHeights() {
        val entries =
            listOf(
                TrayMenuEntry.Header("Aegis", "ready", ready = true),
                TrayMenuEntry.Divider,
                TrayMenuEntry.Action("Exit", onClick = {}),
            )
        assertEquals(66 + 13 + 38 + 16, trayMenuHeightDp(entries))
    }

    @Test
    fun menuGrowsUpFromTheTrayWhenAnActionAppears() {
        val anchor = Point(1900, 1030)
        val entries = listOf(TrayMenuEntry.Toggle("Input", checked = true, onToggle = {}))
        val expanded = entries + TrayMenuEntry.Action("Copy", onClick = {})
        val before = trayMenuBounds(anchor, trayMenuHeightDp(entries), 150, screen)
        val after = trayMenuBounds(anchor, trayMenuHeightDp(expanded), 150, screen)

        assertEquals(57, before.y - after.y)
        assertEquals(anchor.y, after.y + after.height)
        assertEquals(TRAY_MENU_WIDTH_DP * 3 / 2, after.width)
        assertEquals(anchor.x, after.x + after.width)
    }

    @Test
    fun zoomedMenuFitsASmallSecondaryDisplayWithNegativeOrigin() {
        val secondary = Rectangle(-800, -400, 800, 360)
        val bounds = trayMenuBounds(Point(-25, -18), contentHeightDp = 480, zoomPercent = 200, screen = secondary)
        assertEquals(Rectangle(-25 - TRAY_MENU_WIDTH_DP * 2, -400, TRAY_MENU_WIDTH_DP * 2, 360), bounds)
    }

    @Test
    fun menuNeverExtendsBeyondANarrowWorkArea() {
        val secondary = Rectangle(1920, 50, 400, 550)
        assertEquals(secondary, trayMenuBounds(Point(2100, 40), contentHeightDp = 320, zoomPercent = 200, screen = secondary))
    }
}
