package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.File;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GameStreamPairingCoordinatorTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private SelfSignedCertGenerator.ServerIdentity host;
    private SelfSignedCertGenerator.ServerIdentity client;
    private GameStreamTrustStore store;
    private final AtomicLong clock = new AtomicLong(100_000);
    private static final String PEER = "192.168.1.10";
    private static final byte[] SALT = new byte[16];

    @Before public void setup() throws Exception {
        host = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "host"), "OpalDesk", "password".toCharArray());
        client = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "client"), "Moonlight", "password".toCharArray());
        store = new GameStreamTrustStore(new File(tmp.getRoot(), "pins"));
    }

    private GameStreamPairingCoordinator coordinator() {
        return new GameStreamPairingCoordinator(host, store, new SecureRandom(), clock::get);
    }

    @Test public void approvalAndTranscriptPersistOnlyVerifiedClient() throws Exception {
        try (var c = coordinator()) {
            var req = c.request(PEER, "id1", SALT, client.certificate);
            assertFalse(store.isTrusted(client.certificate));
            assertFalse(c.approve("wrong-request", "1234"));
            assertThrows(GeneralSecurityException.class, () -> c.challenge(PEER, "id1", new byte[16]));
            assertTrue(c.approve(req.requestId, "1234"));
            assertTrue(c.awaitApproval(req.requestId));
            assertNull(c.pendingRequest());
            assertThrows(GeneralSecurityException.class, () -> c.challenge("192.168.1.11", "id1", new byte[16]));
            byte[] pinBytes = "1234".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            byte[] aesKey = Arrays.copyOf(hash(SALT, pinBytes), 16);
            byte[] challenge = new byte[16];
            byte[] response = aes(Cipher.DECRYPT_MODE, aesKey,
                    c.challenge(PEER, "id1", aes(Cipher.ENCRYPT_MODE, aesKey, challenge)));
            byte[] secret = new byte[16];
            new SecureRandom().nextBytes(secret);
            byte[] clientHash = hash(Arrays.copyOfRange(response, 32, 48), client.certificate.getSignature(), secret);
            byte[] serverProof = c.respond(PEER, "id1", aes(Cipher.ENCRYPT_MODE, aesKey, clientHash));
            byte[] serverSecret = Arrays.copyOf(serverProof, 16);
            assertArrayEquals(hash(challenge, host.certificate.getSignature(), serverSecret), Arrays.copyOf(response, 32));
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(client.privateKey);
            signer.update(secret);
            byte[] sig = signer.sign();
            byte[] proof = Arrays.copyOf(secret, secret.length + sig.length);
            System.arraycopy(sig, 0, proof, secret.length, sig.length);
            assertTrue(c.finish(PEER, "id1", proof));
            assertTrue(store.isTrusted(client.certificate));
            assertThrows(GeneralSecurityException.class, () -> c.finish(PEER, "id1", proof));
            assertTrue(new GameStreamTrustStore(new File(tmp.getRoot(), "pins")).isTrusted(client.certificate));
        }
    }

    @Test public void rejectsConcurrentExpiredAndDeniedRequests() throws Exception {
        try (var c = coordinator()) {
            var req = c.request(PEER, "id1", SALT, client.certificate);
            assertThrows(GeneralSecurityException.class, () -> c.request(PEER, "id2", SALT, client.certificate));
            assertTrue(c.reject(req.requestId));
            assertFalse(c.awaitApproval(req.requestId));
            assertThrows(GeneralSecurityException.class, () -> c.request(PEER, "id1", SALT, client.certificate));
            clock.addAndGet(GameStreamPairingCoordinator.RETRY_DELAY_MS);
            var next = c.request(PEER, "id1", SALT, client.certificate);
            clock.addAndGet(GameStreamPairingCoordinator.APPROVAL_TTL_MS);
            assertFalse(c.approve(next.requestId, "1234"));
            assertNull(c.pendingRequest());
            assertFalse(store.isTrusted(client.certificate));
        }
    }

    private static byte[] hash(byte[]... parts) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (byte[] p : parts) md.update(p);
        return md.digest();
    }
    private static byte[] aes(int mode, byte[] key, byte[] data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"));
        return cipher.doFinal(data);
    }
}
