package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

/**
 * Protocol-neutral, fail-closed lifecycle for a single GameStream desktop lease.
 * No sockets, encoders or Android resources are allocated by this class.
 * A future shared stream arbiter must acquire the OpalCast exclusion lease atomically
 * before calling begin; the gate itself does not arbitrate existing OpalCast sessions.
 */
public final class GameStreamSessionGate {
    public enum State { DISABLED, IDLE, STARTING, STREAMING, DRAINING }

    private State state = State.DISABLED;
    private boolean enabled;
    private long generation;
    private long activeLease;
    private int displayId = -1;

    public synchronized State state() { return state; }

    /** Disabling revokes input immediately; resources must be drained before reuse. */
    public synchronized void setEnabled(boolean value) {
        enabled = value;
        if (state == State.IDLE || state == State.DISABLED) {
            state = value ? State.IDLE : State.DISABLED;
        } else if (!value) {
            state = State.DRAINING;
        }
    }

    /** Returns zero if unavailable. Authentication and shared ownership precede this call. */
    public synchronized long begin() {
        if (state != State.IDLE || !enabled) return 0;
        if (generation == Long.MAX_VALUE) return 0;
        activeLease = ++generation;
        state = State.STARTING;
        return activeLease;
    }

    /** Only an owned, non-primary display may become the streaming target. */
    public synchronized boolean attachDisplay(long lease, int ownedDisplayId) {
        if (!matches(lease) || state != State.STARTING || ownedDisplayId <= 0) return false;
        displayId = ownedDisplayId;
        state = State.STREAMING;
        return true;
    }

    public synchronized boolean acceptsInput(long lease, int targetDisplayId) {
        return enabled && state == State.STREAMING && matches(lease)
                && targetDisplayId > 0 && targetDisplayId == displayId;
    }

    public synchronized boolean beginDrain(long lease) {
        if (!matches(lease)) return false;
        state = State.DRAINING;
        return true;
    }

    /** Call only after input release, media shutdown and display resource cleanup. */
    public synchronized boolean finishDrain(long lease) {
        if (!matches(lease) || state != State.DRAINING) return false;
        activeLease = 0;
        displayId = -1;
        state = enabled ? State.IDLE : State.DISABLED;
        return true;
    }

    private boolean matches(long lease) { return lease != 0 && lease == activeLease; }
}
