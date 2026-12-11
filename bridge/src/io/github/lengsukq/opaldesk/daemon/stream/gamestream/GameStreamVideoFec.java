package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

/** Systematic GF(256) Cauchy parity, matching the GameStream video erasure-code matrix. */
public final class GameStreamVideoFec {
    private static final byte[][] MUL = new byte[256][256];
    private static final int[] INV = new int[256];
    static {
        for (int a = 0; a < 256; a++) {
            for (int b = 0; b < 256; b++) {
                int x = a, y = b, product = 0;
                while (y != 0) {
                    if ((y & 1) != 0) product ^= x;
                    x <<= 1;
                    if ((x & 256) != 0) x ^= 0x11d;
                    y >>>= 1;
                }
                MUL[a][b] = (byte) product;
                if (product == 1) INV[a] = b;
            }
        }
    }
    private GameStreamVideoFec() {}
    private static volatile boolean nativeReady;
    public static void enableNative() { nativeReady = true; }
    /** Audio uses the fixed GameStream 4+2 matrix, not the video Cauchy matrix. */
    public static byte[][] encodeAudio(byte[][] data) {
        if (data.length != 4) throw new IllegalArgumentException("Four audio shards required");
        int[][] matrix = {{0x77,0x40,0x38,0x0e}, {0xc7,0xa7,0x0d,0x6c}};
        int length = data[0].length;
        byte[][] out = new byte[2][length];
        for (int d = 0; d < 4; d++) {
            if (data[d].length != length) throw new IllegalArgumentException("Unequal audio shards");
            for (int p = 0; p < 2; p++) {
                byte[] table = MUL[matrix[p][d]];
                for (int i = 0; i < length; i++) out[p][i] ^= table[data[d][i] & 255];
            }
        }
        return out;
    }
    public static byte[][] encode(byte[][] data, int parityCount) {
        if (parityCount > 0 && nativeReady) {
            byte[][] parity = new byte[parityCount][data[0].length];
            if (encodeNative(data, parity, data[0].length)) return parity;
            throw new IllegalStateException("Native FEC failed");
        }
        return encodeJava(data, parityCount);
    }
    public static native boolean encodeNative(byte[][] data, byte[][] parity, int size);
    public static native boolean verifyRecoveryNative(byte[][] data, byte[][] parity);
    public static byte[][] encodeJava(byte[][] data, int parityCount) {
        if (data.length == 0 || parityCount < 0 || data.length + parityCount > 255) {
            throw new IllegalArgumentException("Invalid FEC shard count");
        }
        int size = data[0].length;
        for (byte[] shard : data) {
            if (shard.length != size) throw new IllegalArgumentException("Unequal shards");
        }
        byte[][] result = new byte[parityCount][size];
        for (int p = 0; p < parityCount; p++) {
            byte[] out = result[p];
            for (int d = 0; d < data.length; d++) {
                byte[] table = MUL[INV[(parityCount + d) ^ p]];
                byte[] in = data[d];
                for (int i = 0; i < size; i++) out[i] ^= table[in[i] & 255];
            }
        }
        return result;
    }
}
