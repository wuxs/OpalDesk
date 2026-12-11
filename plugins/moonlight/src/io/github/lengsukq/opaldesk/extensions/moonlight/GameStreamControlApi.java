package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * GameStream control-plane routing. Only certificate-pinned HTTPS callers may access
 * application and launch APIs. An absent stream backend never advertises a playable app.
 */
public final class GameStreamControlApi {
    public static final int HTTP_PORT = 47989;
    public static final int HTTPS_PORT = 47984;
    public static final int DESKTOP_APP_ID = 1;


    /** PEM from OpenSSL/Apple clients may include CRLF or a terminating C-string NUL. */
    static X509Certificate parseClientCertificate(byte[] bytes) throws java.security.cert.CertificateException {
        byte[] der = bytes;
        if (bytes.length > 0 && bytes[0] != 0x30) {
            String pem = new String(bytes, StandardCharsets.US_ASCII);
            int end = pem.length();
            while (end > 0 && (pem.charAt(end - 1) == 0 || Character.isWhitespace(pem.charAt(end - 1)))) end--;
            pem = pem.substring(0, end).trim();
            String begin = "-----BEGIN CERTIFICATE-----", finish = "-----END CERTIFICATE-----";
            if (!pem.startsWith(begin) || !pem.endsWith(finish))
                throw new java.security.cert.CertificateException("Invalid PEM");
            String body = pem.substring(begin.length(), pem.length() - finish.length())
                    .replaceAll("[\\r\\n\\t ]", "");
            try { der = Base64.getDecoder().decode(body); }
            catch (IllegalArgumentException invalid) { throw new java.security.cert.CertificateException("Invalid PEM encoding", invalid); }
        }
        ByteArrayInputStream input = new ByteArrayInputStream(der);
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(input);
        if (input.available() != 0) throw new java.security.cert.CertificateException("Unexpected certificate data");
        return cert;
    }

    private final GameStreamPairingCoordinator pairing;
    private final GameStreamTrustStore trust;
    private final String hostname;
    private final String hostId;
    private final String certHex;
    private final MoonlightControlPlane.DesktopBackend desktop;

    public GameStreamControlApi(SelfSignedCertGenerator.ServerIdentity identity,
            GameStreamPairingCoordinator pairing, GameStreamTrustStore trust, String hostname)
            throws Exception {
        this(identity, pairing, trust, hostname, null);
    }

    public GameStreamControlApi(SelfSignedCertGenerator.ServerIdentity identity,
            GameStreamPairingCoordinator pairing, GameStreamTrustStore trust, String hostname,
            MoonlightControlPlane.DesktopBackend desktop) throws Exception {
        this.desktop = desktop;
        this.pairing = Objects.requireNonNull(pairing);
        this.trust = Objects.requireNonNull(trust);
        this.hostname = hostname == null || hostname.isEmpty() ? "OpalDesk" : hostname;
        this.hostId = UUID.nameUUIDFromBytes(identity.certificate.getEncoded()).toString();
        String pem = "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(identity.certificate.getEncoded())
                + "\n-----END CERTIFICATE-----\n";
        this.certHex = hex(pem.getBytes(StandardCharsets.US_ASCII));
    }

