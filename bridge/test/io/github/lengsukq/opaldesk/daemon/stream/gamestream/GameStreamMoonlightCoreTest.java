package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Assume;
import org.junit.Test;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import static org.junit.Assert.*;

/** Official Common C client against real Java RTSP, ENet, encrypted audio/video.
 * Synthetic H264 NALs exercise the client depacketizer, not hardware decoding. */
public class GameStreamMoonlightCoreTest {
    @Test public void officialClientConnectsAndReceivesMediaAndSendsInput() throws Exception {
        String library=System.getProperty("opal.gamestream.enet.lib");
        String executable=System.getProperty("opal.gamestream.core.client");
        Assume.assumeTrue(library!=null&&executable!=null);
        System.load(library);
        byte[] key=new byte[16];Arrays.fill(key,(byte)0x42);
        Inet4Address loop=(Inet4Address)InetAddress.getByName("127.0.0.1");
        AtomicInteger keys=new AtomicInteger();
        class Backend implements GameStreamRtspNegotiation.Backend {
            GameStreamUdpChannel video,audio;
            GameStreamEnetTransport enet;
            GameStreamControlPump control;
            GameStreamAudioSender sender;
            GameStreamVideoCipher cipher;
            GameStreamVideoPacketizer packetizer;
            final AtomicBoolean stopped=new AtomicBoolean();
            Thread worker;
            public int port(GameStreamRtspNegotiation.Track track) {
                switch(track){case VIDEO:return video.port();case AUDIO:return audio.port();default:return enet.port();}
            }
            public boolean prepare(GameStreamStreamConfig config)throws Exception{
                assertEquals(7,config.encryptionFlags);
                assertEquals(992,config.packetSize);
                packetizer=new GameStreamVideoPacketizer(config.packetSize,20,config.minFecPackets);
                cipher=new GameStreamVideoCipher(key);
                sender=new GameStreamAudioSender(audio,key,100,config.audioPacketMs,128000,()->{},ignored->{});
                control=new GameStreamControlPump(enet,key,new GameStreamInputDecoder.Target(){
                    public void relative(int dx,int dy){}
                    public void absolute(int x,int y,int maxX,int maxY){}
                    public void button(int b,boolean d){}
                    public void scroll(float h,float v){}
                    public void key(int vk,int mods,boolean down){if(vk==65)keys.incrementAndGet();}
                },()->{},ignored->{});
                return true;
            }
            public boolean play(){
                sender.start();control.start();
                worker=new Thread(()->{
                    try{
                        video.awaitPeer(10000);
                        byte[] frame={0,0,0,1,0x67,0x42,0,0x1f,0,0,0,1,0x68,(byte)0xce,0x06,(byte)0xe2,
                                0,0,0,1,0x65,(byte)0x88,(byte)0x84,0x21};
                        long pts=0;
                        while(!stopped.get()){
                            packetizer.sendFrame(frame,true,pts,p->{
                                try{video.send(cipher.seal(p));}catch(Exception ex){throw new java.io.IOException(ex);}
                            });
                            pts+=16667;Thread.sleep(17);
                        }
                    }catch(Exception ignored){}
                });
                worker.setDaemon(true);worker.start();return true;
            }
            public void release(){
                if(!stopped.compareAndSet(false,true))return;
                if(control!=null)control.close();
                if(sender!=null)sender.close();
                if(video!=null)video.close();
                if(audio!=null)audio.close();
                if(enet!=null)enet.close();
                if(cipher!=null)cipher.close();
                if(worker!=null)worker.interrupt();
            }
        }
        Backend backend=new Backend();
        try(var negotiation=new GameStreamRtspNegotiation(new MoonlightExtensionImpl(),loop.getHostAddress(),GameStreamStreamConfig.Limits.p0(),
                backend,new SecureRandom(),()->System.nanoTime()/1_000_000L)){
            backend.video=new GameStreamUdpChannel(loop,0,loop,negotiation.pingPayload(GameStreamRtspNegotiation.Track.VIDEO));
            backend.audio=new GameStreamUdpChannel(loop,0,loop,negotiation.pingPayload(GameStreamRtspNegotiation.Track.AUDIO));
            backend.enet=new GameStreamEnetTransport(loop,0,loop,Long.parseUnsignedLong(negotiation.connectData()));
            try(var rtsp=new GameStreamRtspTransport(loop,0,loop,negotiation)){
                rtsp.start();
                Process client=new ProcessBuilder(executable,"rtsp://127.0.0.1:"+rtsp.port())
                        .redirectErrorStream(true).start();
                try{
                    assertTrue("Official client timed out",client.waitFor(25,TimeUnit.SECONDS));
                    String output=new String(client.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                    System.out.println(output);
                    assertEquals(output,0,client.exitValue());
                    assertTrue("No real client input",keys.get()>0);
                }finally{client.destroyForcibly();}
            }
        }
    }
}
