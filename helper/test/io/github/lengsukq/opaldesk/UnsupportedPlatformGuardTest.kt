package io.github.lengsukq.opaldesk

import org.junit.Assert.*
import org.junit.Test

class UnsupportedPlatformGuardTest {
    @Test fun existingMinimumSdkIsNotLowered() {
        assertFalse(UnsupportedPlatformGuard.isSupported(29))
        assertTrue(UnsupportedPlatformGuard.isSupported(30))
        assertTrue(UnsupportedPlatformGuard.isSupported(37))
    }
}
