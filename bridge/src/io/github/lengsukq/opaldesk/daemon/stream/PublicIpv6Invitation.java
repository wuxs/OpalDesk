package io.github.lengsukq.opaldesk.daemon.stream;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.function.LongSupplier;

/** Short-lived single-use pairing invitation, never an authorization token. */
final class PublicIpv6Invitation {
    private static final long TTL_MS = 300_000L;
    private final SecureRandom random;
    private final LongSupplier clock;
    private String code = "";
    private long expiresAt;

    PublicIpv6Invitation() { this(new SecureRandom(), () -> System.nanoTime() / 1_000_000L); }
    PublicIpv6Invitation(SecureRandom random, LongSupplier clock) {
        this.random = random;
        this.clock = clock;
    }

    synchronized String current() {
        return current(TTL_MS);
    }

    synchronized String current(long ttlMs) {
        if (code.isEmpty() || clock.getAsLong() >= expiresAt) {
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            StringBuilder hex = new StringBuilder(32);
            for (byte value : bytes) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            code = hex.toString();
            expiresAt = clock.getAsLong() + Math.min(TTL_MS, Math.max(1000L, ttlMs));
        }
        return code;
    }

    synchronized boolean consume(String candidate) {
        if (candidate == null || candidate.length() != 32 || code.isEmpty() || clock.getAsLong() >= expiresAt) return false;
        if (!MessageDigest.isEqual(code.getBytes(StandardCharsets.US_ASCII),
                candidate.getBytes(StandardCharsets.US_ASCII))) return false;
        clear();
        return true;
    }

    synchronized void clear() { code = ""; expiresAt = 0L; }
}
