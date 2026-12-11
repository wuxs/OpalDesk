package io.github.lengsukq.opaldesk.net;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Locale;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;

/** Prevents sending bearer credentials to an unpinned public IPv6 TLS endpoint. */
public final class Ipv6TlsPinStore {
    private Ipv6TlsPinStore() {}
    private static Ipv6PairingLink staged;
    private static long expiresAt;

    public static synchronized void stageInvite(Ipv6PairingLink link) {
        staged = link;
        expiresAt = android.os.SystemClock.elapsedRealtime() + 300_000L;
    }

    private static synchronized Ipv6PairingLink inviteFor(String host, int port) {
        if (staged != null && android.os.SystemClock.elapsedRealtime() >= expiresAt) staged = null;
        return staged != null && staged.host.equals(Ipv6PairingLink.normalizeHost(host)) && staged.port == port ? staged : null;
    }

    public static String invitationFor(String host, SSLSocket socket, String fingerprint) {
        Ipv6PairingLink link = inviteFor(host, socket.getPort());
        return link != null && link.fingerprint.equals(normalize(fingerprint)) ? link.invitation : "";
    }

    private static String hostKey(String host) { return "host:" + Ipv6PairingLink.normalizeHost(host); }

    private static SharedPreferences prefs(Context context) {
        return context == null ? null : context.getApplicationContext()
                .getSharedPreferences("opalcast_ipv6_tls_pins", Context.MODE_PRIVATE);
    }

    private static String domainKey(String host) { return "ipv6-domain:" + Ipv6PairingLink.normalizeHost(host); }

    private static boolean requiresGlobalIpv6(Context context, String host, int port) {
        Ipv6PairingLink invite = inviteFor(host, port);
        SharedPreferences store = prefs(context);
        return (invite != null && invite.isDomain()) || (store != null && store.getBoolean(domainKey(host), false));
    }

    /** Resolve only QR-enrolled DDNS names to GUA IPv6, without changing legacy host resolution. */
    public static java.net.InetSocketAddress resolveEnrolledDomainEndpoint(Context context, String host, int port) throws java.net.UnknownHostException {
        if (!requiresGlobalIpv6(context, host, port)) return null;
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (!isGlobal(address)) continue;
            try {
                if (java.net.NetworkInterface.getByInetAddress(address) == null) {
                    return new java.net.InetSocketAddress(address, port);
                }
            } catch (java.net.SocketException ignored) { }
        }
        throw new java.net.UnknownHostException("No non-local public IPv6 address for enrolled DDNS host");
    }

    private static boolean isGlobal(InetAddress address) {
        return address instanceof Inet6Address && (address.getAddress()[0] & 0xe0) == 0x20;
    }

    private static boolean onLink(SSLSocket socket) {
        InetAddress local = socket.getLocalAddress(), peer = socket.getInetAddress();
        if (!(local instanceof Inet6Address) || !(peer instanceof Inet6Address)) return false;
        try {
            NetworkInterface nic = NetworkInterface.getByInetAddress(local);
            if (nic == null) return false;
            for (InterfaceAddress address : nic.getInterfaceAddresses()) {
                if (!local.equals(address.getAddress())) continue;
                int bits = address.getNetworkPrefixLength();
                if (bits <= 0 || bits > 128) continue;
                byte[] a = local.getAddress(), b = peer.getAddress();
                boolean match = true;
                for (int i = 0; i < bits; i++) {
                    if (((a[i / 8] ^ b[i / 8]) & (0x80 >>> (i % 8))) != 0) {
                        match = false;
                        break;
                    }
                }
                if (match) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static String normalize(String fingerprint) {
        return fingerprint == null ? "" : fingerprint.replace(":", "").trim().toLowerCase(Locale.ROOT);
    }

    public static String validateBeforeAuth(Context context, String host, SSLSocket socket,
                                            String fingerprint, String token) throws SSLHandshakeException {
        SharedPreferences store = prefs(context);
        String actual = normalize(fingerprint);
        Ipv6PairingLink invite = inviteFor(host, socket.getPort());
        String pinned = store == null ? "" : store.getString(hostKey(host), store.getString(host.trim(), ""));
        if (requiresGlobalIpv6(context, host, socket.getPort()) && !isGlobal(socket.getInetAddress())) {
            throw new SSLHandshakeException("DDNS pairing requires a public IPv6 address");
        }
        if (invite == null && pinned.isEmpty() && !isGlobal(socket.getInetAddress())) return token;
        if (store == null || !actual.matches("[0-9a-f]{64}")) {
            throw new SSLHandshakeException("Public IPv6 requires certificate verification");
        }
        String expected = invite == null ? pinned : invite.fingerprint;
        if (expected.isEmpty()) {
            if (!onLink(socket)) throw new SSLHandshakeException("Scan the host IPv6 pairing QR code first");
            // Never send old credentials to a first-use, unverified endpoint. Host must approve again.
            return "";
        }
        if (!expected.equals(actual)) throw new SSLHandshakeException("IPv6 certificate mismatch. Scan the host QR code again.");
        String known = store.getString("token:" + actual, "");
        return !known.isEmpty() ? known : pinned.equals(actual) ? token : "";
    }

    public static synchronized void rememberAfterApproval(Context context, String host, SSLSocket socket,
            String fingerprint, String token, boolean permanent) {
        Ipv6PairingLink invite = inviteFor(host, socket.getPort());
        SharedPreferences store = prefs(context);
        String actual = normalize(fingerprint);
        if (store != null && permanent && actual.matches("[0-9a-f]{64}")
                && (invite != null && invite.fingerprint.equals(actual)
                    || isGlobal(socket.getInetAddress()) && onLink(socket)
                    || actual.equals(store.getString(hostKey(host), store.getString(host.trim(), ""))))) {
            SharedPreferences.Editor editor = store.edit().putString(hostKey(host), actual);
            if (invite != null && invite.isDomain()) editor.putBoolean(domainKey(host), true);
            if (token != null && !token.isEmpty()) editor.putString("token:" + actual, token);
            editor.apply();
        }
        if (invite != null) staged = null;
    }

    public static void forget(Context context, String host) {
        SharedPreferences store = prefs(context);
        if (store != null) {
            String fp = store.getString(hostKey(host), store.getString(host.trim(), ""));
            SharedPreferences.Editor editor = store.edit().remove(host.trim()).remove(hostKey(host)).remove(domainKey(host));
            if (!fp.isEmpty()) editor.remove("token:" + fp);
            editor.apply();
        }
    }

    public static synchronized void forgetAll(Context context) {
        SharedPreferences store = prefs(context);
        if (store != null) store.edit().clear().apply();
        staged = null;
    }
}
