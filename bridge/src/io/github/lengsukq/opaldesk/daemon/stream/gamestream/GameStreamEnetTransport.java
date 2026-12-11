package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import java.io.IOException;
import java.net.Inet4Address;
import java.util.Arrays;
import java.util.Objects;

/** Native Moonlight ENet transport; session-specific peer address and connect data. */
public final class GameStreamEnetTransport implements AutoCloseable {
    public static final class Event {
        public final int kind, channel;
        public final byte[] payload;
        private Event(int kind, int channel, byte[] payload) {
            this.kind = kind; this.channel = channel; this.payload = payload;
        }
    }
    private final byte[] eventBuffer = new byte[8194];
    private long handle;

    /** Caller must load only a trusted, verified native library from the daemon distribution. */
    public GameStreamEnetTransport(Inet4Address bind, int port, Inet4Address peer, long connectData)
            throws IOException {
        Objects.requireNonNull(bind);
        Objects.requireNonNull(peer);
        if (!local(bind) || !local(peer) || bind.isLoopbackAddress() != peer.isLoopbackAddress()
                || port < 0 || port > 65535 || connectData < 0 || connectData > 0xffffffffL) {
            throw new IllegalArgumentException("Invalid ENet launch endpoint");
        }
        handle = openNative(bind.getHostAddress(), port, peer.getHostAddress(), connectData);
        if (handle == 0) throw new IOException("ENet host unavailable");
    }

    public synchronized int port() {
        return handle == 0 ? -1 : portNative(handle);
    }

    public synchronized Event poll(int timeoutMs) throws IOException {
        if (handle == 0) throw new IOException("ENet transport closed");
        if (timeoutMs < 0 || timeoutMs > 50) throw new IllegalArgumentException("Invalid poll timeout");
        int size = pollNative(handle, eventBuffer, timeoutMs);
        if (size == 0) return null;
        if (size < 2 || size > eventBuffer.length) throw new IOException("ENet poll failed");
        return new Event(eventBuffer[0] & 255, eventBuffer[1] & 255,
                Arrays.copyOfRange(eventBuffer, 2, size));
    }

    public synchronized boolean send(int channel, byte[] data, boolean reliable) {
        return handle != 0 && data != null && data.length > 0 && data.length <= 8192
                && sendNative(handle, channel, data, reliable);
    }

    @Override public synchronized void close() {
        if (handle == 0) return;
        long old = handle;
        handle = 0;
        closeNative(old);
    }

    private static boolean local(Inet4Address ip) {
        return ip.isSiteLocalAddress() || ip.isLoopbackAddress();
    }

    private static native long openNative(String bindIp, int port, String peerIp, long connectData);
    private static native int portNative(long handle);
    private static native int pollNative(long handle, byte[] output, int timeoutMs);
    private static native boolean sendNative(long handle, int channel, byte[] data, boolean reliable);
    private static native void closeNative(long handle);
}
