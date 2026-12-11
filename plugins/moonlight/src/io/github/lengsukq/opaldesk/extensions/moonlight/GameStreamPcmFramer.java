package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

/** Accumulates arbitrary partial PCM16 little-endian reads into exact stereo Opus frames. */
public final class GameStreamPcmFramer {
    public interface Consumer { void onFrame(short[] pcm) throws Exception; }
    private final byte[] pending;
    private final short[] reusable;
    private int used;

    public GameStreamPcmFramer(int durationMs) {
        if (durationMs != 5 && durationMs != 10) throw new IllegalArgumentException("Unsupported audio duration");
        pending = new byte[48 * durationMs * 4];
        reusable=new short[pending.length/2];
    }

    public synchronized void append(byte[] bytes, int length, Consumer consumer) throws Exception {
        appendInternal(bytes,length,consumer,false);
    }

    /** Consumer must copy synchronously; avoids allocation on the capture thread. */
    synchronized void appendReusable(byte[] bytes,int length,Consumer consumer) throws Exception {
        appendInternal(bytes,length,consumer,true);
    }

    private void appendInternal(byte[] bytes,int length,Consumer consumer,boolean reuse) throws Exception {
        if (bytes == null || length < 0 || length > bytes.length) {
            throw new IllegalArgumentException("Invalid PCM read");
        }
        int offset = 0;
        while (offset < length) {
            int count = Math.min(length - offset, pending.length - used);
            System.arraycopy(bytes, offset, pending, used, count);
            offset += count;
            used += count;
            if (used == pending.length) {
                short[] frame = reuse?reusable:new short[pending.length / 2];
                for (int i = 0; i < frame.length; i++) {
                    frame[i] = (short)((pending[2*i] & 255) | ((pending[2*i+1] & 255) << 8));
                }
                used = 0;
                consumer.onFrame(frame);
            }
        }
    }

    public synchronized void reset() {
        java.util.Arrays.fill(pending, (byte)0);
        used = 0;
    }
}
