package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.lengsukq.opaldesk.daemon.stream.OpalCastProtocol;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamVideoSenderTest {
    private static final String TOKEN = "abcdef0123456789";
    private static final byte[] CSD = {0,0,0,1,0x67,1,0,0,0,1,0x68,1};
    private static final byte[] IDR = {0,0,0,1,0x65,9};
    @Test public void actualUdpPingAndEncoderCallbackDeliverIdrWithConfig() throws Exception {
        Inet4Address loop = (Inet4Address)InetAddress.getByName("127.0.0.1");
        CountDownLatch idrRequested = new CountDownLatch(1);
        AtomicReference<String> error = new AtomicReference<>();
        AtomicInteger released = new AtomicInteger();
        try (var channel = new GameStreamUdpChannel(loop, 0, loop, TOKEN);
             var client = new DatagramSocket(0, loop);
             var sender = new GameStreamVideoSender(channel, new GameStreamVideoPacketizer(512, 0),
                     idrRequested::countDown, error::set)) {
            client.setSoTimeout(3000);
            sender.onVideoConfig(new OpalCastProtocol.VideoConfig(
                    OpalCastProtocol.VIDEO_CODEC_H264, 1920,1080,160,0,6000,0,CSD), 0);
            sender.start();
            byte[] bad = ByteBuffer.allocate(20).put("0000000000000000".getBytes(StandardCharsets.US_ASCII)).array();
            client.send(new DatagramPacket(bad, bad.length, loop, channel.port()));
            assertFalse(idrRequested.await(100, TimeUnit.MILLISECONDS));
            byte[] ping = ByteBuffer.allocate(20).put(TOKEN.getBytes(StandardCharsets.US_ASCII)).putInt(1).array();
            client.send(new DatagramPacket(ping, ping.length, loop, channel.port()));
            assertTrue(idrRequested.await(3, TimeUnit.SECONDS));
            byte[] pooled = Arrays.copyOf(IDR, 32);
            sender.onVideoFrame(pooled, IDR.length, OpalCastProtocol.FLAG_VIDEO_KEYFRAME,
                    1000, ignored -> released.incrementAndGet());
            DatagramPacket received = new DatagramPacket(new byte[1500], 1500);
            client.receive(received);
            assertEquals(channel.port(), received.getPort());
            assertEquals(528, received.getLength());
            assertEquals(1, released.get());
            assertArrayEquals(CSD, Arrays.copyOfRange(received.getData(), 40, 40 + CSD.length));
            assertArrayEquals(IDR, Arrays.copyOfRange(received.getData(), 40 + CSD.length, 40 + CSD.length + IDR.length));
            assertNull(error.get());
        }
    }
}
