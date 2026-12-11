package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Authenticated Gen7 V2 control payload codec, independent of ENet transport.
 * Incoming replay window tolerates cross-channel reordering. Never use a session key
 * for a replacement control codec: the nonce counter must not reset under that key.
 */
public final class GameStreamControlCipher implements AutoCloseable {
    private static final int WINDOW = 2048;
    private static final int MAX_PAYLOAD = 4096;
    private final byte[] key;
    // Each in-window sequence has a unique ring slot. No O(window) shifts per input packet.
    private final long[] seen = new long[WINDOW];
    private long highest = -1, outgoing;
    private boolean closed;

    public static final class Message {
        public final int type;
        public final byte[] payload;
        private Message(int type, byte[] payload) { this.type = type; this.payload = payload; }
    }

    public GameStreamControlCipher(byte[] key) {
        if (key == null || key.length != 16) throw new IllegalArgumentException("Invalid control key");
        this.key = key.clone();
        Arrays.fill(seen, -1L);
    }

    public synchronized byte[] encode(int type, byte[] payload) throws GeneralSecurityException {
        if (closed || outgoing > 0xffffffffL || type < 0 || type > 65535
                || payload == null || payload.length > MAX_PAYLOAD) {
            throw new GeneralSecurityException("Invalid control message");
        }
        long seq = outgoing++;
        ByteBuffer plain = ByteBuffer.allocate(4 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        plain.putShort((short)type).putShort((short)payload.length).put(payload);
        byte[] sealed = crypt(Cipher.ENCRYPT_MODE, seq, (byte)'H', plain.array());
        int cipherLength = sealed.length - 16;
        ByteBuffer out = ByteBuffer.allocate(24 + cipherLength).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short)1).putShort((short)(20 + cipherLength)).putInt((int)seq)
                .put(sealed, cipherLength, 16).put(sealed, 0, cipherLength);
        return out.array();
    }

    public synchronized Message decode(byte[] wire) throws GeneralSecurityException {
        if (closed || wire == null || wire.length < 28 || wire.length > 28 + MAX_PAYLOAD) {
            throw new GeneralSecurityException("Invalid control envelope");
        }
        ByteBuffer in = ByteBuffer.wrap(wire).order(ByteOrder.LITTLE_ENDIAN);
        int type = in.getShort() & 65535, size = in.getShort() & 65535;
        long seq = Integer.toUnsignedLong(in.getInt());
        if (type != 1 || size != wire.length - 4 || isReplay(seq)) {
            throw new GeneralSecurityException("Invalid or replayed control envelope");
        }
        byte[] sealed = new byte[wire.length - 8];
        System.arraycopy(wire, 24, sealed, 0, wire.length - 24);
        System.arraycopy(wire, 8, sealed, wire.length - 24, 16);
        byte[] plain = crypt(Cipher.DECRYPT_MODE, seq, (byte)'C', sealed);
        ByteBuffer decoded = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN);
        int messageType = decoded.getShort() & 65535;
        int length = decoded.getShort() & 65535;
        if (length != decoded.remaining()) throw new GeneralSecurityException("Invalid control payload length");
        byte[] payload = new byte[length];
        decoded.get(payload);
        mark(seq);
        return new Message(messageType, payload);
    }

    private boolean isReplay(long seq) {
        return highest >= seq && (highest - seq >= WINDOW || seen[(int)(seq % WINDOW)] == seq);
    }

    private void mark(long seq) {
        highest = Math.max(highest, seq);
        seen[(int)(seq % WINDOW)] = seq;
    }

    private byte[] crypt(int mode, long seq, byte direction, byte[] data)
            throws GeneralSecurityException {
        byte[] iv = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt((int)seq).array();
        iv[10] = direction;
        iv[11] = 'C';
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher.doFinal(data);
    }

    @Override public synchronized void close() {
        closed = true;
        Arrays.fill(key, (byte)0);
        Arrays.fill(seen, -1L);
    }
}
