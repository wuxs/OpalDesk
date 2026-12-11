package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamSessionGateTest {
    @Test public void disabledByDefaultAndSingleLease() {
        GameStreamSessionGate gate = new GameStreamSessionGate();
        assertEquals(GameStreamSessionGate.State.DISABLED, gate.state());
        assertEquals(0L, gate.begin());
        gate.setEnabled(true);
        long lease = gate.begin();
        assertTrue(lease > 0);
        assertEquals(0L, gate.begin());
        assertFalse(gate.acceptsInput(lease, 4));
        assertFalse(gate.attachDisplay(lease, 0));
        assertTrue(gate.attachDisplay(lease, 4));
        assertTrue(gate.acceptsInput(lease, 4));
        assertFalse(gate.acceptsInput(lease, 0));
        assertFalse(gate.acceptsInput(lease, 5));
    }

    @Test public void disableRevokesInputAndWaitsForCleanup() {
        GameStreamSessionGate gate = new GameStreamSessionGate();
        gate.setEnabled(true);
        long lease = gate.begin();
        assertTrue(gate.attachDisplay(lease, 4));
        gate.setEnabled(false);
        assertFalse(gate.acceptsInput(lease, 4));
        gate.setEnabled(true);
        assertEquals(0L, gate.begin());
        assertTrue(gate.finishDrain(lease));
        assertEquals(GameStreamSessionGate.State.IDLE, gate.state());
    }

    @Test public void staleCallbacksCannotAffectReplacement() {
        GameStreamSessionGate gate = new GameStreamSessionGate();
        gate.setEnabled(true);
        long first = gate.begin();
        assertTrue(gate.beginDrain(first));
        assertTrue(gate.finishDrain(first));
        long second = gate.begin();
        assertNotEquals(first, second);
        assertFalse(gate.attachDisplay(first, 4));
        assertFalse(gate.beginDrain(first));
        assertFalse(gate.finishDrain(first));
        assertTrue(gate.attachDisplay(second, 4));
        assertFalse(gate.acceptsInput(first, 4));
        assertTrue(gate.acceptsInput(second, 4));
    }

    @Test public void disabledDuringStartupCannotAttachLateDisplay() {
        GameStreamSessionGate gate = new GameStreamSessionGate();
        gate.setEnabled(true);
        long lease = gate.begin();
        gate.setEnabled(false);
        assertFalse(gate.attachDisplay(lease, 4));
        assertTrue(gate.finishDrain(lease));
        assertEquals(GameStreamSessionGate.State.DISABLED, gate.state());
    }
}