    public String handle(String path, Map<String, String> query, String peerAddress,
            String localAddress, int httpPort, int httpsPort, X509Certificate tlsPeer) {
        boolean paired = tlsPeer != null && trust.isTrusted(tlsPeer);
        if (tlsPeer != null && !paired) return error(401, "Unpaired client");
        try {
            if ("/serverinfo".equals(path)) {
                return ok(tag("hostname", hostname) + tag("uniqueid", hostId)
                        + tag("appversion", "7.1.431.-1") + tag("GfeVersion", "3.23.0.74")
                        + tag("LocalIP", localAddress) + tag("ExternalPort", Integer.toString(httpPort))
                        + tag("HttpsPort", Integer.toString(httpsPort))
                        + tag("mac", "00:00:00:00:00:00")
                        + tag("PairStatus", paired ? "1" : "0")
                        + tag("currentgame", desktop != null && desktop.active() ? "1" : "0")
                        + tag("state", desktop != null && desktop.active() ? "SUNSHINE_SERVER_BUSY" : "SUNSHINE_SERVER_FREE")
                        + tag("ServerCodecModeSupport", Integer.toString(desktop == null ? 1 : desktop.codecSupport()))
                        + tag("MaxLumaPixelsHEVC", Integer.toString(desktop == null ? 0 : desktop.hevcPixels())));
            }
            if ("/pair".equals(path)) {
                if (paired) {
                    return "pairchallenge".equals(query.get("phrase"))
                            ? paired(true, "") : error(400, "Invalid secure pairing phase");
                }
                return pair(query, peerAddress);
            }
            if ("/unpair".equals(path) && !paired) {
                pairing.cancelPending(peerAddress, query.get("uniqueid"));
                return paired(false, "");
            }
            if (!paired) return error(401, "Unpaired client");
            if ("/applist".equals(path)) {
                return ok(desktop == null ? "" : "<App>" + tag("AppTitle", "OpalDesk DeX")
                        + tag("ID", "1") + tag("IsHdrSupported", "0") + "</App>");
            }
            if ("/launch".equals(path) || "/resume".equals(path)) {
                if (desktop == null) return error(503, "Desktop streaming backend unavailable");
                boolean resume = "/resume".equals(path);
                if (!resume && !"1".equals(query.get("appid"))) return error(404, "Unknown application");
                byte[] key = unhex(query.get("rikey"), 16);
                try {
                    String rawId = query.get("rikeyid");
                    if (key.length != 16 || rawId == null || !rawId.matches("-?[0-9]{1,10}"))
                        return error(400, "Invalid session key");
                    long id = Long.parseLong(rawId);
                    if (id < Integer.MIN_VALUE || id > 0xffffffffL) return error(400, "Invalid session key ID");
                    String fingerprint = GameStreamTrustStore.fingerprint(tlsPeer);
                    String url = resume ? desktop.resume(peerAddress, fingerprint, key, (int)id)
                            : desktop.launch(peerAddress, fingerprint, key, (int)id);
                    return url == null ? error(503, "Desktop busy or unavailable")
                            : ok(tag(resume ? "resume" : "gamesession", "1") + tag("sessionUrl0", url));
                } finally {
                    java.util.Arrays.fill(key, (byte)0);
                }
            }
            if ("/cancel".equals(path)) {
                if (desktop == null) return error(503, "Desktop streaming backend unavailable");
                return desktop.cancel(GameStreamTrustStore.fingerprint(tlsPeer))
                        ? ok(tag("cancel", "1")) : error(403, "Session belongs to another client");
            }
            return error(404, "Unknown endpoint");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return error(503, "Pairing interrupted");
        } catch (Exception failure) {
            if ("/pair".equals(path)) {
                String stage = query.containsKey("clientchallenge") ? "challenge"
                        : query.containsKey("serverchallengeresp") ? "response"
                        : query.containsKey("clientpairingsecret") ? "proof" : "certificate";
                System.err.println("OPALDESK_GAMESTREAM_PAIR_FAILED stage=" + stage
                        + " error=" + failure.getClass().getSimpleName());
                return error(400, failure instanceof java.security.cert.CertificateException
                        ? "Invalid client certificate; update Moonlight or check device time"
                        : "Pairing request invalid or expired; retry on OpalDesk");
            }
            return error(400, "Invalid request");
        }
    }

