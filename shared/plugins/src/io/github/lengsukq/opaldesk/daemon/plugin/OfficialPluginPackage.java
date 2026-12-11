package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;

/** Bounded single-payload OPL1 container. No ZIP extraction or arbitrary paths. */
public final class OfficialPluginPackage {
    private static final int MAGIC = 0x4f504c31; // OPL1
    public static final long MAX_PACKAGE_BYTES = OfficialPluginVerifier.MAX_ARTIFACT_BYTES + 2048;
    public final OfficialPluginVerifier.Manifest manifest;
    private final byte[] payload;

    private OfficialPluginPackage(OfficialPluginVerifier.Manifest manifest, byte[] payload) {
        this.manifest = manifest;
        this.payload = payload;
    }

    /** Only verified in-memory payload bytes are returned to a consumer. */
    public InputStream openPayload() { return new ByteArrayInputStream(payload); }

    public static OfficialPluginPackage read(InputStream source, PublicKey trustedKey,
                                             OfficialPluginVerifier.Id expectedId,
                                             String abi, long minimumVersion)
            throws IOException, GeneralSecurityException {
        DataInputStream input = new DataInputStream(source);
        OfficialPluginVerifier.Manifest manifest = readHeader(input, trustedKey, expectedId, abi, minimumVersion);
        byte[] payload = new byte[(int) manifest.size];
        input.readFully(payload);
        if (input.read() != -1) throw new IOException("Trailing plugin data");
        OfficialPluginVerifier.verifyArtifact(manifest, new ByteArrayInputStream(payload));
        return new OfficialPluginPackage(manifest, payload);
    }

    /** The release sidecar is exactly the signed OPL1 header, without payload. */
    public static OfficialPluginVerifier.Manifest readManifest(byte[] header, PublicKey trustedKey,
            OfficialPluginVerifier.Id id, String abi) throws IOException, GeneralSecurityException {
        if (header == null || header.length > 2048) throw new IOException("Invalid plugin manifest size");
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(header));
        OfficialPluginVerifier.Manifest manifest = readHeader(input, trustedKey, id, abi, 1);
        if (input.read() != -1) throw new IOException("Trailing manifest data");
        return manifest;
    }

    private static OfficialPluginVerifier.Manifest readHeader(DataInputStream input, PublicKey trustedKey,
            OfficialPluginVerifier.Id expectedId, String abi, long minimumVersion)
            throws IOException, GeneralSecurityException {
        if (input.readInt() != MAGIC) throw new IOException("Invalid plugin package");
        String identity = readAscii(input, 16);
        if (!identity.equals(expectedId.value)) throw new GeneralSecurityException("Unexpected plugin");
        long version = input.readLong();
        int api = input.readInt();
        String packageAbi = readAscii(input, 16);
        long size = input.readLong();
        String sha256 = readAscii(input, 64);
        OfficialPluginVerifier.Manifest manifest;
        try {
            manifest = new OfficialPluginVerifier.Manifest(expectedId, version, api, packageAbi, size, sha256);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid plugin metadata", e);
        }
        int sigLength = input.readUnsignedShort();
        if (sigLength < 1 || sigLength > 1024) throw new IOException("Invalid signature length");
        byte[] signature = new byte[sigLength];
        input.readFully(signature);
        OfficialPluginVerifier.verifyManifest(manifest, signature, trustedKey, expectedId, abi, minimumVersion);
        return manifest;
    }

    private static String readAscii(DataInputStream input, int maximum) throws IOException {
        int length = input.readUnsignedByte();
        if (length < 1 || length > maximum) throw new IOException("Invalid metadata length");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        for (byte b : bytes) if (b < 33 || b > 126) throw new IOException("Invalid metadata character");
        return new String(bytes, StandardCharsets.US_ASCII);
    }
}
