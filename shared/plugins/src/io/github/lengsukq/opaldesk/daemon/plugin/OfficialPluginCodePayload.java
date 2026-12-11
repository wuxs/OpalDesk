package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Signed OPC2 payload: exactly one DEX and optionally one ARM64 shared object. */
public final class OfficialPluginCodePayload {
    public static final int MAX_DEX = 2 * 1024 * 1024;
    public static final int MAX_NATIVE = 4 * 1024 * 1024;
    public static final int MAX_MOONLIGHT = 12 + MAX_DEX + MAX_NATIVE;
    public static final int MAX_IPV6 = 256 * 1024 - 2048;
    public static final int MAX_IPV6_PACKAGE = MAX_IPV6 + 2048;
    private final byte[] dex;
    private final byte[] nativeBytes;

    private OfficialPluginCodePayload(byte[] dex, byte[] nativeBytes) {
        this.dex = dex;
        this.nativeBytes = nativeBytes;
    }

    public ByteBuffer dexBuffer() {
        // ART may call array() on non-direct buffers. A direct buffer also
        // avoids exposing writable package bytes to the class loader caller.
        ByteBuffer buffer = ByteBuffer.allocateDirect(dex.length);
        buffer.put(dex).flip();
        return buffer.asReadOnlyBuffer();
    }
    public byte[] nativeLibrary() { return nativeBytes.clone(); }

    public static OfficialPluginCodePayload read(InputStream source, boolean moonlight) throws IOException {
        DataInputStream in = new DataInputStream(source);
        if (in.readInt() != 0x4f504332) throw new IOException("Invalid plugin code container");
        int dexSize = in.readInt(), nativeSize = in.readInt();
        if (dexSize < 112 || dexSize > MAX_DEX || nativeSize < 0 || nativeSize > MAX_NATIVE
                || (moonlight ? nativeSize < 64 : nativeSize != 0)) throw new IOException("Invalid plugin code lengths");
        byte[] dex = new byte[dexSize], nativeBytes = new byte[nativeSize];
        in.readFully(dex);
        in.readFully(nativeBytes);
        if (in.read() != -1 || dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x' || dex[3] != '\n'
                || dex[7] != 0 || dex[4] < '0' || dex[4] > '9' || dex[5] < '0' || dex[5] > '9'
                || dex[6] < '0' || dex[6] > '9') throw new IOException("Invalid DEX payload");
        ByteBuffer header = ByteBuffer.wrap(dex).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        if (header.getInt(32) != dexSize || header.getInt(36) != 112 || header.getInt(40) != 0x12345678) {
            throw new IOException("Invalid DEX header");
        }
        if (moonlight && (nativeBytes[0] != 0x7f || nativeBytes[1] != 'E' || nativeBytes[2] != 'L'
                || nativeBytes[3] != 'F' || nativeBytes[4] != 2 || nativeBytes[5] != 1
                || nativeBytes[16] != 3 || nativeBytes[17] != 0
                || (nativeBytes[18] & 255) != 183 || nativeBytes[19] != 0)) {
            throw new IOException("Invalid Moonlight native payload");
        }
        return new OfficialPluginCodePayload(dex, nativeBytes);
    }
}
