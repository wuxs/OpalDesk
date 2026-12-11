package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/** One session-scoped UDP sender. Only an authenticated launch peer with its ping token may receive. */
public final class GameStreamUdpChannel implements AutoCloseable {
    private final DatagramSocket socket;
    private final Inet4Address peerAddress;
    private final byte[] token;
    private volatile InetSocketAddress target;

    public GameStreamUdpChannel(Inet4Address bindAddress, int port, Inet4Address peerAddress,
            String pingToken) throws IOException {
        if (bindAddress == null || peerAddress == null
                || !local(bindAddress) || !local(peerAddress)
                || bindAddress.isLoopbackAddress() != peerAddress.isLoopbackAddress()
                || pingToken == null || !pingToken.matches("[0-9a-f]{16}")) {
            throw new IllegalArgumentException("Explicit local bind, launch peer and ping token required");
        }
        this.peerAddress = peerAddress;
        this.token = pingToken.getBytes(StandardCharsets.US_ASCII);
        DatagramSocket candidate = new DatagramSocket(null);
        try {
            candidate.setSendBufferSize(1024 * 1024);
            candidate.bind(new InetSocketAddress(bindAddress, port));
            socket = candidate;
        } catch (IOException | RuntimeException error) {
            candidate.close();
            throw error;
        }
    }
    /** Video lower than expedited-forwarding audio. Network policy may ignore DSCP. */
    public void preferVideo() {
        try { socket.setTrafficClass(0x88); } catch (java.net.SocketException | SecurityException ignored) {}
        try { socket.setSendBufferSize(256*1024); } catch (java.net.SocketException | SecurityException ignored) {}
    }

    public int port() { return socket.getLocalPort(); }
    /** Advisory low-latency QoS for audio only; unsupported platforms retain defaults. */
    void preferAudio() {
        try { socket.setTrafficClass(0xb8); } catch (java.net.SocketException | SecurityException ignored) {}
        try { socket.setSendBufferSize(64*1024); } catch (java.net.SocketException | SecurityException ignored) {}
    }
    public boolean isReady() { return target != null && !socket.isClosed(); }

    /** Called on the sender worker, never the codec callback thread. Latches the first valid ping. */
    public void awaitPeer(long timeoutMs) throws IOException {
        if (timeoutMs < 1 || timeoutMs > 15000) throw new IllegalArgumentException("Invalid ping timeout");
        if (target != null) return;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        byte[] buf = new byte[64];
        while (!socket.isClosed()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new SocketTimeoutException("GameStream ping timeout");
            socket.setSoTimeout((int)Math.max(1, Math.min(1000, TimeUnit.NANOSECONDS.toMillis(remaining))));
            DatagramPacket ping = new DatagramPacket(buf, buf.length);
            try { socket.receive(ping); }
            catch (SocketTimeoutException timeout) { continue; }
            if (!peerAddress.equals(ping.getAddress()) || ping.getLength() != 20) continue;
            if (!MessageDigest.isEqual(token, Arrays.copyOfRange(buf, 0, 16))) continue;
            InetSocketAddress endpoint = new InetSocketAddress(ping.getAddress(), ping.getPort());
            socket.connect(endpoint);
            target = endpoint;
            return;
        }
        throw new IOException("GameStream UDP channel closed");
    }

    public void send(byte[] payload) throws IOException {
        InetSocketAddress endpoint = target;
        if (endpoint == null || socket.isClosed()) throw new IOException("GameStream peer unavailable");
        if (payload == null || payload.length == 0 || payload.length > 1500) {
            throw new IOException("Invalid media datagram");
        }
        socket.send(new DatagramPacket(payload, payload.length, endpoint));
    }

    private static boolean local(Inet4Address ip) {
        return ip.isSiteLocalAddress() || ip.isLoopbackAddress();
    }
    @Override public void close() { socket.close(); }
}
