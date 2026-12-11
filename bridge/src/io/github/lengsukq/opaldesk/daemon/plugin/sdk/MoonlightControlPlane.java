package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import java.util.Set;
import java.util.UUID;

/** Moonlight-specific control plane. Core owns desktop leases. */
public interface MoonlightControlPlane extends AutoCloseable {
    int HTTP_PORT = 47989;
    int HTTPS_PORT = 47984;
    interface DesktopBackend {
        boolean active();
        default int codecSupport() { return 1; }
        default int hevcPixels() { return 0; }
        String launch(String peer, String fingerprint, byte[] key, int keyId) throws Exception;
        default String resume(String peer, String fingerprint, byte[] key, int keyId) throws Exception { return null; }
        boolean cancel(String fingerprint);
    }
    final class Request {
        public final String requestId, peer, clientFingerprint;
        public Request(String peer, String fingerprint) {
            this.requestId = UUID.randomUUID().toString();
            this.peer = peer;
            this.clientFingerprint = fingerprint;
        }
    }
    void start();
    Request pending();
    boolean approve(String requestId, String pin) throws Exception;
    boolean reject(String requestId);
    Set<String> pins();
    boolean revoke(String fingerprint) throws Exception;
    @Override void close();
}
