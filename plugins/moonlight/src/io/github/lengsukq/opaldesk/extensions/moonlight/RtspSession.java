package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamRtspNegotiation.Backend;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamRtspNegotiation.Track;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Per-launch RTSP negotiation. Construct only after pinned HTTPS launch and an
 * exclusive desktop lease. The socket layer must bind requests to the launch peer.
 * The backend must reserve real media resources before this session is advertised.
 */
final class RtspSession implements MoonlightExtension.Session {
    private final String peer, session, audioPing, videoPing, connectData;
    private final GameStreamStreamConfig.Limits limits;
    private final Backend backend;
    private final LongSupplier clock;
    private final long started;
    private final EnumSet<Track> tracks = EnumSet.noneOf(Track.class);
    private boolean described, prepared, playing, closed;
    private int lastSequence = -1;

    RtspSession(String peer, GameStreamStreamConfig.Limits limits,
            Backend backend, SecureRandom random, LongSupplier monotonicMs) {
        this.peer = Objects.requireNonNull(peer);
        if (peer.isEmpty()) throw new IllegalArgumentException("Launch peer required");
        this.limits = Objects.requireNonNull(limits);
        this.backend = Objects.requireNonNull(backend);
        this.clock = Objects.requireNonNull(monotonicMs);
        this.started = clock.getAsLong();
        this.session = token(random, 12);
        this.audioPing = token(random, 8);
        this.videoPing = token(random, 8);
        this.connectData = Integer.toUnsignedString(random.nextInt());
    }

    /** Exposes negotiated anti-spoofing tokens only to the actual media backend. */
    public String pingPayload(Track track) {
        if (track == Track.AUDIO) return audioPing;
        if (track == Track.VIDEO) return videoPing;
        throw new IllegalArgumentException("Control uses connect data");
    }
    public String connectData() { return connectData; }

