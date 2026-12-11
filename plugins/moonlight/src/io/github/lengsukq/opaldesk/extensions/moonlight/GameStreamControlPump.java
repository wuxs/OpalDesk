package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Owns authenticated Gen7 control processing over the real ENet transport. */
public final class GameStreamControlPump implements AutoCloseable {
    private final GameStreamEnetTransport transport;
    private final GameStreamControlCipher cipher;
    private final GameStreamInputDecoder.Target input;
    private final Runnable requestIdr;
    private final Consumer<String> failure;
    private volatile boolean closed;
    private Thread worker;
    private long lastIdrNs;
    private GameStreamNetworkFeedback feedback;
    public void setNetworkFeedback(GameStreamNetworkFeedback feedback) { this.feedback=feedback; }

    public GameStreamControlPump(GameStreamEnetTransport transport, byte[] key,
            GameStreamInputDecoder.Target input, Runnable requestIdr, Consumer<String> failure) {
        this.transport = Objects.requireNonNull(transport);
        this.cipher = new GameStreamControlCipher(key);
        this.input = Objects.requireNonNull(input);
        this.requestIdr = Objects.requireNonNull(requestIdr);
        this.failure = Objects.requireNonNull(failure);
    }
    public synchronized void start() {
        if (closed || worker != null) throw new IllegalStateException("Control unavailable");
        worker = new Thread(this::run, "OpalGameStreamControlPump");
        worker.setDaemon(true);
        worker.start();
    }
    private void run() {
        long lastAuthenticated = System.nanoTime();
        boolean connected = false;
        int badMessages = 0;
        try {
            while (!closed) {
                if (System.nanoTime() - lastAuthenticated > TimeUnit.SECONDS.toNanos(10)) {
                    throw new IOException("Control timeout");
                }
                var event = transport.poll(25);
                if (connected && feedback != null) feedback.tick();
                if (event == null) continue;
                if (event.kind == 1) {
                    if (connected) throw new IOException("Unexpected second control connection");
                    connected = true;
                } else if (event.kind == 2) {
                    throw new IOException("Moonlight control disconnected");
                } else if (event.kind == 3 && connected) {
                    GameStreamControlCipher.Message msg;
                    try {
                        msg = cipher.decode(event.payload);
                    } catch (GeneralSecurityException invalid) {
                        if (++badMessages >= 8) throw invalid;
                        continue;
                    }
                    badMessages = 0;
                    lastAuthenticated = System.nanoTime();
                    switch (msg.type) {
                        case 0x0302:
                        case 0x0301:
                            long now = System.nanoTime();
                            if (lastIdrNs == 0 || now - lastIdrNs >= TimeUnit.MILLISECONDS.toNanos(250)) {
                                lastIdrNs = now;
                                requestIdr.run();
                            }
                            break;
                        case 0x0206:
                            GameStreamInputDecoder.dispatch(msg.payload, input);
                            break;
                        case 0x5502:
                            if (feedback != null) feedback.accept(msg.payload);
                            break;
                        case 0x0200:
                        case 0x0201:
                        case 0x0307:
                            break;
                        default:
                            // Unknown or unsupported extensions never inject input.
                            break;
                    }
                }
            }
        } catch (Exception error) {
            if (!closed) failure.accept("GameStream control ended: " + error.getClass().getSimpleName());
        } finally {
            close();
        }
    }
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        transport.close();
        cipher.close();
    }
}
