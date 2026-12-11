package io.github.lengsukq.opaldesk.daemon.input;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Native association lifecycle. No Android dependencies, so races can be tested on the JVM. */
final class BetaPeripheralBinding {
    enum Phase { BINDING, BOUND, RELEASING }
    enum Observation { TARGET, BASELINE, OTHER, UNKNOWN }
    static final long VERIFY_MS = 1200L;
    static final long SETTLE_MS = 300L;
    static final long RETRY_MS = 2000L;

    final String descriptor;
    final int displayId;
    final String uniqueId;
    final int baseline;
    Phase phase = Phase.BINDING;
    long deadline;
    long settledSince = -1L;
    boolean removalSent;

    BetaPeripheralBinding(String descriptor, int displayId, String uniqueId, int baseline, long now) {
        this.descriptor = descriptor;
        this.displayId = displayId;
        this.uniqueId = uniqueId;
        this.baseline = baseline;
        this.deadline = now + VERIFY_MS;
    }

    boolean matches(int id, String uid) {
        return displayId == id && uniqueId.equals(uid);
    }

    Observation observe(Integer actual, String actualUid) {
        if (actual == null) return Observation.UNKNOWN;
        if (actual == displayId && uniqueId.equals(actualUid)) return Observation.TARGET;
        if (actual == baseline || actual <= 0) return Observation.BASELINE;
        return Observation.OTHER;
    }

    void beginRelease(long now) {
        if (phase == Phase.RELEASING) return;
        phase = Phase.RELEASING;
        deadline = now + VERIFY_MS;
        settledSince = -1L;
        removalSent = false;
    }

    boolean releaseSettled(Observation observation, boolean disconnected, long now) {
        if (!removalSent) return false;
        if (observation != Observation.BASELINE && !disconnected) {
            settledSince = -1L;
            return false;
        }
        if (settledSince < 0L) settledSince = now;
        return now - settledSince >= SETTLE_MS;
    }

    String journalLine() {
        return descriptor + "\t" + displayId + "\t" + baseline + "\t"
                + Base64.getUrlEncoder().withoutPadding().encodeToString(uniqueId.getBytes(StandardCharsets.UTF_8));
    }

    static BetaPeripheralBinding parse(String line, long now) {
        try {
            String[] parts = line.split("\t", -1);
            if (parts.length != 4 || !BetaPeripheralPolicy.validDescriptor(parts[0])) return null;
            int id = Integer.parseInt(parts[1]);
            int baseline = Integer.parseInt(parts[2]);
            String uid = new String(Base64.getUrlDecoder().decode(parts[3]), StandardCharsets.UTF_8);
            if (id <= 0 || baseline > 0 || uid.isEmpty() || uid.length() > 1024) return null;
            return new BetaPeripheralBinding(parts[0], id, uid, baseline, now);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
