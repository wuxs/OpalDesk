package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;

import io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator;
import java.io.File;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GameStreamControlServerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void actualHttpAndMutualTlsWithRevocation() throws Exception {
        char[] pass = "test-password".toCharArray();
        var host = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "host"), "OpalDesk", pass);
        var client = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "client"), "Moonlight", pass);
        var trust = new GameStreamTrustStore(new File(tmp.getRoot(), "pins"));
        var pairing = new GameStreamPairingCoordinator(host, trust, new SecureRandom(),
                () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
        Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
        try (var server = new GameStreamControlServer(loop, 8, 0, 0, host, trust, pairing, "OpalDesk & Test")) {
            server.start();
            try (Socket s = new Socket(loop, server.httpPort())) {
                String body = request(s, "/serverinfo?uniqueid=abc");
                assertTrue(body.contains("<hostname>OpalDesk &amp; Test</hostname>"));
                assertTrue(body.contains("<PairStatus>0</PairStatus>"));
                assertTrue(body.contains("<HttpsPort>" + server.httpsPort() + "</HttpsPort>"));
            }
            try (Socket s = new Socket(loop, server.httpPort())) {
                assertTrue(request(s, "/applist?uniqueid=abc").contains("status_code=\"401\""));
            }
            trust.addVerified(client.certificate);
            KeyStore serverPin = KeyStore.getInstance(KeyStore.getDefaultType());
            serverPin.load(null, null);
            serverPin.setCertificateEntry("host", host.certificate);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(serverPin);
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(client.keyStore, pass);
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
            try (Socket s = ssl.getSocketFactory().createSocket(loop, server.httpsPort())) {
                assertTrue(request(s, "/pair?phrase=pairchallenge&uniqueid=abc").contains("<paired>1</paired>"));
                assertEquals("TLSv1.2",((SSLSocket)s).getSession().getProtocol());
            }
            try (Socket s = ssl.getSocketFactory().createSocket(loop, server.httpsPort())) {
                assertTrue(request(s, "/launch?appid=1").contains("status_code=\"503\""));
            }
            trust.revoke(GameStreamTrustStore.fingerprint(client.certificate));
            try (Socket s = ssl.getSocketFactory().createSocket(loop, server.httpsPort())) {
                try {
                    assertFalse(request(s, "/pair?phrase=pairchallenge&uniqueid=abc").contains("<paired>1</paired>"));
                } catch (java.io.IOException expected) {
                    // TLS handshake rejection is also a fail-closed result.
                }
            }
        }
    }

    @Test public void firstPairRequestWaitsForLocalApproval() throws Exception {
        char[] pass = "test-password".toCharArray();
        var host = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "host"), "OpalDesk", pass);
        var client = SelfSignedCertGenerator.loadOrCreateGameStreamIdentity(
                new File(tmp.getRoot(), "client"), "Moonlight", pass);
        var trust = new GameStreamTrustStore(new File(tmp.getRoot(), "pins"));
        var pairing = new GameStreamPairingCoordinator(host, trust, new SecureRandom(),
                () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
        Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
        String pem = "-----BEGIN CERTIFICATE-----\r\n"
                + java.util.Base64.getMimeEncoder(64, new byte[]{13,10})
                    .encodeToString(client.certificate.getEncoded())
                + "\r\n-----END CERTIFICATE-----\r\n" + (char) 0;
        assertEquals(client.certificate, GameStreamControlApi.parseClientCertificate(pem.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(client.certificate, GameStreamControlApi.parseClientCertificate(
                GameStreamControlApi.decodeCertificateParameter(pem)));
        assertEquals(client.certificate, GameStreamControlApi.parseClientCertificate(
                GameStreamControlApi.decodeCertificateParameter(
                        GameStreamControlApi.hex(client.certificate.getEncoded()).replaceAll("(.{64})", "$1 "))));
        assertThrows(IllegalArgumentException.class, () -> GameStreamControlApi.decodeCertificateParameter("not-a-cert"));
        try (var server = new GameStreamControlServer(loop, 8, 0, 0, host, trust, pairing, "OpalDesk")) {
            server.start();
            try (Socket s = new Socket(loop, server.httpPort())) {
                assertTrue(request(s, "/pair?uniqueid=abc&phrase=getservercert&salt=00&clientcert=bad")
                        .contains("Invalid clientcert encoding"));
            }
            try (Socket s = new Socket(loop, server.httpPort())) {
                assertTrue(request(s, "/pair?uniqueid=abc&phrase=getservercert&salt=00&clientcert="
                        + GameStreamControlApi.hex(client.certificate.getEncoded()))
                        .contains("Invalid pairing salt"));
            }
            assertNull(pairing.pendingRequest());
            var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                var future = executor.submit(() -> {
                    try (Socket s = new Socket(loop, server.httpPort())) {
                        return request(s, "/pair?uniqueid=0123456789ABCDEF&uuid=abc&devicename=roth&updateState=1"
                                + "&phrase=getservercert&salt=000102030405060708090a0b0c0d0e0faabbccdd&clientcert="
                                + GameStreamControlApi.hex(pem.getBytes(StandardCharsets.US_ASCII)));
                    }
                });
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                MoonlightControlPlane.Request req;
                while ((req = pairing.pendingRequest()) == null && System.nanoTime() < deadline) Thread.sleep(10);
                assertNotNull(req);
                assertFalse(future.isDone());
                assertTrue(pairing.approve(req.requestId, "1234"));
                assertTrue(future.get(3, TimeUnit.SECONDS).contains("<paired>1</paired>"));
                assertFalse(trust.isTrusted(client.certificate));
            } finally { executor.shutdownNow(); }
        }
    }

    @Test public void saltCompatibility() {
        String salt = "000102030405060708090a0b0c0d0e0f";
        byte[] expected = GameStreamControlApi.unhex(salt, 16);
        assertArrayEquals(expected, GameStreamControlApi.decodePairingSalt(salt));
        assertArrayEquals(expected, GameStreamControlApi.decodePairingSalt(salt + "AABBCCDD"));
        assertThrows(IllegalArgumentException.class, () -> GameStreamControlApi.decodePairingSalt("00"));
        assertThrows(IllegalArgumentException.class, () -> GameStreamControlApi.decodePairingSalt(salt + "zz"));
        assertThrows(IllegalArgumentException.class, () -> GameStreamControlApi.decodePairingSalt(salt + "0"));
        assertThrows(IllegalArgumentException.class, () -> GameStreamControlApi.decodePairingSalt(salt.repeat(5)));
    }

    private static String request(Socket socket, String path) throws Exception {
        socket.setSoTimeout(8000);
        socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
}
