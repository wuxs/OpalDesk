package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;
import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.File;
import java.net.Inet4Address;
import java.security.SecureRandom;
import java.util.Set;

/** Owns HTTP/TLS listeners, pairing and trust as one plugin resource. */
final class ControlPlane implements MoonlightControlPlane {
    private final GameStreamTrustStore trust;
    private final GameStreamPairingCoordinator pairing;
    private final GameStreamControlServer server;

    ControlPlane(Inet4Address address, int prefix, SelfSignedCertGenerator.ServerIdentity identity,
                 File pins, DesktopBackend desktop) throws Exception {
        trust = new GameStreamTrustStore(pins);
        pairing = new GameStreamPairingCoordinator(identity, trust, new SecureRandom(), () -> System.nanoTime()/1_000_000L);
        try {
            server = new GameStreamControlServer(address, prefix, HTTP_PORT, HTTPS_PORT, identity, trust, pairing, "OpalDesk", desktop);
        } catch (Exception | LinkageError failure) {
            pairing.close();
            throw failure;
        }
    }
    public void start() { server.start(); }
    public Request pending() { return pairing.pendingRequest(); }
    public boolean approve(String id, String pin) throws Exception { return pairing.approve(id,pin); }
    public boolean reject(String id) { return pairing.reject(id); }
    public Set<String> pins() { return trust.listPins(); }
    public boolean revoke(String fingerprint) throws Exception { return trust.revoke(fingerprint); }
    public void close() { server.close(); }
}
