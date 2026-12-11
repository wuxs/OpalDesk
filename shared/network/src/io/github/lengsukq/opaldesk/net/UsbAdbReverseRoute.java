package io.github.lengsukq.opaldesk.net;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Owns a single adbd reverse mapping and only its loopback relay sockets. */
public final class UsbAdbReverseRoute implements Closeable {
    private final UsbAdbConnection adb;
    private final int localPort;
    private final String destination;
    private final Set<Socket> sockets = new HashSet<>();
    private volatile int remotePort;
    private volatile boolean ready;
    private volatile boolean closed;

    private UsbAdbReverseRoute(UsbAdbConnection adb, int localPort) {
        this.adb = adb;
        this.localPort = localPort;
        this.destination = "tcp:" + localPort;
    }

    public static UsbAdbReverseRoute open(UsbAdbConnection adb, int localPort) throws IOException {
        if (localPort < 1024 || localPort > 65535) throw new IllegalArgumentException("Invalid local port");
        UsbAdbReverseRoute route = new UsbAdbReverseRoute(adb, localPort);
        adb.registerReverse(route.destination, route);
        try {
            byte[] response = route.request("reverse:forward:norebind:tcp:0;" + route.destination);
            route.remotePort = parseAllocatedPort(response);
            synchronized (route) {
                if (route.closed) throw new IOException("Reverse route closed during setup");
                route.ready = true;
            }
            return route;
        } catch (IOException | RuntimeException e) {
            route.close();
            throw e;
        }
    }

    public static int parseAllocatedPort(byte[] response) throws IOException {
        String value = new String(response, StandardCharsets.US_ASCII);
        if (value.length() < 9 || !value.startsWith("OKAY")) throw new IOException("ADB reverse allocation failed");
        try {
            int length = Integer.parseInt(value.substring(4, 8), 16);
            if (length != value.length() - 8 || length < 1 || length > 5) throw new IOException("Invalid reverse allocation");
            int port = Integer.parseInt(value.substring(8));
            if (port < 1024 || port > 65535) throw new IOException("Invalid reverse port");
            return port;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid reverse response", e);
        }
    }

    private byte[] request(String service) throws IOException {
        long deadline = System.nanoTime() + 15_000_000_000L;
        try (UsbAdbConnection.Stream stream = adb.open(service)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (;;) {
                long remaining = (deadline - System.nanoTime()) / 1_000_000L;
                if (remaining <= 0) throw new IOException("ADB reverse command timeout");
                byte[] chunk = stream.read(remaining);
                if (chunk == null) return out.toByteArray();
                if (out.size() + chunk.length > 4096) throw new IOException("ADB reverse response too large");
                out.write(chunk, 0, chunk.length);
            }
        }
    }

    public int remotePort() { return remotePort; }
    boolean belongsTo(UsbAdbConnection connection) { return adb == connection; }
    int localPort() { return localPort; }
    public boolean isReady() { return ready && !closed; }

    synchronized boolean track(Socket socket) {
        if (!isReady()) return false;
        return sockets.add(socket);
    }

    synchronized void untrack(Socket socket) { sockets.remove(socket); }

    synchronized void invalidate() {
        closed = true;
        ready = false;
        for (Socket socket : sockets) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        sockets.clear();
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            invalidate();
        }
        adb.unregisterReverse(destination, this);
        if (remotePort != 0) {
            try { request("reverse:killforward:tcp:" + remotePort); }
            catch (IOException ignored) {}
        }
    }
}