    private String pair(Map<String, String> query, String peer) throws Exception {
        String clientId = query.get("uniqueid");
        int stages = (query.containsKey("phrase") ? 1 : 0)
                + (query.containsKey("clientchallenge") ? 1 : 0)
                + (query.containsKey("serverchallengeresp") ? 1 : 0)
                + (query.containsKey("clientpairingsecret") ? 1 : 0);
        if (stages != 1) return paired(false, "");
        if ("getservercert".equals(query.get("phrase"))) {
            String rawCert = query.get("clientcert");
            String rawSalt = query.get("salt");
            System.out.println("OPALDESK_GAMESTREAM_PAIR_REQUEST certChars=" + size(rawCert)
                    + " saltChars=" + size(rawSalt) + " idChars=" + size(clientId));
            byte[] certBytes;
            try {
                certBytes = decodeCertificateParameter(rawCert);
            } catch (IllegalArgumentException invalid) {
                System.err.println("OPALDESK_GAMESTREAM_PAIR_INVALID field=clientcert");
                return error(400, "Invalid clientcert encoding");
            }
            byte[] salt;
            try {
                salt = decodePairingSalt(rawSalt);
            } catch (IllegalArgumentException invalid) {
                System.err.println("OPALDESK_GAMESTREAM_PAIR_INVALID field=salt");
                return error(400, "Invalid pairing salt (expected 16 bytes)");
            }
            X509Certificate cert;
            try {
                cert = parseClientCertificate(certBytes);
                GameStreamTrustStore.validateClientCertificate(cert);
            } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
                System.err.println("OPALDESK_GAMESTREAM_PAIR_INVALID field=certificate error="
                        + invalid.getClass().getSimpleName());
                return error(400, "Invalid client certificate; check Moonlight version and device time");
            }
            MoonlightControlPlane.Request request;
            try {
                request = pairing.request(peer, clientId, salt, cert);
            } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
                System.err.println("OPALDESK_GAMESTREAM_PAIR_INVALID field=transaction error="
                        + invalid.getClass().getSimpleName());
                return error(400, "Pairing transaction unavailable; retry after closing previous request");
            }
            boolean approved = pairing.awaitApproval(request.requestId);
            if (!approved) {
                System.err.println("OPALDESK_GAMESTREAM_PAIR_NOT_APPROVED");
                return error(403, "Pairing not approved on OpalDesk; retry and enter the four-digit PIN");
            }
            return paired(true, tag("plaincert", certHex));
        }
        if (query.containsKey("clientchallenge")) {
            return paired(true, tag("challengeresponse",
                    hex(pairing.challenge(peer, clientId, unhex(query.get("clientchallenge"), 16)))));
        }
        if (query.containsKey("serverchallengeresp")) {
            return paired(true, tag("pairingsecret",
                    hex(pairing.respond(peer, clientId, unhex(query.get("serverchallengeresp"), 32)))));
        }
        if (query.containsKey("clientpairingsecret")) {
            return paired(pairing.finish(peer, clientId, unhex(query.get("clientpairingsecret"), 528)), "");
        }
        return paired(false, "");
    }

    private static int size(String value) { return value == null ? -1 : value.length(); }

    /** GameStream uses a 16-byte salt prefix. Longer client encodings are valid. */
    static byte[] decodePairingSalt(String value) {
        if (value == null) throw new IllegalArgumentException("Missing salt");
        String encoded = value.trim();
        if (encoded.length() < 32 || encoded.length() > 128
                || (encoded.length() & 1) != 0 || !encoded.matches("[0-9a-fA-F]+")) {
            throw new IllegalArgumentException("Invalid salt encoding");
        }
        return unhex(encoded.substring(0, 32), 16);
    }

    /** Accept canonical hex as well as explicitly delimited PEM and whitespace-separated hex.
     * Certificate parsing and the PIN/private-key proof remain mandatory. */
    static byte[] decodeCertificateParameter(String value) {
        if (value == null || value.length() > 16384) throw new IllegalArgumentException("Invalid certificate size");
        String trimmed = value.trim();
        if (trimmed.startsWith("-----BEGIN CERTIFICATE-----")) {
            byte[] bytes = trimmed.getBytes(StandardCharsets.US_ASCII);
            if (bytes.length > 8192) throw new IllegalArgumentException("Invalid certificate size");
            return bytes;
        }
        String compact = trimmed.replaceAll("[\\r\\n\\t ]", "");
        return unhex(compact, 8192);
    }

    private static String paired(boolean success, String extra) {
        return ok(tag("paired", success ? "1" : "0") + extra);
    }

    static String ok(String contents) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><root status_code=\"200\">" + contents + "</root>";
    }

    static String error(int status, String message) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><root status_code=\"" + status
                + "\" status_message=\"" + escape(message) + "\"/>";
    }

    static String tag(String name, String value) {
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    private static String escape(String input) {
        if (input == null) return "";
        return input.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte b : data) out.append(Character.forDigit((b & 0xff) >>> 4, 16))
                .append(Character.forDigit(b & 15, 16));
        return out.toString();
    }

    static byte[] unhex(String data, int maxBytes) {
        if (data == null || data.isEmpty() || (data.length() & 1) != 0 || data.length() > maxBytes * 2) {
            throw new IllegalArgumentException("Invalid hex length");
        }
        byte[] out = new byte[data.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int a = Character.digit(data.charAt(2 * i), 16);
            int b = Character.digit(data.charAt(2 * i + 1), 16);
            if (a < 0 || b < 0) throw new IllegalArgumentException("Invalid hex");
            out[i] = (byte) ((a << 4) | b);
        }
        return out;
    }
}
