package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import java.security.SecureRandom;
import java.util.function.LongSupplier;
import io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension;

/**
 * Per-launch RTSP negotiation. Construct only after pinned HTTPS launch and an
 * exclusive desktop lease. The socket layer must bind requests to the launch peer.
 * The backend must reserve real media resources before this session is advertised.
 */
public final class GameStreamRtspNegotiation implements AutoCloseable {
    public enum Track { AUDIO, VIDEO, CONTROL }
    public interface Backend {
        /** Actual bound UDP port, not an unreserved default. */
        int port(Track track);
        /** Prepare media for the negotiated wire configuration, returning only on success. */
        boolean prepare(GameStreamStreamConfig config) throws Exception;
        boolean play() throws Exception;
        default int inputFeatureFlags() { return 0; }
        void release();
    }

    private final MoonlightExtension.Session delegate;

    public GameStreamRtspNegotiation(String peer, GameStreamStreamConfig.Limits limits,
            Backend backend, SecureRandom random, LongSupplier monotonicMs) {
        this(PluginCodeRuntime.moonlight(), peer, limits, backend, random, monotonicMs);
    }

    /** Explicit provider for deterministic JVM protocol tests. */
    public GameStreamRtspNegotiation(MoonlightExtension extension, String peer, GameStreamStreamConfig.Limits limits,
            Backend backend, SecureRandom random, LongSupplier monotonicMs) {
        delegate = extension.negotiate(peer, limits, backend, random, monotonicMs);
    }
    public String pingPayload(Track track) { return delegate.pingPayload(track); }
    public String connectData() { return delegate.connectData(); }
    public String handle(String remoteAddress, String request) { return delegate.handle(remoteAddress, request); }
    @Override public void close() { delegate.close(); }
}
