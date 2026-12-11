package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import org.junit.Test;
import java.net.InetAddress;
import static org.junit.Assert.*;

public class PublicIpv6PolicyTest {
    @Test public void acceptsGlobalUnicastButNotLocalOrIpv4() throws Exception {
        assertTrue(PublicIpv6Policy.isGlobal(InetAddress.getByName("240e:1234::1")));
        for (String address : new String[]{"::", "::1", "fe80::1", "fd00::1", "ff02::1", "2001:db8::1", "192.168.1.1"}) {
            assertFalse(address, PublicIpv6Policy.isGlobal(InetAddress.getByName(address)));
        }
    }

    @Test public void comparesIpv6NetworkPrefixes() throws Exception {
        InetAddress a = InetAddress.getByName("240e:1234:5678:9abc::1");
        assertTrue(PublicIpv6Policy.samePrefix(a, InetAddress.getByName("240e:1234:5678:9abc::2"), 64));
        assertFalse(PublicIpv6Policy.samePrefix(a, InetAddress.getByName("240e:1234:5678:9abd::2"), 64));
        assertTrue(PublicIpv6Policy.samePrefix(a, InetAddress.getByName("240e:1234:5678:9abd::2"), 63));
        assertFalse(PublicIpv6Policy.samePrefix(a, InetAddress.getByName("240e:1234:5678:9abc::2"), 128));
        assertFalse(PublicIpv6Policy.samePrefix(a, a, 0));
    }

    @Test public void unknownGlobalPeerTopologyFailsClosed() throws Exception {
        assertTrue(PublicIpv6Policy.isOffLinkGlobalPeer(InetAddress.getByName("240e::1"), null));
        assertFalse(PublicIpv6Policy.isOffLinkGlobalPeer(InetAddress.getByName("192.168.1.1"), null));
        assertFalse(PublicIpv6Policy.isOffLinkGlobalPeer(InetAddress.getByName("fe80::1"), null));
    }

    @Test public void rateLimitGroupsRotatingPrivacyAddressesByPrefix() throws Exception {
        assertEquals(PublicIpv6Policy.rateLimitKey(InetAddress.getByName("240e:1234:5678:9abc::1")),
                PublicIpv6Policy.rateLimitKey(InetAddress.getByName("240e:1234:5678:9abc::ffff")));
        assertNotEquals(PublicIpv6Policy.rateLimitKey(InetAddress.getByName("240e:1234:5678:9abc::1")),
                PublicIpv6Policy.rateLimitKey(InetAddress.getByName("240e:1234:5678:9abd::1")));
    }

    @Test public void publicScopeIsExplicitAndUnknownScopeDefaultsToLan() {
        assertEquals(BridgeProtocol.TLS_BIND_SCOPE_PUBLIC_IPV6,
                BridgeProtocol.normalizeTlsBindScope(BridgeProtocol.TLS_BIND_SCOPE_PUBLIC_IPV6));
        assertEquals(BridgeProtocol.TLS_BIND_SCOPE_ALL, BridgeProtocol.normalizeTlsBindScope(99));
        assertEquals(BridgeProtocol.TLS_BIND_SCOPE_USB_TETHER_ONLY,
                BridgeProtocol.normalizeTlsBindScope(BridgeProtocol.TLS_BIND_SCOPE_USB_TETHER_ONLY));
    }
}
