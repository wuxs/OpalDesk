package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import org.junit.BeforeClass;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.Assert.*;

public class GameStreamPairingExchangeTest {
    private static KeyPair host;
    private static KeyPair client;
    private static final byte[] SALT = new byte[16];
    private static final byte[] HOST_CERT_SIG = {1, 2, 3};
    private static final byte[] CLIENT_CERT_SIG = {4, 5, 6};
    private final AtomicLong clock = new AtomicLong(1000);

    @BeforeClass public static void keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        host = generator.generateKeyPair();
        client = generator.generateKeyPair();
    }

    private GameStreamPairingExchange exchange() throws Exception {
        return new GameStreamPairingExchange(SALT, "1234", HOST_CERT_SIG, host.getPrivate(),
                CLIENT_CERT_SIG, client.getPublic(), new SecureRandom(), clock::get);
    }

    private static byte[] hash(byte[]... parts) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (byte[] part : parts) md.update(part);
        return md.digest();
    }

    private static byte[] aes(int mode, String pin, byte[] data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
        cipher.init(mode, new SecretKeySpec(Arrays.copyOf(
                hash(SALT, pin.getBytes(StandardCharsets.US_ASCII)), 16), "AES"));
        return cipher.doFinal(data);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static byte[] sign(PrivateKey key, byte[] secret) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(secret);
        return s.sign();
    }

    private byte[] transcript(GameStreamPairingExchange exchange, String pin,
            boolean corruptHash, PrivateKey signingKey) throws Exception {
        byte[] challenge = new byte[16];
        byte[] secret = new byte[16];
        Arrays.fill(challenge, (byte) 17);
        Arrays.fill(secret, (byte) 29);
        byte[] response = aes(Cipher.DECRYPT_MODE, pin,
                exchange.challenge(aes(Cipher.ENCRYPT_MODE, pin, challenge)));
        assertEquals(48, response.length);
        byte[] clientHash = hash(Arrays.copyOfRange(response, 32, 48), CLIENT_CERT_SIG, secret);
        if (corruptHash) clientHash[0] ^= 1;
        byte[] serverProof = exchange.respond(aes(Cipher.ENCRYPT_MODE, pin, clientHash));
        byte[] serverSecret = Arrays.copyOf(serverProof, 16);
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(host.getPublic());
        verifier.update(serverSecret);
        assertTrue(verifier.verify(Arrays.copyOfRange(serverProof, 16, serverProof.length)));
        if ("1234".equals(pin)) {
            assertArrayEquals(hash(challenge, HOST_CERT_SIG, serverSecret), Arrays.copyOf(response, 32));
        }
        return concat(secret, sign(signingKey, secret));
    }

    @Test public void acceptsValidTranscript() throws Exception {
        try (GameStreamPairingExchange ex = exchange()) {
            assertTrue(ex.verifyClient(transcript(ex, "1234", false, client.getPrivate())));
            assertTrue(ex.isVerified());
        }
    }

    @Test public void rejectsWrongPin() throws Exception {
        try (GameStreamPairingExchange ex = exchange()) {
            assertFalse(ex.verifyClient(transcript(ex, "1235", false, client.getPrivate())));
            assertFalse(ex.isVerified());
        }
    }

    @Test public void rejectsTamperedHashAndWrongSignature() throws Exception {
        try (GameStreamPairingExchange ex = exchange()) {
            assertFalse(ex.verifyClient(transcript(ex, "1234", true, client.getPrivate())));
        }
        try (GameStreamPairingExchange ex = exchange()) {
            assertFalse(ex.verifyClient(transcript(ex, "1234", false, host.getPrivate())));
        }
    }

    @Test public void expiresAndFailsClosedOnOutOfOrderOrMalformedRequests() throws Exception {
        try (GameStreamPairingExchange ex = exchange()) {
            clock.addAndGet(120_000L);
            assertThrows(GeneralSecurityException.class, () -> ex.challenge(new byte[16]));
            assertFalse(ex.isVerified());
        }
        try (GameStreamPairingExchange ex = exchange()) {
            assertThrows(GeneralSecurityException.class, () -> ex.respond(new byte[32]));
            assertThrows(GeneralSecurityException.class, () -> ex.challenge(new byte[16]));
        }
        try (GameStreamPairingExchange ex = exchange()) {
            assertThrows(GeneralSecurityException.class, () -> ex.challenge(new byte[15]));
        }
    }

    @Test public void rejectsReplayedProof() throws Exception {
        try (GameStreamPairingExchange ex = exchange()) {
            byte[] proof = transcript(ex, "1234", false, client.getPrivate());
            assertTrue(ex.verifyClient(proof));
            assertThrows(GeneralSecurityException.class, () -> ex.verifyClient(proof));
            assertFalse(ex.isVerified());
        }
    }
}
