package io.github.lengsukq.opaldesk.widgets

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class WidgetActionRouterTest {
    private val window = CompositorWindow(
        windowId = 7, pkg = "example.widget", activityClass = "", title = "Widget",
        state = BridgeProtocol.WinState.LIVE, presentation = BridgeProtocol.Presentation.FLOATING,
        frame = WindowRect(0, 0, 800, 600), contentWidth = 800, contentHeight = 600, contentDpi = 240,
        displayId = 12, taskId = 51, zOrder = 1, focused = true,
        snapshotVersion = 0, hasSnapshot = false, userId = 0, taskVerified = true, displayUniqueId = "display-a",
    )

    @Test fun onlyVerifiedLiveSameUserWindowIsEligible() {
        assertTrue(WidgetActionRouter.eligible(window, window.pkg, 0))
        assertFalse(WidgetActionRouter.eligible(window, "example.other", 0))
        assertFalse(WidgetActionRouter.eligible(window, window.pkg, 10))
        assertFalse(WidgetActionRouter.eligible(window.copy(taskVerified = false), window.pkg, 0))
        assertFalse(WidgetActionRouter.eligible(window.copy(taskId = -1), window.pkg, 0))
        assertFalse(WidgetActionRouter.eligible(window.copy(displayId = 0), window.pkg, 0))
        assertFalse(WidgetActionRouter.eligible(window.copy(state = BridgeProtocol.WinState.HIBERNATED), window.pkg, 0))
    }

    @Test fun refusesRecycledWindowTaskAndDisplayBeforeDispatch() {
        assertTrue(WidgetActionRouter.sameWindow(window.copy(focused = false), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(windowId = 8), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(displayId = 13), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(displayUniqueId = "display-b"), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(taskId = 52), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(userId = 10), window))
        assertFalse(WidgetActionRouter.sameWindow(window.copy(pkg = "example.other"), window))
    }

    @Test fun reservedColdWindowAcceptsOriginalActionWithoutPriorTask() {
        val pending = window.copy(taskId = -1, taskVerified = false, widgetActionPending = true)
        assertTrue(WidgetActionRouter.eligible(pending, window.pkg, 0))
        assertTrue(WidgetActionRouter.sameWindow(pending, pending))
        assertFalse(WidgetActionRouter.sameWindow(pending.copy(widgetActionPending = false), pending))
        assertFalse(WidgetActionRouter.sameWindow(pending.copy(displayUniqueId = "recycled"), pending))
        assertFalse(WidgetActionRouter.sameWindow(pending.copy(displayUniqueId = ""), pending))
        assertFalse(WidgetActionRouter.sameWindow(pending.copy(userId = 10), pending))
    }
}
