package io.github.lengsukq.opaldesk.daemon.plugin;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class PublicIpv6PluginPolicyTest {
    @Test public void acceptsBoundedPolicy() throws Exception {
        PublicIpv6PluginPolicy p = PublicIpv6PluginPolicy.fromLimits(new int[]{2,4,12000,60000,180000});
        assertEquals(2, p.pendingLimit);
        assertEquals(4, p.activeLimit);
        assertEquals(12000, p.initialDeadlineMs);
        assertEquals(60000, p.approvalDeadlineMs);
        assertEquals(180000, p.invitationTtlMs);
    }

    @Test public void rejectsExpandedLimitsAndMalformedData() {
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{5,8,15000,70000,300000}));
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{4,9,15000,70000,300000}));
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{4,8,16000,70000,300000}));
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{4,8,15000,71000,300000}));
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{4,8,15000,70000,300001}));
        assertThrows(IOException.class, () -> PublicIpv6PluginPolicy.fromLimits(new int[]{4,8,15000,70000,300000,1}));
    }
}
