package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Single outstanding locally approved pairing transaction. The network layer binds the
 * client ID to the numeric peer address; neither ID nor address alone authorizes access.
 * No listeners or background threads are started here.
 */
public final class GameStreamPairingCoordinator implements AutoCloseable {
    static final long APPROVAL_TTL_MS = 120_000L;
    static final long RETRY_DELAY_MS = 2_000L;
    private final SelfSignedCertGenerator.ServerIdentity host;
    private final GameStreamTrustStore trust;
    private final SecureRandom random;
    private final LongSupplier clock;
    private Pending pending;
    private long blockedUntil;
    private boolean closed;


    private static final class Pending {
        final MoonlightControlPlane.Request request;
        final String clientId;
        final byte[] salt;
        final X509Certificate certificate;
        final long createdAt;
        GameStreamPairingExchange exchange;

        Pending(MoonlightControlPlane.Request request, String clientId, byte[] salt, X509Certificate certificate, long createdAt) {
            this.request = request;
            this.clientId = clientId;
            this.salt = salt.clone();
            this.certificate = certificate;
            this.createdAt = createdAt;
        }
    }

    public GameStreamPairingCoordinator(SelfSignedCertGenerator.ServerIdentity host,
            GameStreamTrustStore trust, SecureRandom random, LongSupplier monotonicMs) {
        this.host = Objects.requireNonNull(host);
        this.trust = Objects.requireNonNull(trust);
        this.random = Objects.requireNonNull(random);
        this.clock = Objects.requireNonNull(monotonicMs);
    }

    /** Registers a pending request without accepting a PIN from the network. */
    public synchronized MoonlightControlPlane.Request request(String peer, String clientId, byte[] salt,
            X509Certificate certificate) throws GeneralSecurityException {
        expire();
        if (closed || clock.getAsLong() < blockedUntil
                || peer == null || peer.isEmpty() || peer.length() > 128
                || clientId == null || !clientId.matches("[A-Za-z0-9_.:-]{1,128}")
                || salt == null || salt.length != 16) {
            throw new GeneralSecurityException("Pairing unavailable");
        }
        GameStreamTrustStore.validateClientCertificate(certificate);
        MoonlightControlPlane.Request req = new MoonlightControlPlane.Request(peer, GameStreamTrustStore.fingerprint(certificate));
        if (pending != null) {
            // Retries from the same certificate can replace a stale unapproved request.
            // Never replace an approved transcript or another client's request.
            if (pending.exchange != null || !pending.request.peer.equals(peer)
                    || !pending.clientId.equals(clientId)
                    || !pending.request.clientFingerprint.equals(req.clientFingerprint))
                throw new GeneralSecurityException("Pairing already in progress");
            if (java.util.Arrays.equals(pending.salt, salt)) return pending.request;
            clear(false);
        }
        pending = new Pending(req, clientId, salt, certificate, clock.getAsLong());
        System.out.println("OPALDESK_GAMESTREAM_PAIR_PENDING");
        return req;
    }

    public synchronized MoonlightControlPlane.Request pendingRequest() {
        expire();
        return pending == null || pending.exchange != null ? null : pending.request;
    }

    /** Called by trusted local UI only, never by HTTP. */
    public synchronized boolean approve(String requestId, String pin) throws GeneralSecurityException {
        expire();
        if (closed || pending == null || pending.exchange != null
                || !pending.request.requestId.equals(requestId)
                || pin == null || !pin.matches("[0-9]{4}")) return false;
        pending.exchange = new GameStreamPairingExchange(pending.salt, pin,
                host.certificate, host.privateKey, pending.certificate, random, clock);
        System.out.println("OPALDESK_GAMESTREAM_PAIR_APPROVED");
        notifyAll();
        return true;
    }

    /** HTTP unpair may only cancel the caller's pending transcript, never revoke stored trust. */
    synchronized void cancelPending(String peer, String clientId) {
        expire();
        if (pending != null && pending.request.peer.equals(peer)
                && pending.clientId.equals(clientId)) clear(true);
    }

    public synchronized boolean reject(String requestId) {
        expire();
        if (pending == null || !pending.request.requestId.equals(requestId)) return false;
        clear(true);
        return true;
    }

    /** The initial HTTP request waits for the local approval before returning the host cert. */
    public synchronized boolean awaitApproval(String requestId) throws InterruptedException {
        while (!closed) {
            expire();
            if (pending == null || !pending.request.requestId.equals(requestId)) return false;
            if (pending.exchange != null) return true;
            long remaining = APPROVAL_TTL_MS - (clock.getAsLong() - pending.createdAt);
            try {
                wait(Math.max(1L, Math.min(remaining, 1000L)));
            } catch (InterruptedException e) {
                if (pending != null && pending.request.requestId.equals(requestId)) clear(true);
                throw e;
            }
        }
        return false;
    }

    public synchronized byte[] challenge(String peer, String clientId, byte[] challenge)
            throws GeneralSecurityException {
        Pending p = matching(peer, clientId);
        try {
            return p.exchange.challenge(challenge);
        } catch (GeneralSecurityException | RuntimeException e) {
            clear(true);
            throw e;
        }
    }

    public synchronized byte[] respond(String peer, String clientId, byte[] hash)
            throws GeneralSecurityException {
        Pending p = matching(peer, clientId);
        try {
            return p.exchange.respond(hash);
        } catch (GeneralSecurityException | RuntimeException e) {
            clear(true);
            throw e;
        }
    }

    public synchronized boolean finish(String peer, String clientId, byte[] proof)
            throws GeneralSecurityException, IOException {
        Pending p = matching(peer, clientId);
        boolean success = false;
        try {
            if (!p.exchange.verifyClient(proof)) return false;
            trust.addVerified(p.certificate);
            System.out.println("OPALDESK_GAMESTREAM_PAIR_VERIFIED");
            success = true;
            return true;
        } finally {
            clear(!success);
        }
    }

    private Pending matching(String peer, String clientId) throws GeneralSecurityException {
        expire();
        if (closed || pending == null || pending.exchange == null
                || !pending.request.peer.equals(peer) || !pending.clientId.equals(clientId)) {
            throw new GeneralSecurityException("No matching approved pairing");
        }
        return pending;
    }

    private void expire() {
        if (pending == null) return;
        long elapsed = clock.getAsLong() - pending.createdAt;
        if (elapsed < 0 || elapsed >= APPROVAL_TTL_MS) clear(true);
    }

    private void clear(boolean delay) {
        if (pending != null) {
            if (pending.exchange != null) pending.exchange.close();
            java.util.Arrays.fill(pending.salt, (byte) 0);
            pending = null;
        }
        if (delay) blockedUntil = clock.getAsLong() + RETRY_DELAY_MS;
        notifyAll();
    }

    @Override public synchronized void close() {
        closed = true;
        clear(false);
    }
}
