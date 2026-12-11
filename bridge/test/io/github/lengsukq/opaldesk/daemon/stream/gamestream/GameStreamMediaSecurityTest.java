package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamMediaSecurityTest {
    private static final byte[] KEY = new byte[16];

    @Test public void audioEncryptionTimestampAndFecHeaders() throws Exception {
        List<byte[]> packets = new ArrayList<>();
        try (var audio = new GameStreamAudioPacketizer(KEY, 0x12345678, 5)) {
            byte[] opus = {1,2,3,4,5};
            for (int i = 0; i < 4; i++) audio.sendOpus(opus, packets::add);
            assertEquals(6, packets.size());
            byte[] p = packets.get(3);
            assertEquals(97, p[1] & 255);
            assertEquals(3, ByteBuffer.wrap(p).getShort(2));
            assertEquals(15, ByteBuffer.wrap(p).getInt(4));
            Cipher decrypt = Cipher.getInstance("AES/CBC/PKCS5Padding");
            decrypt.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"),
                    new IvParameterSpec(ByteBuffer.allocate(16).putInt(0x1234567b).array()));
            assertArrayEquals(opus, decrypt.doFinal(Arrays.copyOfRange(p, 12, p.length)));
            assertEquals(127, packets.get(4)[1] & 255);
            assertEquals(0, packets.get(4)[12]);
            assertEquals(97, packets.get(4)[13] & 255);
            assertEquals(1, packets.get(5)[12]);
            assertEquals(0, ByteBuffer.wrap(packets.get(4)).getShort(14));
            audio.sendOpus(opus, packets::add);
            assertEquals(4, ByteBuffer.wrap(packets.get(6)).getShort(2));
            assertEquals(20, ByteBuffer.wrap(packets.get(6)).getInt(4));
        }
    }

    @Test public void authenticatedControlRejectsReplayAndTamperingButAllowsReordering() throws Exception {
        try (var control = new GameStreamControlCipher(KEY)) {
            byte[] late = clientWire(3, 0x0302, new byte[]{0,0});
            byte[] early = clientWire(1, 0x0200, new byte[8]);
            assertEquals(0x0302, control.decode(late).type);
            assertEquals(0x0200, control.decode(early).type);
            assertThrows(GeneralSecurityException.class, () -> control.decode(late));
            byte[] good = clientWire(4, 0x0307, new byte[]{0});
            byte[] bad = good.clone();
            bad[8] ^= 1;
            assertThrows(GeneralSecurityException.class, () -> control.decode(bad));
            assertEquals(0x0307, control.decode(good).type);
            byte[] hostWire = control.encode(0x0109, new byte[]{(byte)128,3,0,35});
            assertEquals(0, ByteBuffer.wrap(hostWire).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
            byte[] sealed = new byte[hostWire.length - 8];
            System.arraycopy(hostWire, 24, sealed, 0, hostWire.length - 24);
            System.arraycopy(hostWire, 8, sealed, hostWire.length - 24, 16);
            byte[] iv = new byte[12];
            iv[10] = 'H'; iv[11] = 'C';
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, iv));
            assertArrayEquals(new byte[]{9,1,4,0,(byte)128,3,0,35}, cipher.doFinal(sealed));
        }
    }

    private static byte[] clientWire(int seq, int type, byte[] payload) throws Exception {
        byte[] iv = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(seq).array();
        iv[10] = 'C'; iv[11] = 'C';
        byte[] plain = ByteBuffer.allocate(4 + payload.length).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short)type).putShort((short)payload.length).put(payload).array();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, iv));
        byte[] sealed = cipher.doFinal(plain);
        return ByteBuffer.allocate(24 + plain.length).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short)1).putShort((short)(20 + plain.length)).putInt(seq)
                .put(sealed, plain.length, 16).put(sealed, 0, plain.length).array();
    }
}
