package io.github.lengsukq.opaldesk.daemon.security;

import org.junit.Test;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import static org.junit.Assert.*;

public class ReversePairingProofTest {
    private static final String SECRET = "abcdabcdabcdabcdabcdabcdabcdabcd";
    private static final String WRONG = "11111111111111111111111111111111";

    private static String hexDigest(String material) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.US_ASCII));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }

    @Test public void nativeProofRequiresExactServerFingerprint() throws Exception {
        String fp = "ab".repeat(32);
        String pin = "reverse-pinned:" + hexDigest(SECRET + ":" + fp);
        assertTrue(ReversePairingProof.matches(ReversePairingProof.digestFromHello(pin, fp), SECRET));
        assertFalse(ReversePairingProof.matches(ReversePairingProof.digestFromHello(pin, "cd".repeat(32)), SECRET));
        assertFalse(ReversePairingProof.matches(ReversePairingProof.digestFromHello(pin, fp), WRONG));
        assertEquals("", ReversePairingProof.digestFromHello("reverse:bad", fp));
    }

    @Test public void scanRequiredAndReplayRejectedWithoutDisturbingNormalRequests() throws Exception {
        for (int choice : new int[]{PairingApprovalCoordinator.DECISION_APPROVE_ONCE,
                                    PairingApprovalCoordinator.DECISION_APPROVE_PERMANENT}) {
            PairingApprovalCoordinator coordinator = new PairingApprovalCoordinator();
            CountDownLatch registered = new CountDownLatch(1);
            coordinator.setChangeListener(req -> registered.countDown());
            AtomicInteger result = new AtomicInteger(-99);
            String digest = hexDigest(SECRET);
            Thread waiting = new Thread(() -> result.set(coordinator.requestAndAwait("pc", "Desktop", "240e::1", 5000L, digest)));
            waiting.start();
            try {
                assertTrue(registered.await(2, TimeUnit.SECONDS));
                assertNull(coordinator.getActivePendingRequest());
                assertEquals("", coordinator.findReverseRequestJson(WRONG));
                String json = coordinator.findReverseRequestJson(SECRET);
                assertTrue(json.contains("\"qrProofRequired\":1"));
                java.util.regex.Matcher id = Pattern.compile("\"requestId\":\"([0-9a-f]+)\"").matcher(json);
                assertTrue(id.find());
                String requestId = id.group(1);
                assertFalse(coordinator.respond(requestId, choice));
                assertFalse(coordinator.respond(requestId, choice, WRONG));
                assertTrue(coordinator.respond(requestId, choice, SECRET));
                waiting.join(2000L);
                assertEquals(choice, result.get());
                assertEquals("", coordinator.findReverseRequestJson(SECRET));
                assertFalse(coordinator.respond(requestId, choice, SECRET));
                assertEquals(PairingApprovalCoordinator.DECISION_BUSY,
                        coordinator.requestAndAwait("pc", "Desktop", "240e::1", 5000L, digest));
            } finally {
                coordinator.cancelAll();
                waiting.join(2000L);
            }
        }
    }

    @Test public void expiredRequestsCannotBeApproved() throws Exception {
        AtomicLong now = new AtomicLong(1000);
        PairingApprovalCoordinator coordinator = new PairingApprovalCoordinator(now::get, new SecureRandom());
        CountDownLatch registered = new CountDownLatch(1);
        coordinator.setChangeListener(req -> registered.countDown());
        String digest = hexDigest(SECRET);
        Thread waiting = new Thread(() -> coordinator.requestAndAwait("pc", "Desktop", "240e::1", 5000L, digest));
        waiting.start();
        try {
            assertTrue(registered.await(2, TimeUnit.SECONDS));
            String json = coordinator.findReverseRequestJson(SECRET);
            java.util.regex.Matcher id = Pattern.compile("\"requestId\":\"([0-9a-f]+)\"").matcher(json);
            assertTrue(id.find());
            now.set(7000L);
            assertEquals("", coordinator.findReverseRequestJson(SECRET));
            assertFalse(coordinator.respond(id.group(1), PairingApprovalCoordinator.DECISION_APPROVE_PERMANENT, SECRET));
        } finally { coordinator.cancelAll(); waiting.join(2000L); }
    }
}
