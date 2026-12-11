package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamRtspNegotiation.Backend;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamRtspNegotiation.Track;
import java.security.SecureRandom;
import java.util.function.LongSupplier;

/** Stable host-owned contract; no rendering or media copies cross this boundary. */
public interface MoonlightExtension {
    int apiVersion();
    PluginSettings settings();
    MoonlightDiscovery discovery(android.content.Context context, java.net.Inet4Address address);
    MoonlightSession createSession(String fingerprint, io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources desktop,
            android.content.Context context, java.net.Inet4Address bind, java.net.Inet4Address peer,
            byte[] key, int keyId, int audioBitrate, boolean splitAudio,
            java.util.function.Supplier<java.util.Collection<Integer>> audioUids,
            io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities capabilities,
            java.util.function.Consumer<MoonlightSession> ended);
    /** Java fallback belongs to the plugin; host retains JNI bindings. */
    interface JavaOpusEncoder {
        int encode(short[] pcm, int samplesPerChannel, byte[] output) throws Exception;
    }
    JavaOpusEncoder createJavaOpus(int bitrate) throws Exception;
    MoonlightControlPlane controlPlane(java.net.Inet4Address address, int prefix,
            io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator.ServerIdentity identity,
            java.io.File pins, MoonlightControlPlane.DesktopBackend desktop) throws Exception;
    GameStreamStreamConfig parse(String sdp, GameStreamStreamConfig.Limits limits);
    Session negotiate(String peer, GameStreamStreamConfig.Limits limits, Backend backend,
                      SecureRandom random, LongSupplier clock);
    interface Session extends AutoCloseable {
        String pingPayload(Track track);
        String connectData();
        String handle(String peer, String request);
        @Override void close();
    }
}
