package io.github.lengsukq.opaldesk.input

import org.junit.Assert.*
import org.junit.Test

class KeySequenceOwnersTest {
    @Test fun independentDevicesAndScanCodes() {
        val owners = KeySequenceOwners<String>()
        val first = KeySequenceId(1, 30, 4)
        val second = KeySequenceId(2, 30, 4)
        val third = KeySequenceId(1, 30, 5)
        owners.remember(first, "window")
        owners.remember(second, "shortcut")
        assertNull(owners.owner(third))
        assertEquals("window", owners.finish(first))
        assertEquals("shortcut", owners.owner(second))
        owners.clear()
        assertNull(owners.finish(second))
    }
}