    public synchronized String handle(String remoteAddress, String request) {
        if (closed || !peer.equals(remoteAddress)) return response(403, "Forbidden", 0, null, "");
        long elapsed = clock.getAsLong() - started;
        if (!playing && (elapsed < 0 || elapsed >= 15000)) {
            close();
            return response(454, "Session Not Found", 0, null, "");
        }
        int seq = 0;
        try {
            if (request == null || request.length() > 24 * 1024 || request.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Request size");
            }
            int end = request.indexOf("\r\n\r\n");
            if (end < 0 || end > 8192) throw new IllegalArgumentException("Request headers");
            String[] lines = request.substring(0, end).split("\r\n");
            String[] first = lines[0].split(" ", -1);
            if (first.length != 3 || !"RTSP/1.0".equals(first[2])) throw new IllegalArgumentException();
            Map<String, String> headers = new LinkedHashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon <= 0) throw new IllegalArgumentException();
                String key = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT);
                if (headers.putIfAbsent(key, lines[i].substring(colon + 1).trim()) != null) {
                    throw new IllegalArgumentException();
                }
            }
            seq = decimal(headers.get("cseq"), 0, Integer.MAX_VALUE);
            String body = request.substring(end + 4);
            int contentLength = headers.containsKey("content-length")
                    ? decimal(headers.get("content-length"), 0, 16384) : 0;
            if (body.getBytes(StandardCharsets.UTF_8).length != contentLength || seq <= lastSequence) {
                throw new IllegalArgumentException();
            }
            String sessionHeader = headers.get("session");
            if (sessionHeader != null && !session.equals(sessionHeader.split(";", 2)[0].trim())) {
                return response(454, "Session Not Found", seq, null, "");
            }
            lastSequence = seq;
            String method = first[0], target = first[1];
            if (!"ANNOUNCE".equals(method) && !body.isEmpty()) throw new IllegalArgumentException();
            switch (method) {
                case "OPTIONS":
                    return response(200, "OK", seq, Map.of("Public",
                            "OPTIONS, DESCRIBE, SETUP, ANNOUNCE, PLAY, TEARDOWN"), "");
                case "DESCRIBE":
                    if (prepared) return invalidState(seq);
                    described = true;
                    String description = "a=x-ss-general.featureFlags:" + backend.inputFeatureFlags() + "\r\n"
                            + "a=x-ss-general.encryptionSupported:7\r\n"
                            + "a=x-ss-general.encryptionRequested:7\r\n"
                            + "a=fmtp:97 surround-params=21101\r\n";
                    if (limits.hevc) description += "sprop-parameter-sets=AAAAAU\r\n";
                    return response(200, "OK", seq, Map.of("Content-Type", "application/sdp"), description);
                case "SETUP":
                    if (!described || prepared) return invalidState(seq);
                    Track track = track(target);
                    if (track == null) return response(404, "Not Found", seq, null, "");
                    int port = backend.port(track);
                    if (port < 1 || port > 65535) return response(503, "Unavailable", seq, null, "");
                    tracks.add(track);
                    Map<String, String> setup = new LinkedHashMap<>();
                    setup.put("Session", session);
                    setup.put("Transport", "server_port=" + port);
                    if (track == Track.CONTROL) setup.put("X-SS-Connect-Data", connectData);
                    else setup.put("X-SS-Ping-Payload", pingPayload(track));
                    return response(200, "OK", seq, setup, "");
                case "ANNOUNCE":
                    if (prepared || tracks.size() != Track.values().length || sessionHeader == null
                            || track(target) != Track.CONTROL) return invalidState(seq);
                    GameStreamStreamConfig config = SdpParser.parse(body, limits);
                    if ((config.encryptionFlags & 7) != 7 || !config.encryptedAudio) {
                        return response(400, "Encryption Required", seq, null, "");
                    }
                    if (!backend.prepare(config)) {
                        close();
                        return response(503, "Unavailable", seq, null, "");
                    }
                    prepared = true;
                    return response(200, "OK", seq, Map.of("Session", session), "");
                case "PLAY":
                    if (!prepared || playing || sessionHeader == null || !"/".equals(target)) return invalidState(seq);
                    if (!backend.play()) {
                        close();
                        return response(503, "Unavailable", seq, null, "");
                    }
                    playing = true;
                    return response(200, "OK", seq, Map.of("Session", session), "");
                case "TEARDOWN":
                    if (sessionHeader == null) return invalidState(seq);
                    close();
                    return response(200, "OK", seq, null, "");
                default:
                    return response(405, "Method Not Allowed", seq, null, "");
            }
        } catch (IllegalArgumentException badRequest) {
            return response(400, "Bad Request", seq, null, "");
        } catch (Exception backendFailure) {
            close();
            return response(503, "Unavailable", seq, null, "");
        }
    }

    private static Track track(String target) {
        if ("streamid=audio/0/0".equals(target)) return Track.AUDIO;
        if ("streamid=video/0/0".equals(target)) return Track.VIDEO;
        if ("streamid=control/13/0".equals(target)) return Track.CONTROL;
        return null;
    }
    private static int decimal(String raw, int min, int max) {
        if (raw == null || !raw.matches("[0-9]{1,10}")) throw new IllegalArgumentException();
        long value = Long.parseLong(raw);
        if (value < min || value > max) throw new IllegalArgumentException();
        return (int)value;
    }
    private static String token(SecureRandom random, int n) {
        byte[] bytes = new byte[n];
        random.nextBytes(bytes);
        StringBuilder hex = new StringBuilder(n * 2);
        for (byte b : bytes) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }
    private static String invalidState(int seq) {
        return response(455, "Method Not Valid in This State", seq, null, "");
    }
    private static String response(int status, String message, int seq, Map<String,String> headers, String body) {
        StringBuilder out = new StringBuilder("RTSP/1.0 ").append(status).append(' ')
                .append(message).append("\r\nCSeq: ").append(seq).append("\r\n");
        if (headers != null) headers.forEach((key,value) -> out.append(key).append(": ").append(value).append("\r\n"));
        if (!body.isEmpty()) out.append("Content-Length: ").append(body.getBytes(StandardCharsets.UTF_8).length).append("\r\n");
        return out.append("\r\n").append(body).toString();
    }
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        backend.release();
    }
}
