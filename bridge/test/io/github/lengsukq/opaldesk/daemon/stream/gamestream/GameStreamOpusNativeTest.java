package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamOpusNativeTest {
    @Test public void nativeAndJavaEncodeDecodableCbrFrames()throws Exception{
        String path=System.getProperty("opal.gamestream.enet.lib");
        Assume.assumeTrue(path!=null);
        System.load(path);
        for(boolean nativeBackend:new boolean[]{true,false}){
            for(int ms:new int[]{5,10}){
                try(var encoder=new GameStreamOpusEncoder(ms,128000,nativeBackend,new MoonlightExtensionImpl()::createJavaOpus)){
                    assertEquals(nativeBackend?"libopus":"concentus",encoder.backend());
                    var decoder=new OpusDecoder(48000,2);
                    short[] pcm=new short[ms*96],decoded=new short[pcm.length];
                    byte[] buffer=new byte[1275];
                    int expected=0;
                    for(int f=0;f<200;f++){
                        for(int i=0;i<pcm.length/2;i++){
                            short v=(short)(12000*Math.sin((f*pcm.length/2+i)*2*Math.PI*440/48000));
                            pcm[i*2]=v;pcm[i*2+1]=v;
                        }
                        int count=encoder.encodeInto(pcm,buffer);
                        if(f==0)expected=count;
                        assertEquals(expected,count);
                        assertEquals(ms*48,decoder.decode(buffer,0,count,decoded,0,ms*48,false));
                    }
                }
            }
        }
    }
    @Test public void captureTimestampEstimateAndReset(){
        var clock=new GameStreamCaptureClock();
        clock.observe(0,1_000_000_000L);
        clock.observe(48024,2_000_000_000L);
        assertEquals(1,clock.observations());
        assertEquals(500,clock.ppm(),1);
        clock.observe(0,3_000_000_000L);
        assertEquals(0,clock.observations());
    }
}
