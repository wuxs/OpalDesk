package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.net.CastTargetGate
import org.junit.Assert.*
import org.junit.Test

class CastTargetGateTest {
    @Test fun automaticReceiverCannotStartUntilLastMediaLeaseReleases() {
        val gate = CastTargetGate()
        val owner = Any()
        assertFalse(gate.hasActiveMedia())
        assertTrue(gate.acquire(owner, "host:19878"))
        assertTrue(gate.hasActiveMedia())
        gate.release(Any())
        assertTrue(gate.hasActiveMedia())
        gate.release(owner)
        assertFalse(gate.hasActiveMedia())
    }
    @Test fun sameDeviceCanOwnMultipleWindowsButOtherDeviceWaitsForLastLease() {
        val gate = CastTargetGate()
        val desktop = Any()
        val window = Any()
        val other = Any()
        assertTrue(gate.acquire(desktop, "a:19878"))
        assertTrue(gate.acquire(window, "a:19878"))
        assertFalse(gate.acquire(other, "b:19878"))
        gate.release(desktop)
        assertFalse(gate.acquire(other, "b:19878"))
        gate.release(window)
        assertTrue(gate.acquire(other, "b:19878"))
        gate.release(desktop)
        assertFalse(gate.acquire(window, "a:19878"))
    }

    @Test fun normalizesEndpointWithoutConflatingPorts() {
        assertEquals("fe80::1:19878", CastTargetGate.endpoint("[FE80::1]", 19878))
        assertNotEquals(CastTargetGate.endpoint("host", 19878), CastTargetGate.endpoint("host", 19879))
    }
}
