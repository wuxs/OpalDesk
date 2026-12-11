package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension.JavaOpusEncoder;
import java.util.Arrays;

/** Session-local CBR Opus encoder with exactly the negotiated PCM duration. */
public final class GameStreamOpusEncoder implements AutoCloseable {
    @FunctionalInterface public interface FallbackFactory { JavaOpusEncoder create(int bitrate) throws Exception; }
    private JavaOpusEncoder encoder;
    private final FallbackFactory fallbackFactory;
    private long nativeHandle;
    private final int bitrate;
    private boolean closed;
    private final int samplesPerChannel;
    private final byte[] output = new byte[1275];

    public GameStreamOpusEncoder(int durationMs, int bitrate) throws Exception {
        this(durationMs, bitrate, true);
    }

    public GameStreamOpusEncoder(int durationMs, int bitrate, boolean preferNative) throws Exception {
        this(durationMs, bitrate, preferNative, b -> PluginCodeRuntime.moonlight().createJavaOpus(b));
    }

    public GameStreamOpusEncoder(int durationMs, int bitrate, boolean preferNative, FallbackFactory factory) throws Exception {
        fallbackFactory = java.util.Objects.requireNonNull(factory);
        if ((durationMs != 5 && durationMs != 10) || bitrate < 64000 || bitrate > 512000) {
            throw new IllegalArgumentException("Unsupported Opus settings");
        }
        samplesPerChannel = 48 * durationMs;
        this.bitrate=bitrate;
        if(preferNative) {
            try { nativeHandle=nativeCreate(bitrate); }
            catch(LinkageError | RuntimeException unavailable) { nativeHandle=0; }
        }
        if(nativeHandle==0) initJava();
    }

    private void initJava() throws Exception {
        encoder = fallbackFactory.create(bitrate);
    }

    public int samplesPerChannel() { return samplesPerChannel; }
    public synchronized String backend(){return nativeHandle!=0?"libopus":"concentus";}

    public synchronized byte[] encode(short[] interleavedPcm) throws Exception {
        int count=encodeInto(interleavedPcm,output);
        return Arrays.copyOf(output,count);
    }

    public synchronized int encodeInto(short[] interleavedPcm,byte[] destination) throws Exception {
        if(closed)throw new IllegalStateException("Opus encoder closed");
        if (interleavedPcm == null || interleavedPcm.length != samplesPerChannel * 2) {
            throw new IllegalArgumentException("PCM must match one stereo Opus frame");
        }
        if(destination==null||destination.length<1275)throw new IllegalArgumentException("Opus output buffer too small");
        int count=0;
        if(nativeHandle!=0) {
            try { count=nativeEncode(nativeHandle,interleavedPcm,samplesPerChannel,destination); }
            catch(LinkageError | RuntimeException unavailable) { count=0; }
            if(count<=0||count>1275){
                nativeDestroy(nativeHandle);nativeHandle=0;
                initJava();
                System.err.println("OPALDESK_GAMESTREAM_OPUS_JAVA_FALLBACK");
            }
        }
        if(nativeHandle==0)count=encoder.encode(interleavedPcm,samplesPerChannel,destination);
        if(count<=0||count>1275)throw new IllegalStateException("Invalid Opus output");
        return count;
    }

    private static native long nativeCreate(int bitrate);
    private static native int nativeEncode(long handle,short[] pcm,int frames,byte[] output);
    private static native void nativeDestroy(long handle);

    @Override public synchronized void close(){
        if(closed)return;
        closed=true;
        if(nativeHandle!=0){nativeDestroy(nativeHandle);nativeHandle=0;}
        encoder=null;
    }
}
