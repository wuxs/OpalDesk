package io.github.lengsukq.opaldesk.net;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Semaphore;

/** ADB protocol host with bounded per-stream backpressure and explicit lifecycle ownership. */
public final class UsbAdbConnection implements Closeable {
    private static final int VERSION = 0x01000001;
    private static final int OFFERED_PAYLOAD = 256 * 1024;
    private static final byte[] EMPTY = new byte[0];
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_PUBLIC_KEY = 3;
    private static final long STREAM_TIMEOUT_MS = 15000;
    private final UsbAdbTransport transport;
    private final ConcurrentHashMap<Integer, Stream> streams = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private volatile boolean closed;
    private final AtomicBoolean closing = new AtomicBoolean();
    private volatile int maxPayload = 4096;
    private volatile boolean requireChecksum = true;
    private volatile Thread reader;
    private final ConcurrentHashMap<String, UsbAdbReverseRoute> reverseRoutes = new ConcurrentHashMap<>();
    private final Semaphore reverseSlots = new Semaphore(4);

    public UsbAdbConnection(UsbAdbTransport transport) {
        this.transport = transport;
    }

    public boolean isConnected() { return !closed && reader != null; }

    void registerReverse(String service, UsbAdbReverseRoute route) throws IOException {
        if (closed || reader == null || reverseRoutes.putIfAbsent(service, route) != null) {
            throw new IOException("ADB reverse destination unavailable");
        }
        if (closed) {
            reverseRoutes.remove(service, route);
            throw new EOFException("ADB closed");
        }
    }

    void unregisterReverse(String service, UsbAdbReverseRoute route) {
        reverseRoutes.remove(service, route);
    }

