package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamVideoPacketizerTest {
    private static byte[] frame(int size) {
        byte[] frame = new byte[size];
        Arrays.fill(frame, (byte)0x55);
        frame[0] = frame[1] = frame[2] = 0;
        frame[3] = 1;
        frame[4] = 0x65;
        return frame;
    }
    private static int le(byte[] p, int offset) {
        return ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).getInt(offset);
    }
    private static int be16(byte[] p, int offset) {
        return ByteBuffer.wrap(p).getShort(offset) & 65535;
    }

    @Test public void firstPacketAndParityMatchWireLayout() throws Exception {
        List<byte[]> packets = new ArrayList<>();
        var packetizer = new GameStreamVideoPacketizer(1392, 20);
        packetizer.sendFrame(frame(1376 * 10 - 8), true, 500000, packets::add);
        assertEquals(12, packets.size());
        byte[] first = packets.get(0), last = packets.get(9);
        assertEquals(1408, first.length);
        assertEquals(0x90, first[0] & 255);
        assertEquals(0, be16(first, 2));
        assertEquals(1, le(first, 20));
        assertEquals(5, first[24]);
        assertEquals(0x10, first[26]);
        assertEquals(0x02800140, le(first, 28));
        assertEquals(1, first[32]);
        assertEquals(2, first[35]);
        assertArrayEquals(new byte[]{0,0,0,1,0x65}, Arrays.copyOfRange(first,40,45));
        assertEquals(3, last[24]);
        for (int i = 0; i < packets.size(); i++) assertEquals(i, be16(packets.get(i), 2));
        assertEquals((10 << 22) | (11 << 12) | (20 << 4), le(packets.get(11), 28));
        packetizer.sendFrame(frame(40), false, 533333, packets::add);
        assertEquals(12, be16(packets.get(12), 2));
        assertEquals(2, le(packets.get(12), 20));
        assertEquals(2999, ByteBuffer.wrap(packets.get(12)).getInt(4));
    }

    @Test public void multipleBlocksAndSequenceDoNotReset() throws Exception {
        var packetizer = new GameStreamVideoPacketizer(512, 20);
        List<byte[]> packets = new ArrayList<>();
        packetizer.sendFrame(frame(496 * 350 - 8), true, 1, packets::add);
        assertEquals(420, packets.size());
        assertEquals(0x40, packets.get(0)[27] & 255);
        assertEquals(0x50, packets.get(210)[27] & 255);
        assertEquals(5, packets.get(210)[24]);
        assertEquals(210 << 8, le(packets.get(210), 16));
        assertEquals(3, packets.get(384)[24]);
        assertEquals(1, le(packets.get(384), 20));
    }

    @Test public void tinyFramesRespectMinimumParityAndEncryptedHeader() throws Exception {
        List<byte[]> packets = new ArrayList<>();
        var packetizer = new GameStreamVideoPacketizer(1360,20,2);
        packetizer.sendFrame(frame(40),true,1,packets::add);
        assertEquals(3,packets.size());
        assertEquals(200,(le(packets.get(0),28) >>> 4)&255);
        byte[] key = new byte[16];
        try (var cipher = new GameStreamVideoCipher(key)) {
            byte[] wire = cipher.seal(packets.get(0));
            assertEquals(32+packets.get(0).length, wire.length);
            assertEquals(1, le(wire,12));
            var decrypt = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            decrypt.init(javax.crypto.Cipher.DECRYPT_MODE,new javax.crypto.spec.SecretKeySpec(key,"AES"),
                    new javax.crypto.spec.GCMParameterSpec(128,Arrays.copyOf(wire,12)));
            decrypt.update(wire,32,wire.length-32);
            assertArrayEquals(packets.get(0),decrypt.doFinal(wire,16,16));
            assertFalse(Arrays.equals(Arrays.copyOf(wire,12),Arrays.copyOf(cipher.seal(packets.get(1)),12)));
        }
    }

    @Test public void knownCauchyParityAndInputBounds() throws Exception {
        // GF(256) inverse of 1 is 1, inverse of 2 is 142.
        byte[][] out = GameStreamVideoFec.encode(new byte[][]{{1, 5}, {1, 0}}, 1);
        assertArrayEquals(new byte[]{(byte)143, 5}, out[0]);
        var packetizer = new GameStreamVideoPacketizer(512, 0);
        assertThrows(IllegalArgumentException.class, () -> packetizer.sendFrame(
                new byte[]{1,2,3,4}, true, 1, p -> fail()));
        assertThrows(IllegalArgumentException.class, () -> packetizer.sendFrame(
                frame(496 * 1021), true, 1, p -> fail()));
    }
}
