package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Moonlight ENC_VIDEO_HEADER: 12-byte nonce, LE frame number, 16-byte tag, encrypted RTP. */
public final class GameStreamVideoCipher implements AutoCloseable {
    private final byte[] key;
    private long counter;
    private Cipher encryptor;
    private boolean closed;
    public GameStreamVideoCipher(byte[] key) {
        if (key == null || key.length != 16) throw new IllegalArgumentException("Invalid video key");
        this.key = key.clone();
    }
    public synchronized byte[] seal(byte[] packet) throws GeneralSecurityException {
        if (closed || counter == Long.MAX_VALUE || packet == null || packet.length < 32 || packet.length > 1410)
            throw new GeneralSecurityException("Invalid video packet");
        // Separate nonce domain from the H/C and C/C control channels.
        byte[] nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(counter++).putInt(0x56494400).array();
        if (encryptor == null) encryptor = Cipher.getInstance("AES/GCM/NoPadding");
        Cipher cipher = encryptor;
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        byte[] encrypted = cipher.doFinal(packet);
        byte[] out = new byte[32+packet.length];
        System.arraycopy(nonce,0,out,0,12);
        System.arraycopy(packet,20,out,12,4);
        System.arraycopy(encrypted,packet.length,out,16,16);
        System.arraycopy(encrypted,0,out,32,packet.length);
        return out;
    }
    @Override public synchronized void close() { closed=true; encryptor=null; Arrays.fill(key,(byte)0); }
}
