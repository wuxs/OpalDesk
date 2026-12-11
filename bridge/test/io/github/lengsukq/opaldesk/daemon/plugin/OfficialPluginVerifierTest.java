package io.github.lengsukq.opaldesk.daemon.plugin;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import static org.junit.Assert.assertThrows;
import static io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginVerifier.*;

public class OfficialPluginVerifierTest {
    private static final byte[] CONTENT = {97, 98, 99};
    private static final String DIGEST = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static Manifest record(Id id, long version, int api, String abi) {
        return new Manifest(id, version, api, abi, CONTENT.length, DIGEST);
    }

    private static KeyPair key() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static byte[] sign(Manifest record, KeyPair key) throws Exception {
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(key.getPrivate());
        signature.update(record.signedBytes());
        return signature.sign();
    }

    @Test public void acceptsAuthenticCompatibleArtifact() throws Exception {
        KeyPair key = key();
        Manifest record = record(Id.MOONLIGHT, 2, HOST_API, "arm64-v8a");
        verifyManifest(record, sign(record, key), key.getPublic(), Id.MOONLIGHT, "arm64-v8a", 2);
        verifyArtifact(record, new ByteArrayInputStream(CONTENT));
    }

    @Test public void rejectsWrongSignerAndModifiedManifest() throws Exception {
        KeyPair key = key();
        Manifest record = record(Id.MOONLIGHT, 2, HOST_API, "arm64-v8a");
        byte[] sig = sign(record, key);
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                record, sig, key().getPublic(), Id.MOONLIGHT, "arm64-v8a", 1));
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                record(Id.MOONLIGHT, 3, HOST_API, "arm64-v8a"),
                sig, key.getPublic(), Id.MOONLIGHT, "arm64-v8a", 1));
    }

    @Test public void rejectsWrongIdentityApiAbiAndDowngrade() throws Exception {
        KeyPair key = key();
        Manifest record = record(Id.MOONLIGHT, 2, HOST_API, "arm64-v8a");
        byte[] sig = sign(record, key);
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                record, sig, key.getPublic(), Id.IPV6, "arm64-v8a", 1));
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                record, sig, key.getPublic(), Id.MOONLIGHT, "x86_64", 1));
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                record, sig, key.getPublic(), Id.MOONLIGHT, "arm64-v8a", 3));
        Manifest future = record(Id.MOONLIGHT, 2, HOST_API + 1, "arm64-v8a");
        assertThrows(GeneralSecurityException.class, () -> verifyManifest(
                future, sign(future, key), key.getPublic(), Id.MOONLIGHT, "arm64-v8a", 1));
    }

    @Test public void rejectsAlteredTruncatedAndOversizedBytes() {
        Manifest record = record(Id.IPV6, 1, HOST_API, "any");
        assertThrows(GeneralSecurityException.class, () -> verifyArtifact(record, new ByteArrayInputStream(new byte[]{97, 98, 100})));
        assertThrows(GeneralSecurityException.class, () -> verifyArtifact(record, new ByteArrayInputStream(new byte[]{97})));
        assertThrows(IOException.class, () -> verifyArtifact(record, new ByteArrayInputStream(new byte[]{97, 98, 99, 100})));
    }
}
