package io.github.lengsukq.opaldesk.daemon.stream;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;

/** Native IPv6 only; no VPN, routing changes, or third-party network core. */
public final class PublicIpv6Policy {
    private PublicIpv6Policy() {}

    public static boolean isGlobal(InetAddress address) {
        if (!(address instanceof Inet6Address)) return false;
        byte[] bytes = address.getAddress();
        // Global unicast 2000::/3, excluding documentation addresses.
        return (bytes[0] & 0xe0) == 0x20
                && !(bytes[0] == 0x20 && bytes[1] == 0x01
                && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8);
    }

    static boolean samePrefix(InetAddress a, InetAddress b, int bits) {
        if (!(a instanceof Inet6Address) || !(b instanceof Inet6Address)
                || bits <= 0 || bits > 128) return false;
        byte[] x = a.getAddress(), y = b.getAddress();
        for (int i = 0; i < bits / 8; i++) if (x[i] != y[i]) return false;
        int remaining = bits % 8;
        return remaining == 0 || ((x[bits / 8] ^ y[bits / 8]) & (0xff << (8 - remaining))) == 0;
    }

    static boolean isOffLinkGlobalPeer(InetAddress peer, InetAddress local) {
        if (!(peer instanceof Inet6Address) || peer.isLoopbackAddress() || peer.isLinkLocalAddress()) return false;
        if (!isGlobal(peer) && !isGlobal(local)) return false;
        if (local instanceof Inet6Address) {
            try {
                NetworkInterface nic = NetworkInterface.getByInetAddress(local);
                if (nic != null) {
                    for (InterfaceAddress addr : nic.getInterfaceAddresses()) {
                        if (local.equals(addr.getAddress()) && samePrefix(peer, local, addr.getNetworkPrefixLength())) {
                            return false;
                        }
                    }
                }
            } catch (SocketException | SecurityException ignored) {
                // Unknown topology must fail closed.
            }
        }
        return true;
    }

    static String rateLimitKey(InetAddress peer) {
        if (!(peer instanceof Inet6Address)) return peer == null ? "unknown" : peer.getHostAddress();
        byte[] bytes = peer.getAddress();
        StringBuilder prefix = new StringBuilder("ipv6:");
        for (int i = 0; i < 8; i++) prefix.append(String.format(java.util.Locale.ROOT, "%02x", bytes[i] & 0xff));
        return prefix.toString();
    }

    public static String detectAddress() {
        return io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime.ipv6Address();
    }
}
