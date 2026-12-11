package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * GameStream generation 7 pairing transcript, independent of network transport.
 * Instantiate only after explicit local PIN approval for a selected pending client.
 * Protocol reference: https://games-on-whales.github.io/wolf/stable/protocols/http-pairing.html
 * A successful transcript is not authorization: the transport must bind the
 * verified certificate to its TLS identity and persist/revoke trust separately.
 */
public final class GameStreamPairingExchange implements AutoCloseable {
    private enum Phase { CHALLENGE, RESPONSE, PROOF, COMPLETE, CLOSED }
    private static final int BLOCK = 16;
    private static final int HASH = 32;
    private static final long TTL_MS = 120_000L;

    private final PrivateKey serverKey;
    private final PublicKey clientKey;
    private final byte[] serverCertSignature;
    private final byte[] clientCertSignature;
    private final SecureRandom random;
    private final LongSupplier clock;
    private final long startedMs;
    private final byte[] aesKey;
    private byte[] serverSecret;
    private byte[] serverChallenge;
    private byte[] clientHash;
    private Phase phase = Phase.CHALLENGE;

    public GameStreamPairingExchange(byte[] salt, String approvedPin,
            X509Certificate serverCert, PrivateKey serverKey,
            X509Certificate clientCert, SecureRandom random, LongSupplier monotonicMs)
            throws GeneralSecurityException {
        this(salt, approvedPin, serverCert.getSignature(), serverKey,
                clientCert.getSignature(), clientCert.getPublicKey(), random, monotonicMs);
        try {
            byte[] probe = randomBytes(BLOCK);
            try {
                if (!verify(serverCert.getPublicKey(), probe, sign(serverKey, probe))) {
                    throw new GeneralSecurityException("Server certificate/key mismatch");
                }
            } finally {
                wipe(probe);
            }
        } catch (GeneralSecurityException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    // Package-private transcript constructor for JVM tests without a certificate provider.
    GameStreamPairingExchange(byte[] salt, String approvedPin, byte[] serverCertSignature,
            PrivateKey serverKey, byte[] clientCertSignature, PublicKey clientKey,
            SecureRandom random, LongSupplier monotonicMs) throws GeneralSecurityException {
        if (salt == null || salt.length != BLOCK || approvedPin == null
                || !approvedPin.matches("[0-9]{4}")) {
            throw new GeneralSecurityException("Invalid pairing salt or PIN");
        }
        if (!(clientKey instanceof RSAPublicKey)
                || ((RSAPublicKey) clientKey).getModulus().bitLength() < 2048
                || ((RSAPublicKey) clientKey).getModulus().bitLength() > 4096
                || serverKey == null || !"RSA".equalsIgnoreCase(serverKey.getAlgorithm())) {
            throw new GeneralSecurityException("Unsupported pairing key");
        }
        this.serverCertSignature = serverCertSignature.clone();
        this.clientCertSignature = clientCertSignature.clone();
        this.serverKey = serverKey;
        this.clientKey = clientKey;
        this.random = Objects.requireNonNull(random);
        this.clock = Objects.requireNonNull(monotonicMs);
        this.startedMs = clock.getAsLong();
        byte[] hash = digest(salt, approvedPin.getBytes(StandardCharsets.US_ASCII));
        this.aesKey = Arrays.copyOf(hash, BLOCK);
        wipe(hash);
    }

    /** Decrypt clientchallenge and produce challengeresponse. */
    public synchronized byte[] challenge(byte[] encryptedChallenge) throws GeneralSecurityException {
        require(Phase.CHALLENGE, encryptedChallenge, BLOCK);
        byte[] plain = null;
        byte[] hash = null;
        byte[] response = null;
        try {
            plain = crypt(Cipher.DECRYPT_MODE, encryptedChallenge);
            serverSecret = randomBytes(BLOCK);
            serverChallenge = randomBytes(BLOCK);
            hash = digest(plain, serverCertSignature, serverSecret);
            response = concat(hash, serverChallenge);
            byte[] result = crypt(Cipher.ENCRYPT_MODE, response);
            phase = Phase.RESPONSE;
            return result;
        } catch (GeneralSecurityException | RuntimeException failure) {
            close();
            throw failure;
        } finally {
            wipe(plain);
            wipe(hash);
            wipe(response);
        }
    }

    /** Decrypt serverchallengeresp and return server secret plus its RSA signature. */
    public synchronized byte[] respond(byte[] encryptedHash) throws GeneralSecurityException {
        require(Phase.RESPONSE, encryptedHash, HASH);
        try {
            clientHash = crypt(Cipher.DECRYPT_MODE, encryptedHash);
            byte[] result = concat(serverSecret, sign(serverKey, serverSecret));
            phase = Phase.PROOF;
            return result;
        } catch (GeneralSecurityException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    /** Verify both the PIN-bound transcript and possession of the client's private key. */
    public synchronized boolean verifyClient(byte[] proof) throws GeneralSecurityException {
        int signatureSize = (((RSAPublicKey) clientKey).getModulus().bitLength() + 7) / 8;
        require(Phase.PROOF, proof, BLOCK + signatureSize);
        byte[] secret = Arrays.copyOfRange(proof, 0, BLOCK);
        byte[] signature = Arrays.copyOfRange(proof, BLOCK, proof.length);
        byte[] expected = null;
        try {
            expected = digest(serverChallenge, clientCertSignature, secret);
            boolean hashMatches = MessageDigest.isEqual(expected, clientHash);
            boolean signed = verify(clientKey, secret, signature);
            boolean accepted = hashMatches && signed;
            close();
            if (accepted) phase = Phase.COMPLETE;
            return accepted;
        } finally {
            wipe(secret);
            wipe(signature);
            wipe(expected);
            if (phase != Phase.COMPLETE) close();
        }
    }

    public synchronized boolean isVerified() { return phase == Phase.COMPLETE; }

    private void require(Phase expected, byte[] payload, int length)
            throws GeneralSecurityException {
        long elapsed = clock.getAsLong() - startedMs;
        if (phase != expected || elapsed < 0 || elapsed >= TTL_MS
                || payload == null || payload.length != length) {
            close();
            throw new GeneralSecurityException("Invalid or expired pairing phase");
        }
    }

    private byte[] randomBytes(int length) {
        byte[] result = new byte[length];
        random.nextBytes(result);
        return result;
    }

    private byte[] crypt(int mode, byte[] data) throws GeneralSecurityException {
        // ECB is required by the legacy pairing wire protocol, not used for media or storage.
        Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
        cipher.init(mode, new SecretKeySpec(aesKey, "AES"));
        return cipher.doFinal(data);
    }

    private static byte[] digest(byte[]... parts) throws GeneralSecurityException {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        for (byte[] part : parts) hash.update(part);
        return hash.digest();
    }

    private static byte[] sign(PrivateKey key, byte[] data) throws GeneralSecurityException {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key);
        signer.update(data);
        return signer.sign();
    }

    private static boolean verify(PublicKey key, byte[] data, byte[] signature)
            throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(data);
        return verifier.verify(signature);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    private static void wipe(byte[] data) {
        if (data != null) Arrays.fill(data, (byte) 0);
    }

    @Override public synchronized void close() {
        phase = Phase.CLOSED;
        wipe(aesKey);
        wipe(serverSecret);
        wipe(serverChallenge);
        wipe(clientHash);
        serverSecret = null;
        serverChallenge = null;
        clientHash = null;
    }
}
