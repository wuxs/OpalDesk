package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import static org.junit.Assert.*;

public class GameStreamRtspNegotiationTest {
    static final String PEER = "192.168.1.10";
    static final String SDP = "v=0\r\n"
            + "a=x-nv-video[0].clientViewportWd:1920 \r\n"
            + "a=x-nv-video[0].clientViewportHt:1080 \r\n"
            + "a=x-nv-video[0].maxFPS:60 \r\n"
            + "a=x-nv-video[0].packetSize:1392 \r\n"
            + "a=x-nv-vqos[0].bw.maximumBitrateKbps:20000 \r\n"
            + "a=x-ss-general.encryptionEnabled:7 \r\n";
    static final class FakeBackend implements GameStreamRtspNegotiation.Backend {
        int prepares, plays, releases;
        GameStreamStreamConfig config;
        @Override public int port(GameStreamRtspNegotiation.Track track) {
            switch (track) {
                case AUDIO: return 48000;
                case VIDEO: return 47998;
                default: return 47999;
            }
        }
        @Override public boolean prepare(GameStreamStreamConfig config) {
            prepares++;
            this.config = config;
            return true;
        }
        @Override public boolean play() { plays++; return true; }
        @Override public void release() { releases++; }
    }
    private static String request(String verb, String target, int seq, String session, String body) {
        return verb + " " + target + " RTSP/1.0\r\nCSeq: " + seq + "\r\n"
                + (session == null ? "" : "Session: " + session + "\r\n")
                + (body.isEmpty() ? "" : "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n")
                + "\r\n" + body;
    }
    private static String session(String response) {
        for (String line : response.split("\r\n")) if (line.startsWith("Session: ")) return line.substring(9);
        throw new AssertionError("Missing session");
    }

    @Test public void completeHandshakeUsesRealPortsAndNegotiatedConfig() {
        FakeBackend backend = new FakeBackend();
        try (var rtsp = new GameStreamRtspNegotiation(new MoonlightExtensionImpl(), PEER, GameStreamStreamConfig.Limits.p0(),
                backend, new SecureRandom(), () -> 100L)) {
            assertTrue(rtsp.handle(PEER, request("OPTIONS", "rtsp://host", 1, null, "")).contains("200 OK"));
            assertTrue(rtsp.handle(PEER, request("DESCRIBE", "rtsp://host", 2, null, "")).contains("encryptionSupported:7"));
            String audio = rtsp.handle(PEER, request("SETUP", "streamid=audio/0/0", 3, null, ""));
            String token = session(audio);
            assertTrue(audio.contains("server_port=48000"));
            assertTrue(audio.contains(rtsp.pingPayload(GameStreamRtspNegotiation.Track.AUDIO)));
            assertTrue(rtsp.handle(PEER, request("SETUP", "streamid=video/0/0", 4, token, "")).contains("server_port=47998"));
            assertTrue(rtsp.handle(PEER, request("SETUP", "streamid=control/13/0", 5, token, "")).contains("server_port=47999"));
            assertTrue(rtsp.handle(PEER, request("ANNOUNCE", "streamid=control/13/0", 6, token, SDP)).contains("200 OK"));
            assertEquals(1, backend.prepares);
            assertEquals(1920, backend.config.width);
            assertEquals(60, backend.config.fps);
            assertTrue(backend.config.encryptedAudio);
            assertEquals(0, backend.plays);
            assertTrue(rtsp.handle(PEER, request("PLAY", "/", 7, token, "")).contains("200 OK"));
            assertEquals(1, backend.plays);
            assertFalse(rtsp.handle(PEER, request("PLAY", "/", 7, token, "")).contains("200 OK"));
        }
        assertEquals(1, backend.releases);
    }

    @Test public void rejectsForeignPeerEarlyPlayAndExpiredLaunch() {
        AtomicLong now = new AtomicLong(100L);
        FakeBackend backend = new FakeBackend();
        try (var rtsp = new GameStreamRtspNegotiation(new MoonlightExtensionImpl(), PEER, GameStreamStreamConfig.Limits.p0(),
                backend, new SecureRandom(), now::get)) {
            assertTrue(rtsp.handle("192.168.1.99", request("OPTIONS", "/", 1, null, "")).contains("403"));
            assertTrue(rtsp.handle(PEER, request("PLAY", "/", 1, null, "")).contains("455"));
            now.addAndGet(15000);
            assertTrue(rtsp.handle(PEER, request("OPTIONS", "/", 2, null, "")).contains("454"));
            assertEquals(0, backend.plays);
        }
        assertEquals(1, backend.releases);
    }

    @Test public void strictSdpAndFutureCapabilities() {
        var limits = GameStreamStreamConfig.Limits.p0();
        var plugin = new MoonlightExtensionImpl();
        assertThrows(IllegalArgumentException.class, () -> plugin.parse(SDP.replace("1920", "3840"), limits));
        assertThrows(IllegalArgumentException.class, () -> plugin.parse(SDP.replace("1392", "1391"), limits));
        assertThrows(IllegalArgumentException.class, () -> plugin.parse(SDP + "a=x-nv-video[0].maxFPS:60\r\n", limits));
        var p1 = new GameStreamStreamConfig.Limits(3840, 2160, 120, 80000, true);
        var config = plugin.parse(SDP.replace("1920", "3840").replace("1080", "2160")
                .replace("maxFPS:60", "maxFPS:120") + "a=x-nv-vqos[0].bitStreamFormat:1\r\n", p1);
        assertEquals(3840, config.width);
        assertEquals(120, config.fps);
        assertEquals(1, config.codec);
    }

    @Test public void tcpTransactionsUseOneLaunchSession() throws Exception {
        var loop = (java.net.Inet4Address) java.net.InetAddress.getByName("127.0.0.1");
        FakeBackend backend = new FakeBackend();
        var negotiation = new GameStreamRtspNegotiation(new MoonlightExtensionImpl(), loop.getHostAddress(),
                GameStreamStreamConfig.Limits.p0(), backend, new SecureRandom(), () -> 100L);
        try (var transport = new GameStreamRtspTransport(loop, 0, loop, negotiation)) {
            transport.start();
            int port = transport.port();
            assertTrue(exchange(loop, port, request("OPTIONS", "/", 1, null, "")).contains("200 OK"));
            assertTrue(exchange(loop, port, request("DESCRIBE", "/", 2, null, "")).contains("200 OK"));
            String token = session(exchange(loop, port, request("SETUP", "streamid=audio/0/0", 3, null, "")));
            assertTrue(exchange(loop, port, request("SETUP", "streamid=video/0/0", 4, token, "")).contains("200 OK"));
            assertTrue(exchange(loop, port, request("SETUP", "streamid=control/13/0", 5, token, "")).contains("200 OK"));
            assertTrue(exchange(loop, port, request("ANNOUNCE", "streamid=control/13/0", 6, token, SDP)).contains("200 OK"));
            assertTrue(exchange(loop, port, request("PLAY", "/", 7, token, "")).contains("200 OK"));
            assertEquals(1, backend.plays);
            assertEquals(0, backend.releases);
        }
        assertEquals(1, backend.releases);
    }

    private static String exchange(java.net.InetAddress address, int port, String request) throws Exception {
        try (var socket = new java.net.Socket(address, port)) {
            socket.setSoTimeout(4000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
