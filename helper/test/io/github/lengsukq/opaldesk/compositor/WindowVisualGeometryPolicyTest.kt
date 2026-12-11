package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class WindowVisualGeometryPolicyTest {
    @Test fun higherLayerOccludesEvenWhenNotFocused() {
        assertTrue(WindowVisualGeometryPolicy.isHigher(4, true, 5, false))
        assertFalse(WindowVisualGeometryPolicy.isHigher(5, false, 4, true))
    }

    @Test fun focusBreaksTiedLayerOrder() {
        assertTrue(WindowVisualGeometryPolicy.isHigher(5, false, 5, true))
        assertFalse(WindowVisualGeometryPolicy.isHigher(5, true, 5, false))
        assertFalse(WindowVisualGeometryPolicy.isHigher(5, true, 5, true))
        assertFalse(WindowVisualGeometryPolicy.isHigher(5, false, 5, false))
    }
}
