package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime;

/** Bounded parser for the client ANNOUNCE SDP; never silently changes wire parameters. */
public final class GameStreamStreamConfig {
    public final int width, height, fps, packetSize, bitrateKbps, audioPacketMs, codec;
    public final boolean encryptedAudio;
    public final int encryptionFlags;
    public final int minFecPackets;

    private GameStreamStreamConfig(int width, int height, int fps, int packetSize,
            int bitrateKbps, int audioPacketMs, int codec, int encryptionFlags,
            boolean encryptedAudio, int minFecPackets) {
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.packetSize = packetSize;
        this.bitrateKbps = bitrateKbps;
        this.audioPacketMs = audioPacketMs;
        this.codec = codec;
        this.encryptionFlags = encryptionFlags;
        this.encryptedAudio = encryptedAudio;
        this.minFecPackets = minFecPackets;
    }

    public static final class Limits {
        public final int maxWidth, maxHeight, maxFps, maxBitrateKbps;
        public final boolean hevc;
        public Limits(int maxWidth, int maxHeight, int maxFps, int maxBitrateKbps, boolean hevc) {
            if (maxWidth < 320 || maxWidth > 4096 || maxHeight < 240 || maxHeight > 4096
                    || maxFps < 1 || maxFps > 120 || maxBitrateKbps < 500 || maxBitrateKbps > 100000) {
                throw new IllegalArgumentException("Invalid encoder limits");
            }
            this.maxWidth = maxWidth;
            this.maxHeight = maxHeight;
            this.maxFps = maxFps;
            this.maxBitrateKbps = maxBitrateKbps;
            this.hevc = hevc;
        }
        public static Limits p0() { return new Limits(1920, 1080, 60, 30000, false); }
    }

    public static GameStreamStreamConfig parse(String sdp, Limits limits) {
        return PluginCodeRuntime.moonlight().parse(sdp, limits);
    }

    /** Host-owned bounds are checked even for parameters returned by signed code. */
    public static GameStreamStreamConfig create(int width, int height, int fps, int packetSize,
            int bitrateKbps, int audioPacketMs, int codec, int encryptionFlags,
            boolean encryptedAudio, int minFecPackets) {
        if (width < 320 || width > 4096 || height < 240 || height > 4096
                || (width & 1) != 0 || (height & 1) != 0 || fps < 1 || fps > 120
                || packetSize < 512 || packetSize > 1392 || (packetSize & 15) != 0
                || bitrateKbps < 500 || bitrateKbps > 100000 || (audioPacketMs != 5 && audioPacketMs != 10)
                || codec < 0 || codec > 1 || encryptionFlags < 0 || encryptionFlags > 7
                || minFecPackets < 0 || minFecPackets > 2) throw new IllegalArgumentException("Invalid stream configuration");
        return new GameStreamStreamConfig(width, height, fps, packetSize, bitrateKbps,
                audioPacketMs, codec, encryptionFlags, encryptedAudio, minFecPackets);
    }
}
