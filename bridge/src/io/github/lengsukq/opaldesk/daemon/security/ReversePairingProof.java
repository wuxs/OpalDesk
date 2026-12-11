package io.github.lengsukq.opaldesk.daemon.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Proof of possession of the one-time QR secret, bound to an actual pending connection. */
public final class ReversePairingProof {
    private ReversePairingProof() {}

    public static String digestFromHello(String pin, String serverFingerprint) {
        if (pin == null) return "";
        if (pin.matches("reverse:[0-9a-f]{64}")) return pin.substring(8);
        String fp = serverFingerprint == null ? "" : serverFingerprint.replace(":", "").toLowerCase(java.util.Locale.ROOT);
        if (pin.matches("reverse-pinned:[0-9a-f]{64}") && fp.matches("[0-9a-f]{64}")) {
            return pin.substring(15) + ":" + fp;
        }
        return "";
    }

    static boolean isCommitment(String expected) {
        return expected != null && expected.matches("[0-9a-f]{64}(?::[0-9a-f]{64})?");
    }

    static boolean matches(String expected, String proof) {
        if (!isCommitment(expected) || proof == null || !proof.matches("[0-9a-f]{32}")) return false;
        try {
            String[] parts = expected.split(":", 2);
            String material = parts.length == 2 ? proof + ":" + parts[1] : proof;
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.US_ASCII));
            StringBuilder hex = new StringBuilder(64);
            for (byte v : hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", v & 255));
            return MessageDigest.isEqual(parts[0].getBytes(StandardCharsets.US_ASCII),
                    hex.toString().getBytes(StandardCharsets.US_ASCII));
        } catch (Exception ignored) { return false; }
    }
}
