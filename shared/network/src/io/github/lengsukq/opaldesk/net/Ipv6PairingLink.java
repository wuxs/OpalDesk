package io.github.lengsukq.opaldesk.net;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/** Strict, versioned pairing URI; contains no permanent authorization token. */
public final class Ipv6PairingLink {
    public final String host;
    public final int port;
    public final String fingerprint;
    public final String invitation;

    private Ipv6PairingLink(String host, int port, String fingerprint, String invitation) {
        this.host = host;
        this.port = port;
        this.fingerprint = fingerprint;
        this.invitation = invitation;
    }

    public static String normalizeFingerprint(String value) {
        return value == null ? "" : value.replace(":", "").trim().toLowerCase(Locale.ROOT);
    }

    public static String normalizeHost(String value) {
        if (value == null) return "";
        String host = value.trim();
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        if (host.indexOf(':') >= 0 && host.matches("[0-9a-fA-F:]+")) {
            try {
                InetAddress address = InetAddress.getByName(host);
                if (address instanceof Inet6Address) return address.getHostAddress().split("%", 2)[0];
            } catch (Exception ignored) {}
        }
        return host.toLowerCase(Locale.ROOT);
    }

    /** Numeric addresses only: no DNS or network work on the UI thread. */
    public static boolean isLocalNumericAddress(String value) {
        String host = normalizeHost(value);
        // A hexadecimal-looking hostname (e.g. cafe.face) is not a numeric literal.
        if (host.indexOf(':') >= 0) {
            if (!host.matches("[0-9a-f:]+(?:%[0-9a-z_.-]+)?")) return false;
        } else if (!host.matches("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}")) return false;
        try {
            InetAddress address = InetAddress.getByName(host);
            if (address.isLoopbackAddress() || address.isAnyLocalAddress()) return true;
            return java.net.NetworkInterface.getByInetAddress(address) != null;
        } catch (Exception ignored) { return false; }
    }

    public static String formatEndpoint(String host, int port) {
        String clean = normalizeHost(host);
        return (clean.indexOf(':') >= 0 ? "[" + clean + "]" : clean) + ":" + port;
    }

    public boolean isDomain() { return host.indexOf(':') < 0; }

    private static boolean validDomain(String host) {
        if (host.length() > 253 || host.length() < 3 || !host.contains(".")) return false;
        String[] labels = host.split("\\.", -1);
        for (String label : labels) {
            if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) return false;
        }
        return !labels[labels.length - 1].matches("[0-9]+");
    }

    /** Version 2 is a DNS alias, not a legacy literal invitation; never resolve it while parsing a QR. */
    public static String buildDomain(String host, int port, String fingerprint, String invitation) {
        String domain = normalizeHost(host);
        if (!validDomain(domain)) return "";
        String value = "opalcast://" + formatEndpoint(domain, port) + "/pair?v=2&fp="
                + normalizeFingerprint(fingerprint) + "&invite=" + invitation;
        return parse(value) == null ? "" : value;
    }

    public static String build(String host, int port, String fingerprint, String invitation) {
        String value = "opalcast://" + formatEndpoint(host, port) + "/pair?v=1&fp="
                + normalizeFingerprint(fingerprint) + "&invite=" + invitation;
        return parse(value) == null ? "" : value;
    }

    public static Ipv6PairingLink parse(String raw) {
        if (raw == null || raw.length() > 271) return null;
        try {
            URI uri = new URI(raw.trim());
            if (!"opalcast".equals(uri.getScheme()) || !"/pair".equals(uri.getPath())
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getPort() < 1024
                    || uri.getPort() > 65535 || uri.getHost() == null) return null;
            String host = normalizeHost(uri.getHost());
            String query = uri.getRawQuery();
            if (query == null) return null;
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("v=([12])&fp=([0-9a-f]{64})&invite=([0-9a-f]{32})").matcher(query);
            if (!m.matches()) return null;
            if ("1".equals(m.group(1))) {
                if (!host.matches("[0-9a-f:]+") || !host.contains(":")) return null;
                InetAddress address = InetAddress.getByName(host);
                if (!(address instanceof Inet6Address) || (address.getAddress()[0] & 0xe0) != 0x20) return null;
            } else if (!validDomain(host)) return null;
            return new Ipv6PairingLink(host, uri.getPort(), m.group(2), m.group(3));
        } catch (Exception ignored) { return null; }
    }
}
