package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.net.BulkTransferGate
import org.junit.Assert.*
import org.junit.Test

class BulkTransferGateTest {
    @Test fun limitsPeersAndPreservesReplacementLease() {
        val gate = BulkTransferGate()
        val a = requireNotNull(gate.acquire("A"))
        val b = requireNotNull(gate.acquire("B"))
        assertNull(gate.acquire("a"))
        assertNull(gate.acquire("C"))
        a.close()
        val next = requireNotNull(gate.acquire("a"))
        a.close()
        assertNull(gate.acquire("A"))
        next.close()
        val c = requireNotNull(gate.acquire("C"))
        b.close(); c.close()
        requireNotNull(gate.acquire("A")).close()
    }
}
