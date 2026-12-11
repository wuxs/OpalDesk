package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension.JavaOpusEncoder;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;

/** Session-local Java CBR fallback; no reflection or copies in the audio hot path. */
final class JavaOpusFallback implements JavaOpusEncoder {
    private final OpusEncoder encoder;
    JavaOpusFallback(int bitrate) throws Exception {
        encoder = new OpusEncoder(48000, 2, OpusApplication.OPUS_APPLICATION_RESTRICTED_LOWDELAY);
        encoder.setBitrate(bitrate);
        encoder.setComplexity(2);
        encoder.setUseVBR(false);
        encoder.setUseDTX(false);
        encoder.setForceChannels(2);
    }
    @Override public int encode(short[] pcm, int samplesPerChannel, byte[] output) throws Exception {
        return encoder.encode(pcm,0,samplesPerChannel,output,0,1275);
    }
}
