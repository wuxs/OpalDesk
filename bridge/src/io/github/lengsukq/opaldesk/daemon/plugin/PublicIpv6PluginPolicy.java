package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.IOException;

/**
 * Declarative public-access extension. Host authentication and hard upper bounds
 * are deliberately non-overridable by a downloaded policy.
 */
public final class PublicIpv6PluginPolicy {
    public static final PublicIpv6PluginPolicy HOST_LIMITS = new PublicIpv6PluginPolicy(4, 8, 15000, 70000, 300000);
    public final int pendingLimit, activeLimit, initialDeadlineMs, approvalDeadlineMs, invitationTtlMs;

    private PublicIpv6PluginPolicy(int pending, int active, int initial, int approval, int ttl) {
        pendingLimit = pending;
        activeLimit = active;
        initialDeadlineMs = initial;
        approvalDeadlineMs = approval;
        invitationTtlMs = ttl;
    }

    public static PublicIpv6PluginPolicy fromLimits(int[] limits) throws IOException {
        if (limits == null || limits.length != 5) throw new IOException("Invalid IPv6 plugin limits");
        int[] values = limits.clone();
        return new PublicIpv6PluginPolicy(
                bounded(Integer.toString(values[0]), 1, HOST_LIMITS.pendingLimit),
                bounded(Integer.toString(values[1]), 1, HOST_LIMITS.activeLimit),
                bounded(Integer.toString(values[2]), 1000, HOST_LIMITS.initialDeadlineMs),
                bounded(Integer.toString(values[3]), values[2], HOST_LIMITS.approvalDeadlineMs),
                bounded(Integer.toString(values[4]), 1000, HOST_LIMITS.invitationTtlMs));
    }

    private static int bounded(String raw, int min, int max) throws IOException {
        int value = Integer.parseInt(raw);
        if (value < min || value > max) throw new IOException("Public IPv6 policy exceeds host bounds");
        return value;
    }
}
