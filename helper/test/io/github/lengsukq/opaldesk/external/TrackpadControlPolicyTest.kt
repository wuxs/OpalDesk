package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test

class TrackpadControlPolicyTest {
    @Test fun aggregateOwnershipDoesNotReleaseAnotherButton() {
        val owners = TrackpadButtonOwners()
        assertEquals(true, owners.set(PrimaryOwner.BUTTON, true))
        assertNull(owners.set(PrimaryOwner.SURFACE, true))
        assertNull(owners.set(PrimaryOwner.BUTTON, false))
        assertTrue(owners.pressed)
        assertEquals(false, owners.set(PrimaryOwner.SURFACE, false))
    }
    @Test fun resetClearsAllOwnersAndIsIdempotent() {
        val owners = TrackpadButtonOwners()
        owners.set(PrimaryOwner.LOCK, true)
        owners.set(PrimaryOwner.SURFACE, true)
        assertTrue(owners.clear())
        assertFalse(owners.clear())
        assertFalse(owners.pressed)
        assertFalse(owners.holds(PrimaryOwner.LOCK))
    }
    @Test fun physicalMouseAndFingerReleaseIndependently() {
        val owners = TrackpadButtonOwners()
        assertEquals(true, owners.set(PrimaryOwner.PHYSICAL_MOUSE, true))
        assertNull(owners.set(PrimaryOwner.SURFACE, true))
        assertNull(owners.set(PrimaryOwner.PHYSICAL_MOUSE, false))
        assertTrue(owners.holds(PrimaryOwner.SURFACE))
        assertEquals(false, owners.set(PrimaryOwner.SURFACE, false))
    }
    @Test fun defaultsPreservePreviousInputSemantics() {
        val prefs = TrackpadControlPreferences()
        assertFalse(prefs.touchSwipe)
        assertFalse(prefs.trackpadRightClick)
        assertTrue(prefs.airRightClick)
        assertFalse(prefs.edgeWheel)
        assertFalse(prefs.holdDrag)
        assertTrue(prefs.airHaptic)
    }
}
