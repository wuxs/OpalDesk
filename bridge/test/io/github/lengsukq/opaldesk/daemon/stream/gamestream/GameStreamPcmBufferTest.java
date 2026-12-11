package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamPcmBufferTest {
    @Test public void overflowDropsOnlyExcessAndPreservesNewestSamples(){
        GameStreamPcmBuffer buffer=new GameStreamPcmBuffer(5,30,80);
        short[] initial=new short[3840*2];
        for(int i=0;i<3840;i++){initial[2*i]=(short)i;initial[2*i+1]=(short)-i;}
        assertEquals(0,buffer.append(initial));
        short[] extra=new short[240*2];
        for(int i=0;i<240;i++){extra[2*i]=(short)(3840+i);extra[2*i+1]=(short)(-3840-i);}
        assertEquals(240,buffer.append(extra));
        assertEquals(80,buffer.bufferedMs());
        short[] frame=new short[480];
        assertEquals(244,buffer.readFrame(frame));
        assertEquals(240,frame[0]);
        assertEquals(-240,frame[1]);
        assertEquals(483,frame[478]);
        assertEquals(-483,frame[479]);
    }

    @Test public void slowAndFastCaptureClockStayBoundedWithoutFrameDrops(){
        for(int drift:new int[]{-1,1}){
            GameStreamPcmBuffer buffer=new GameStreamPcmBuffer(5,30,80);
            buffer.append(new short[1440*2]);
            short[] frame=new short[480];
            short[] input=new short[(240+drift)*2];
            long correction=0;
            for(int i=0;i<10000;i++){
                assertEquals(0,buffer.append(input));
                int consumed=buffer.readFrame(frame);
                assertTrue(consumed>0);
                correction+=consumed-240;
            }
            assertTrue(buffer.bufferedMs()>=15);
            assertTrue(buffer.bufferedMs()<=50);
            assertTrue(correction*drift>0);
        }
    }
}
