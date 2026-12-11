package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.util.AtomicFiles;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.net.ssl.X509TrustManager;

/** Dedicated persistent GameStream certificate pins. Never accepts an ID or IP as authentication. */
public final class GameStreamTrustStore implements X509TrustManager {
    private static final int MAX_PINS = 64;
    private static final String HEADER = "opaldesk-gamestream-pins-v1";
    private final File file;
    private Set<String> pins;
    private final java.util.Map<String,X509Certificate> issuerHints = new java.util.LinkedHashMap<>();

    public GameStreamTrustStore(File file) throws IOException {
        if (file == null) throw new IllegalArgumentException("Missing pin store");
        this.file = file;
        pins = new LinkedHashSet<>();
        if (!file.exists()) return;
        if (!file.isFile() || file.length() > 8192) throw new IOException("Invalid GameStream pin store");
        java.util.List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.US_ASCII);
        if (lines.isEmpty() || !HEADER.equals(lines.get(0))) throw new IOException("Invalid GameStream pin store");
        for (int i = 1; i < lines.size(); i++) {
            String pin = lines.get(i);
            if (!pin.matches("[0-9a-f]{64}") || !pins.add(pin) || pins.size() > MAX_PINS) {
                throw new IOException("Invalid GameStream certificate pin");
            }
        }
        loadIssuerHints();
    }

    // Optional public-certificate cache for TLS CertificateRequest CA hints.
    // The existing pin file remains the sole authority, including after downgrade.
    private File hintsFile() { return new File(file.getPath() + ".issuers"); }

    private void loadIssuerHints() {
        File hints = hintsFile();
        if (!hints.isFile() || hints.length() > 1_048_576) return;
        try {
            java.util.List<String> lines = Files.readAllLines(hints.toPath(), StandardCharsets.US_ASCII);
            if (lines.size() > MAX_PINS) return;
            for (String line : lines) {
                byte[] der = java.util.Base64.getDecoder().decode(line);
                if (der.length > 8192) continue;
                X509Certificate cert = GameStreamControlApi.parseClientCertificate(der);
                String pin = fingerprint(cert);
                if (pins.contains(pin) && isTrusted(cert)) issuerHints.put(pin, cert);
            }
        } catch (Exception ignored) { issuerHints.clear(); }
    }

    private void saveIssuerHints() {
        try {
            StringBuilder data = new StringBuilder();
            for (X509Certificate cert : issuerHints.values())
                data.append(java.util.Base64.getEncoder().encodeToString(cert.getEncoded())).append('\n');
            AtomicFiles.writeAtomicUtf8(hintsFile(), data.toString(), AtomicFiles.MODE_OWNER_RW);
        } catch (Exception ignored) {
            // Hints are optional; a cache failure must never change the trusted pin set.
        }
    }

    public static String fingerprint(X509Certificate cert) throws GeneralSecurityException {
        if (cert == null) throw new CertificateException("Certificate required");
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder out = new StringBuilder(64);
        for (byte b : hash) {
            int n = b & 0xff;
            out.append(Character.forDigit(n >>> 4, 16)).append(Character.forDigit(n & 15, 16));
        }
        return out.toString();
    }

    static void validateClientCertificate(X509Certificate cert) throws GeneralSecurityException {
        if (cert == null || !(cert.getPublicKey() instanceof RSAPublicKey)) {
            throw new CertificateException("GameStream requires RSA client certificate");
        }
        int bits = ((RSAPublicKey) cert.getPublicKey()).getModulus().bitLength();
        if (bits < 2048 || bits > 4096) throw new CertificateException("Unsupported client RSA key");
        cert.checkValidity();
        cert.verify(cert.getPublicKey());
    }

    synchronized void addVerified(X509Certificate cert) throws IOException, GeneralSecurityException {
        validateClientCertificate(cert);
        String pin = fingerprint(cert);
        if (!pins.contains(pin)) {
            if (pins.size() >= MAX_PINS) throw new IOException("GameStream trust store full");
            Set<String> next = new LinkedHashSet<>(pins);
            next.add(pin);
            save(next);
        }
        issuerHints.put(pin,cert);
        saveIssuerHints();
    }

    public synchronized boolean revoke(String fingerprint) throws IOException {
        if (!pins.contains(fingerprint)) return false;
        Set<String> next = new LinkedHashSet<>(pins);
        next.remove(fingerprint);
        save(next);
        issuerHints.remove(fingerprint);
        saveIssuerHints();
        return true;
    }

    public synchronized Set<String> listPins() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(pins));
    }

    public synchronized boolean isTrusted(X509Certificate cert) {
        try {
            validateClientCertificate(cert);
            return pins.contains(fingerprint(cert));
        } catch (GeneralSecurityException | RuntimeException failure) {
            return false;
        }
    }

    private void save(Set<String> next) throws IOException {
        StringBuilder out = new StringBuilder(HEADER).append('\n');
        for (String pin : next) out.append(pin).append('\n');
        AtomicFiles.writeAtomicUtf8(file, out.toString(), AtomicFiles.MODE_OWNER_RW);
        pins = next;
    }

    @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        if (chain == null || chain.length < 1 || chain.length > 8 || !isTrusted(chain[0])) {
            throw new CertificateException("Unpaired GameStream client");
        }
    }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        throw new CertificateException("Server trust is not supported by this manager");
    }

    @Override public synchronized X509Certificate[] getAcceptedIssuers() {
        // An empty list means no selection restriction. If an old pin has no
        // cached certificate, do not hide it from certificate-selecting clients.
        if (issuerHints.size() != pins.size()) return new X509Certificate[0];
        int bytes = 0;
        for (X509Certificate cert : issuerHints.values()) {
            bytes += cert.getSubjectX500Principal().getEncoded().length + 2;
            if (bytes > 8192) return new X509Certificate[0];
        }
        return issuerHints.values().toArray(new X509Certificate[0]);
    }
}
