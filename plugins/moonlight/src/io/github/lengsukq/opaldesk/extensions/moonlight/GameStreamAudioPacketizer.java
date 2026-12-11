package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Packetizes already encoded stereo Opus; no AAC conversion and no capture side effects. */
public final class GameStreamAudioPacketizer implements AutoCloseable {
    private final byte[] key;
    private final int keyId, durationMs;
    private final byte[][] block = new byte[4][];
    private int sequence, timestamp;
    private boolean closed;
    private Cipher encryptor;

    public GameStreamAudioPacketizer(byte[] key, int keyId, int durationMs) {
        if (key == null || key.length != 16 || (durationMs != 5 && durationMs != 10)) {
            throw new IllegalArgumentException("Invalid audio session");
        }
        this.key = key.clone();
        this.keyId = keyId;
        this.durationMs = durationMs;
    }

    public synchronized void sendOpus(byte[] opus, GameStreamVideoPacketizer.DatagramSink sink)
            throws GeneralSecurityException, java.io.IOException {
        sendOpus(opus,opus==null?0:opus.length,sink);
    }

    public synchronized void sendOpus(byte[] opus,int length, GameStreamVideoPacketizer.DatagramSink sink)
            throws GeneralSecurityException, java.io.IOException {
        if (closed || opus == null || length <= 0 || length > opus.length || length > 1275) {
            throw new IllegalArgumentException("Invalid Opus packet");
        }
        byte[] iv = ByteBuffer.allocate(16).putInt(keyId + (sequence & 65535)).array();
        if (encryptor == null) encryptor = Cipher.getInstance("AES/CBC/PKCS5Padding");
        Cipher cipher = encryptor;
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        byte[] encrypted = cipher.doFinal(opus,0,length);
        byte[] packet = new byte[12 + encrypted.length];
        rtp(packet, 97, sequence, timestamp);
        System.arraycopy(encrypted, 0, packet, 12, encrypted.length);
        sink.send(packet);
        int index = sequence & 3;
        block[index] = encrypted;
        if (index == 3) {
            // A variable-size encoder cannot produce valid parity for this block.
            boolean equal = true;
            for (byte[] shard : block) equal &= shard != null && shard.length == encrypted.length;
            if (equal) {
                byte[][] parity = GameStreamVideoFec.encodeAudio(block);
                for (int i = 0; i < parity.length; i++) {
                    byte[] repair = new byte[24 + parity[i].length];
                    rtp(repair, 127, sequence + 1 + i, 0);
                    ByteBuffer.wrap(repair).position(12).put((byte)i).put((byte)97)
                            .putShort((short)(sequence - 3)).putInt(timestamp - 3 * durationMs).putInt(0);
                    System.arraycopy(parity[i], 0, repair, 24, parity[i].length);
                    sink.send(repair);
                }
            }
            Arrays.fill(block, null);
        }
        sequence++;
        timestamp += durationMs;
    }

    private static void rtp(byte[] packet, int type, int sequence, int timestamp) {
        ByteBuffer.wrap(packet).put((byte)0x80).put((byte)type).putShort((short)sequence)
                .putInt(timestamp).putInt(0);
    }

    @Override public synchronized void close() {
        closed = true;
        encryptor = null;
        Arrays.fill(key, (byte)0);
        Arrays.fill(block, null);
    }
}
