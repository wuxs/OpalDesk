package io.github.lengsukq.opaldesk.widgets

import org.junit.Assert.*
import org.junit.Test

class DesktopShortcutHeightTest {
    @Test fun shortViewportPreservesIconAndCaptionSpace() {
        assertEquals(84f, DesktopWidgetGridMath.landscapeCellHeight(420f,84f,true), .001f)
        assertTrue(7 * DesktopWidgetGridMath.landscapeCellHeight(420f,84f,true) > 420f)
    }
    @Test fun normalViewportAndWidgetOnlyGridKeepExistingGeometry() {
        assertEquals(100f, DesktopWidgetGridMath.landscapeCellHeight(700f,84f,true), .001f)
        assertEquals(60f, DesktopWidgetGridMath.landscapeCellHeight(420f,84f,false), .001f)
    }
}
