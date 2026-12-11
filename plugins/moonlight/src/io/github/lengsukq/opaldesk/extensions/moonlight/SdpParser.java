package io.github.lengsukq.opaldesk.extensions.moonlight;

import java.util.HashMap;
import java.util.Map;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig.Limits;

final class SdpParser {
    public static GameStreamStreamConfig parse(String sdp, Limits limits) {
        if (sdp == null || sdp.length() > 16 * 1024 || sdp.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid SDP");
        }
        Map<String, String> attributes = new HashMap<>();
        String[] lines = sdp.split("\\r?\\n");
        if (lines.length > 128) throw new IllegalArgumentException("Too many SDP lines");
        for (String line : lines) {
            if (!line.startsWith("a=")) continue;
            int colon = line.indexOf(':', 2);
            if (colon < 0) continue;
            String key = line.substring(2, colon).trim();
            String value = line.substring(colon + 1).trim();
            if (!key.matches("[a-zA-Z0-9_.\\[\\]-]{1,100}")
                    || value.length() > 256 || attributes.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException("Invalid or duplicate SDP attribute");
            }
        }
        String video = "x-nv-video[0].";
        int w = number(attributes, video + "clientViewportWd", 320, limits.maxWidth, -1);
        int h = number(attributes, video + "clientViewportHt", 240, limits.maxHeight, -1);
        if ((w & 1) != 0 || (h & 1) != 0) throw new IllegalArgumentException("Unaligned video dimensions");
        int fps = number(attributes, video + "maxFPS", 1, limits.maxFps, -1);
        int packet = number(attributes, video + "packetSize", 512, 1392, -1);
        if ((packet & 15) != 0) throw new IllegalArgumentException("Unaligned packet size");
        int bitrate = number(attributes, "x-nv-vqos[0].bw.maximumBitrateKbps", 500, 100000, -1);
        bitrate = Math.min(bitrate, limits.maxBitrateKbps);
        int codec = number(attributes, "x-nv-vqos[0].bitStreamFormat", 0, limits.hevc ? 1 : 0, 0);
        number(attributes, video + "dynamicRangeMode", 0, 0, 0);
        number(attributes, "x-nv-audio.surround.numChannels", 2, 2, 2);
        number(attributes, "x-nv-audio.surround.channelMask", 3, 3, 3);
        int duration = number(attributes, "x-nv-aqos.packetDuration", 5, 10, 5);
        if (duration != 5 && duration != 10) throw new IllegalArgumentException("Unsupported Opus duration");
        int encryption = number(attributes, "x-ss-general.encryptionEnabled", 0, 7, 0);
        int minFec = number(attributes, "x-nv-vqos[0].fec.minRequiredFecPackets", 0, 2, 2);
        int features = number(attributes, "x-nv-general.featureFlags", 0, Integer.MAX_VALUE, 0);
        boolean audioEncrypted = (encryption & 4) != 0 || (features & 0x20) != 0;
        return GameStreamStreamConfig.create(w, h, fps, packet, bitrate, duration, codec,
                encryption, audioEncrypted, minFec);
    }

    private static int number(Map<String, String> values, String key, int min, int max, int fallback) {
        String raw = values.get(key);
        if (raw == null && fallback >= 0) return fallback;
        if (raw == null || !raw.matches("[0-9]{1,10}")) {
            throw new IllegalArgumentException("Missing or invalid attribute: " + key);
        }
        long n = Long.parseLong(raw);
        if (n < min || n > max) throw new IllegalArgumentException("Unsupported attribute: " + key);
        return (int)n;
    }
}
