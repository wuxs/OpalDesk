package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;
public class GameStreamNetworkFeedbackTest {
    private byte[] report(int frame,int missing,int got){
        return ByteBuffer.allocate(21).putInt(frame).putShort((short)0).putShort((short)0)
            .putShort((short)missing).putShort((short)10).putShort((short)2)
            .putShort((short)got).putShort((short)1).put((byte)20).put((byte)0).put((byte)1).array();
    }
    @Test public void validatesDeduplicatesAndRateLimits(){
        AtomicLong time=new AtomicLong();AtomicInteger down=new AtomicInteger(),up=new AtomicInteger();
        var f=new GameStreamNetworkFeedback(time::get,new GameStreamNetworkFeedback.Adjustment(){
            public void reduce(){down.incrementAndGet();}
            public void recover(){up.incrementAndGet();}
        });
        time.set(2100);
        assertTrue(f.accept(report(1,4,6)));
        assertEquals(1,down.get());
        assertFalse(f.accept(report(1,4,6)));
        assertTrue(f.accept(report(2,4,6)));
        assertEquals(1,down.get());
        assertFalse(f.accept(report(3,99,6)));
        time.set(18000);f.tick();
        assertEquals(1,up.get());
        assertEquals(2,f.reports());assertEquals(8,f.missing());
    }
}
