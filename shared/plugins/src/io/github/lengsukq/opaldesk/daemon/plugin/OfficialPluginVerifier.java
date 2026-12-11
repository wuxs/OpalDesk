package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Locale;
import java.util.Objects;

/**
 * Shared trust boundary for official downloadable extensions. A signed record binds
 * the artifact to its identity, version, host API, ABI, length and SHA-256 digest.
 * Trust keys must come from the installed host, never from the download/catalog.
 */
public final class OfficialPluginVerifier {
    public static final int HOST_API = 1;
    public static final long MAX_ARTIFACT_BYTES = 32L * 1024 * 1024;

    private OfficialPluginVerifier() {}

    public enum Id {
        MOONLIGHT("moonlight"), IPV6("ipv6");
        public final String value;
        Id(String value) { this.value = value; }
    }

    public static final class Manifest {
        public final Id id;
        public final long version;
        public final int hostApi;
        public final String abi;
        public final long size;
        public final String sha256;

        public Manifest(Id id, long version, int hostApi, String abi, long size, String sha256) {
            this.id = Objects.requireNonNull(id);
            if (version < 1 || version > 999999999L || hostApi < 1 || size < 1 || size > MAX_ARTIFACT_BYTES
                    || !("arm64-v8a".equals(abi) || "any".equals(abi))
                    || sha256 == null || !sha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid official plugin manifest");
            }
            this.version = version;
            this.hostApi = hostApi;
            this.abi = abi;
            this.size = size;
            this.sha256 = sha256;
        }

        public byte[] signedBytes() {
            return ("OpalDeskPlugin/1\n" + id.value + "\n" + version + "\n" + hostApi
                    + "\n" + abi + "\n" + size + "\n" + sha256 + "\n")
                    .getBytes(StandardCharsets.US_ASCII);
        }
    }

    /** Verifies metadata before opening the download or allowing any activation. */
    public static void verifyManifest(Manifest manifest, byte[] signature, PublicKey trustedKey,
                                      Id expectedId, String deviceAbi, long minimumVersion)
            throws GeneralSecurityException {
        if (manifest.id != expectedId || manifest.hostApi != HOST_API
                || manifest.version < minimumVersion
                || !("any".equals(manifest.abi) || manifest.abi.equals(deviceAbi))) {
            throw new GeneralSecurityException("Incompatible or downgraded plugin");
        }
        if (trustedKey == null || signature == null || signature.length == 0 || signature.length > 1024) {
            throw new GeneralSecurityException("Missing official signature");
        }
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(trustedKey);
        verifier.update(manifest.signedBytes());
        if (!verifier.verify(signature)) throw new GeneralSecurityException("Invalid official signature");
    }

    /** The exact bytes passed to the runtime must be re-verified at its trust boundary. */
    public static void verifyArtifact(Manifest manifest, InputStream artifact)
            throws IOException, GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        long count = 0;
        int n;
        while ((n = artifact.read(buffer)) != -1) {
            if (n == 0) continue;
            count += n;
            if (count > manifest.size) throw new IOException("Oversized plugin artifact");
            digest.update(buffer, 0, n);
        }
        if (count != manifest.size || !MessageDigest.isEqual(
                manifest.sha256.getBytes(StandardCharsets.US_ASCII),
                toHex(digest.digest()).getBytes(StandardCharsets.US_ASCII))) {
            throw new GeneralSecurityException("Plugin artifact integrity mismatch");
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) result.append(String.format(Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }
}
