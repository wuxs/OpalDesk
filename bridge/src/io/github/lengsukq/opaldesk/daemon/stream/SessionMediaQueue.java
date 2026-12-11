package io.github.lengsukq.opaldesk.daemon.stream;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;

/** FIFO within one session, independent across sessions. No encoder work under the queue lock. */
final class SessionMediaQueue {
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private boolean draining;
    private boolean closed;

    void submit(Executor executor, Runnable command) {
        synchronized (this) {
            if (closed) return;
            pending.addLast(command);
            if (draining) return;
            draining = true;
        }
        try {
            executor.execute(this::drain);
        } catch (RuntimeException e) {
            synchronized (this) {
                draining = false;
                pending.clear();
            }
            System.err.println("OPALDESK_MEDIA_QUEUE_REJECTED: " + e);
        }
    }

    private void drain() {
        while (true) {
            Runnable command;
            synchronized (this) {
                command = pending.pollFirst();
                if (closed || command == null) {
                    draining = false;
                    return;
                }
            }
            try { command.run(); }
            catch (RuntimeException e) { System.err.println("OPALDESK_MEDIA_COMMAND_FAILED: " + e); }
        }
    }

    synchronized void close() {
        closed = true;
        pending.clear();
    }
}
