package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GameStreamTrustStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void persistentRsaIdentityAndSeparateEcIdentity() throws Exception {
        File path = new File(tmp.getRoot(), "gamestream.p12");
        char[] pass = "test-password".toCharArray();
        var first = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(path, "OpalDesk", pass);
        var second = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(path, "OpalDesk", pass);
        assertEquals("RSA", first.privateKey.getAlgorithm());
        assertEquals(first.certFingerprintSha256, second.certFingerprintSha256);
        assertEquals("EC", SelfSignedCertGenerator.generate("OpalDesk").privateKey.getAlgorithm());
        assertThrows(Exception.class, () -> SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                path, "OpalDesk", "incorrect".toCharArray()));
        assertEquals(first.certFingerprintSha256,
                SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(path, "OpalDesk", pass).certFingerprintSha256);
    }

    @Test public void trustIsExactCertificateAndPersistsRevocation() throws Exception {
        File path = new File(tmp.getRoot(), "trust");
        var client = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "client.p12"), "Client", "password".toCharArray()).certificate;
        var other = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "other.p12"), "Client", "password".toCharArray()).certificate;
        GameStreamTrustStore store = new GameStreamTrustStore(path);
        assertFalse(store.isTrusted(client));
        assertThrows(CertificateException.class, () -> store.checkClientTrusted(new X509Certificate[]{client}, "RSA"));
        store.addVerified(client);
        assertArrayEquals(new X509Certificate[]{client},store.getAcceptedIssuers());
        store.checkClientTrusted(new X509Certificate[]{client}, "RSA");
        store.checkClientTrusted(new X509Certificate[]{client,other}, "RSA");
        assertThrows(CertificateException.class,()->store.checkClientTrusted(new X509Certificate[]{other,client},"RSA"));
        assertFalse(store.isTrusted(other));
        GameStreamTrustStore reloaded = new GameStreamTrustStore(path);
        assertTrue(reloaded.isTrusted(client));
        assertArrayEquals(new X509Certificate[]{client},reloaded.getAcceptedIssuers());
        assertTrue(reloaded.revoke(GameStreamTrustStore.fingerprint(client)));
        assertFalse(new GameStreamTrustStore(path).isTrusted(client));
        assertEquals(0,new GameStreamTrustStore(path).getAcceptedIssuers().length);
    }

    @Test public void corruptTrustStoreFailsClosed() throws Exception {
        File path = new File(tmp.getRoot(), "trust");
        Files.write(path.toPath(), "invalid".getBytes(StandardCharsets.US_ASCII));
        assertThrows(java.io.IOException.class, () -> new GameStreamTrustStore(path));
    }
}
