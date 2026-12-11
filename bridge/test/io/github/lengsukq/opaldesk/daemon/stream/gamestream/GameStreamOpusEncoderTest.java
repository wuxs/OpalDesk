package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class GameStreamOpusEncoderTest {
    @Test public void realStereoOpusRoundTripForBothDurations() throws Exception {
        for (int ms : new int[]{5,10}) {
            var encoder = new GameStreamOpusEncoder(ms, 256000, false, new MoonlightExtensionImpl()::createJavaOpus);
            var decoder = new OpusDecoder(48000, 2);
            int samples = ms * 48;
            short[] pcm = new short[samples * 2];
            for (int i = 0; i < pcm.length; i++) pcm[i] = (short)(8000 * Math.sin(i * 0.1));
            int size = -1;
            for (int frame = 0; frame < 8; frame++) {
                byte[] packet = encoder.encode(pcm);
                assertTrue(packet.length > 0);
                if (size < 0) size = packet.length;
                assertEquals(size, packet.length);
                short[] decoded = new short[samples * 2];
                assertEquals(samples, decoder.decode(packet, 0, packet.length, decoded, 0, samples, false));
            }
            assertThrows(IllegalArgumentException.class, () -> encoder.encode(new short[4]));
        }
    }

    @Test public void partialReadsProduceExactFramesAndResetClearsPendingData() throws Exception {
        var framer = new GameStreamPcmFramer(5);
        byte[] bytes = new byte[1920];
        Arrays.fill(bytes, (byte)0x12);
        ArrayList<short[]> frames = new ArrayList<>();
        framer.append(Arrays.copyOfRange(bytes, 0, 3), 3, frames::add);
        assertTrue(frames.isEmpty());
        framer.append(Arrays.copyOfRange(bytes, 3, bytes.length), bytes.length - 3, frames::add);
        assertEquals(2, frames.size());
        assertEquals(480, frames.get(0).length);
        for (short value : frames.get(0)) assertEquals((short)0x1212, value);
        framer.append(new byte[]{42}, 1, frames::add);
        framer.reset();
        framer.append(new byte[960], 960, frames::add);
        assertEquals(3, frames.size());
        assertEquals(0, frames.get(2)[0]);
    }
}
