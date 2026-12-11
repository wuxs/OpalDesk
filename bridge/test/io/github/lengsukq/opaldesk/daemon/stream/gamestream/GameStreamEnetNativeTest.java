package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.concurrent.TimeUnit;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamEnetNativeTest {
    @Test public void reliableNativeRoundTripAndLaunchToken() throws Exception {
        String library = System.getProperty("opal.gamestream.enet.lib");
        String peerExe = System.getProperty("opal.gamestream.enet.peer");
        Assume.assumeTrue(library != null && peerExe != null);
        System.load(library);
        Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
        try (var host = new GameStreamEnetTransport(loop, 0, loop, 123456789L)) {
            assertTrue(host.port() > 0);
            Process peer = new ProcessBuilder(peerExe, Integer.toString(host.port()), "123456789")
                    .redirectErrorStream(true).start();
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                boolean connected = false, received = false;
                while (System.nanoTime() < deadline && !received) {
                    var event = host.poll(20);
                    if (event == null) continue;
                    if (event.kind == 1) connected = true;
                    if (event.kind == 3) {
                        assertTrue(connected);
                        assertEquals(3, event.channel);
                        assertArrayEquals(new byte[]{0x11,0x22,0x33}, event.payload);
                        assertTrue(host.send(3, new byte[]{0x44,0x55,0x66}, true));
                        received = true;
                    }
                }
                assertTrue(received);
                // Continue servicing acknowledgements while the peer terminates.
                while (peer.isAlive() && System.nanoTime() < deadline) host.poll(20);
                assertTrue(peer.waitFor(1, TimeUnit.SECONDS));
                assertEquals(0, peer.exitValue());
            } finally {
                peer.destroyForcibly();
            }
        }
    }
}