    private void acceptReverse(UsbAdbPacket p) throws IOException {
        String name = new String(p.data, StandardCharsets.US_ASCII);
        if (name.endsWith("\0")) name = name.substring(0, name.length() - 1);
        UsbAdbReverseRoute route = reverseRoutes.get(name);
        if (p.arg0 == 0 || p.arg1 != 0 || route == null || !route.isReady() || !reverseSlots.tryAcquire()) {
            send(UsbAdbPacket.CLSE, 0, p.arg0, EMPTY);
            return;
        }
        int id = nextId.getAndIncrement();
        if (id <= 0) {
            reverseSlots.release();
            throw new IOException("ADB stream ID exhausted");
        }
        Stream stream = new Stream(id);
        streams.put(id, stream);
        stream.remoteId = p.arg0;
        stream.ready = true;
        Thread worker = new Thread(() -> {
            try (Socket socket = new Socket(); Stream s = stream) {
                if (!route.track(socket)) throw new IOException("Reverse route closed");
                try {
                    socket.connect(new InetSocketAddress("127.0.0.1", route.localPort()), 3000);
                    socket.setTcpNoDelay(true);
                    send(UsbAdbPacket.OKAY, id, p.arg0, EMPTY);
                    Thread downlink = new Thread(() -> {
                        try {
                            byte[] data;
                            while ((data = s.read()) != null) {
                                socket.getOutputStream().write(data);
                            }
                        } catch (IOException ignored) {
                        } finally {
                            try { socket.close(); } catch (IOException ignored) {}
                            s.close();
                        }
                    }, "OpalUsbReverseDownlink");
                    downlink.setDaemon(true);
                    downlink.start();
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = socket.getInputStream().read(buffer)) != -1) {
                        if (count != 0) s.write(Arrays.copyOf(buffer, count));
                    }
                } finally {
                    route.untrack(socket);
                }
            } catch (IOException ignored) {
            } finally {
                reverseSlots.release();
            }
        }, "OpalUsbReverse");
        worker.setDaemon(true);
        worker.start();
    }

    /** Blocking; call off the UI thread, and close on cancellation/detach. */
    public synchronized void connect(UsbAdbIdentity identity) throws IOException, GeneralSecurityException {
        if (closed || reader != null) throw new IOException("ADB connection already used");
        try {
            send(UsbAdbPacket.CNXN, VERSION, OFFERED_PAYLOAD, "host::\0".getBytes(StandardCharsets.US_ASCII));
            int authAttempts = 0;
            while (!closed) {
                UsbAdbPacket p = transport.readPacket(false);
                if (p.command == UsbAdbPacket.CNXN) {
                    if (p.arg0 < 0x01000000 || p.arg1 <= 0) throw new IOException("Unsupported ADB version");
                    requireChecksum = p.arg0 < VERSION;
                    maxPayload = Math.min(p.arg1, OFFERED_PAYLOAD);
                    reader = new Thread(this::readLoop, "OpalUsbAdbReader");
                    reader.setDaemon(true);
                    reader.start();
                    return;
                }
                if (p.command != UsbAdbPacket.AUTH || p.arg0 != AUTH_TOKEN || p.data.length != 20) {
                    throw new IOException("Unexpected ADB handshake packet");
                }
                if (authAttempts++ == 0) {
                    send(UsbAdbPacket.AUTH, AUTH_SIGNATURE, 0, identity.signToken(p.data));
                } else if (authAttempts == 2) {
                    send(UsbAdbPacket.AUTH, AUTH_PUBLIC_KEY, 0, identity.publicKeyPayload());
                } else {
                    throw new IOException("ADB authorization rejected");
                }
            }
            throw new EOFException("ADB connection closed");
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            close();
            throw e;
        }
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        if (closed) throw new EOFException("ADB connection closed");
        transport.writePacket(command, arg0, arg1, data);
    }

    /** Open a host-initiated ADB service, e.g. localabstract:opaldesk_stream. */
    public Stream open(String service) throws IOException {
        if (closed || reader == null) throw new IOException("ADB not connected");
        if (service.isEmpty() || service.indexOf(0) >= 0) throw new IOException("Invalid ADB service");
        byte[] name = (service + "\0").getBytes(StandardCharsets.UTF_8);
        if (name.length > maxPayload) throw new IOException("ADB service name too large");
        int id = nextId.getAndIncrement();
        if (id <= 0) throw new IOException("ADB stream ID exhausted");
        Stream stream = new Stream(id);
        streams.put(id, stream);
        try {
            if (closed) throw new EOFException("ADB connection closed");
            send(UsbAdbPacket.OPEN, id, 0, name);
            stream.awaitReady();
            return stream;
        } catch (IOException e) {
            stream.close();
            throw e;
        }
    }

    private void readLoop() {
        try {
            while (!closed) {
                UsbAdbPacket p = transport.readPacket(requireChecksum);
                if (p.command == UsbAdbPacket.OPEN) {
                    acceptReverse(p);
                    continue;
                }
                Stream s = streams.get(p.arg1);
                if (s == null) {
                    if (p.command == UsbAdbPacket.OKAY || p.command == UsbAdbPacket.WRTE) {
                        send(UsbAdbPacket.CLSE, 0, p.arg0, EMPTY);
                    }
                    continue;
                }
                if (p.command == UsbAdbPacket.OKAY) {
                    s.acceptOkay(p.arg0);
                } else if (p.command == UsbAdbPacket.WRTE) {
                    if (p.arg0 != s.remoteId || p.data.length > maxPayload || !s.incoming.offer(p.data)) {
                        throw new IOException("Invalid ADB stream data or flow control");
                    }
                } else if (p.command == UsbAdbPacket.CLSE) {
                    if (s.remoteId != 0 && p.arg0 != s.remoteId) throw new IOException("ADB stream ID mismatch");
                    s.remoteClose();
                } else {
                    throw new IOException("Unexpected ADB stream command");
                }
            }
        } catch (IOException | RuntimeException e) {
            close();
        }
    }

    @Override public void close() {
        if (!closing.compareAndSet(false, true)) return;
        closed = true;
        for (UsbAdbReverseRoute route : reverseRoutes.values()) route.invalidate();
        reverseRoutes.clear();
        transport.close();
        for (Stream s : streams.values()) s.finish();
        streams.clear();
    }

    public final class Stream implements Closeable {
        private final int localId;
        private final Object state = new Object();
        private final Object sendLock = new Object();
        private final LinkedBlockingQueue<byte[]> incoming = new LinkedBlockingQueue<>(1);
        private volatile int remoteId;
        private volatile boolean done;
        private boolean ready;

        private Stream(int localId) { this.localId = localId; }

        private void acceptOkay(int remote) throws IOException {
            synchronized (state) {
                if (done) return;
                if (remote == 0 || (remoteId != 0 && remoteId != remote) || ready) {
                    throw new IOException("Unexpected ADB OKAY");
                }
                remoteId = remote;
                ready = true;
                state.notifyAll();
            }
        }

        private void awaitReady() throws IOException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STREAM_TIMEOUT_MS);
            synchronized (state) {
                while (!ready && !done && !closed) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) throw new IOException("ADB stream timeout");
                    try { TimeUnit.NANOSECONDS.timedWait(state, remaining); }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("ADB stream interrupted", e);
                    }
                }
                if (done || closed) throw new EOFException("ADB stream closed");
            }
        }

        /** Exactly one outstanding WRTE, with negotiated payload size. */
        public void write(byte[] bytes) throws IOException {
            synchronized (sendLock) {
                try {
                    for (int offset = 0; offset < bytes.length;) {
                        awaitReady();
                        int end = offset + Math.min(maxPayload, bytes.length - offset);
                        synchronized (state) { ready = false; }
                        send(UsbAdbPacket.WRTE, localId, remoteId, Arrays.copyOfRange(bytes, offset, end));
                        offset = end;
                    }
                    awaitReady();
                } catch (IOException e) {
                    close();
                    throw e;
                }
            }
        }

        /** Returns one packet; acknowledges only after the consumer has dequeued it. */
        public byte[] read() throws IOException {
            return read(0);
        }

        public byte[] read(long timeoutMs) throws IOException {
            if (timeoutMs < 0) throw new IllegalArgumentException("Negative timeout");
            long deadline = timeoutMs == 0 ? Long.MAX_VALUE : System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            for (;;) {
                try {
                    long remaining = deadline - System.nanoTime();
                    if (timeoutMs != 0 && remaining <= 0) throw new IOException("ADB read timeout");
                    byte[] data = incoming.poll(timeoutMs == 0 ? 250 : Math.max(1, Math.min(250, TimeUnit.NANOSECONDS.toMillis(remaining))), TimeUnit.MILLISECONDS);
                    if (data != null) {
                        if (!done && !closed) send(UsbAdbPacket.OKAY, localId, remoteId, EMPTY);
                        return data;
                    }
                    if (done || closed) return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("ADB stream interrupted", e);
                }
            }
        }

        private void finish() {
            synchronized (state) {
                done = true;
                state.notifyAll();
            }
            streams.remove(localId, this);
        }

        private void remoteClose() {
            int remote;
            synchronized (state) {
                if (done) return;
                remote = remoteId;
                finish();
            }
            if (!closed && remote != 0) {
                try { send(UsbAdbPacket.CLSE, localId, remote, EMPTY); }
                catch (IOException ignored) { UsbAdbConnection.this.close(); }
            }
        }

        @Override public void close() { remoteClose(); }
    }
}
