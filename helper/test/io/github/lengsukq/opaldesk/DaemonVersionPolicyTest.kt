package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.assertEquals
import org.junit.Test

class DaemonVersionPolicyTest {
    private val bundled = "a".repeat(64)
    private val previous = "b".repeat(64)
    private val protocol = BridgeProtocol.PROTOCOL_VERSION

    @Test fun sameProtocolDifferentJarRequiresRestart() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol, bundled, previous))
        assertEquals(DaemonVersionState.MATCH, DaemonVersionPolicy.evaluate(true, protocol, bundled, bundled))
    }
    @Test fun oldDaemonWithoutFingerprintRequiresRestart() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol, bundled, null))
    }
    @Test fun failedHashAndDisconnectedAreNotFalseMismatch() {
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(false, protocol, bundled, previous))
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(true, protocol, "", previous))
        assertEquals(DaemonVersionState.UNKNOWN, DaemonVersionPolicy.evaluate(true, protocol, bundled, ""))
    }
    @Test fun protocolMismatchIsDetectedEvenWithoutHash() {
        assertEquals(DaemonVersionState.RESTART_REQUIRED, DaemonVersionPolicy.evaluate(true, protocol + 1, "", null))
    }
}
