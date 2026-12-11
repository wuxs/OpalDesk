package io.github.lengsukq.opaldesk.plugins

import org.junit.Assert.*
import org.junit.Test

class OfficialPluginVersionTest {
    @Test fun semanticVersionAndComparison() {
        assertEquals("1.0.0", OfficialPluginVersion.name(1000000))
        assertEquals("1.10.2", OfficialPluginVersion.name(1010002))
        assertTrue(OfficialPluginVersion.hasUpdate(1009009, 1010000))
        assertFalse(OfficialPluginVersion.hasUpdate(1010000, 1010000))
        assertFalse(OfficialPluginVersion.hasUpdate(1010000, 1009009))
        assertFalse(OfficialPluginVersion.hasUpdate(1010000, -1))
        assertFalse(OfficialPluginVersion.hasUpdate(1010000, 0))
        assertFalse(OfficialPluginVersion.hasUpdate(0, 1010000))
    }
}
