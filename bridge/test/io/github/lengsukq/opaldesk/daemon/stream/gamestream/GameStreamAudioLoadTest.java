package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real UDP audio and encrypted/FEC synthetic video; no Android hardware codec required. */
public class GameStreamAudioLoadTest {
    private static final String TOKEN="abcd0123456789ef";
    private static final byte[] KEY=new byte[16];
    private static final class Result {
        long packets, maxGap, shortGaps, longGaps, first, last;
        int previousSeq=-1,previousTimestamp;
        void accept(DatagramPacket p) {
            long now=System.nanoTime();
            ByteBuffer b=ByteBuffer.wrap(p.getData(),p.getOffset(),p.getLength());
            int seq=Short.toUnsignedInt(b.getShort(2)),ts=b.getInt(4);
            if(packets==0)first=now;
            else {
                assertEquals((previousSeq+1)&65535,seq);
                assertEquals(previousTimestamp+5,ts);
                long gap=now-last;
                maxGap=Math.max(maxGap,gap);
                if(gap<2_000_000L)shortGaps++;
                if(gap>10_000_000L)longGaps++;
            }
            previousSeq=seq;previousTimestamp=ts;last=now;packets++;
        }
        double rate(){return packets<2?0:(packets-1)*1e9/(last-first);}
        @Override public String toString(){return "packets="+packets+" rate="+rate()+" maxGapMs="+maxGap/1e6+" gaps<2ms="+shortGaps+" gaps>10ms="+longGaps;}
    }
    private static void waitUntil(long deadline) throws InterruptedException {
        long left;
        while((left=deadline-System.nanoTime())>0){
            LockSupport.parkNanos(left);
            if(Thread.interrupted())throw new InterruptedException();
        }
    }
    private static void ping(DatagramSocket client,GameStreamUdpChannel channel,Inet4Address loop)throws Exception{
        byte[] p=ByteBuffer.allocate(20).put(TOKEN.getBytes(StandardCharsets.US_ASCII)).putInt(1).array();
        client.send(new DatagramPacket(p,p.length,loop,channel.port()));
    }
    private static Thread worker(String name,AtomicReference<Throwable> error,Throwing body){
        Thread t=new Thread(()->{
            try{body.run();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            catch(Throwable ex){error.compareAndSet(null,ex);}
        },name);
        t.setDaemon(true);t.start();return t;
    }
    private interface Throwing{void run()throws Exception;}
    private static void stop(Thread t)throws InterruptedException{if(t!=null){t.interrupt();t.join(3000);assertFalse(t.isAlive());}}
    private static void loadNative(){
        String library=System.getProperty("opal.gamestream.enet.lib");
        Assume.assumeTrue(library!=null);
        System.load(library);
        GameStreamVideoFec.enableNative();
    }
    @Test public void compareCaptureDrivenAndTimedSender()throws Exception{
        loadNative();
        Result driven=runAudio(false,2,false);
        Result timed=runAudio(true,2,false);
        System.out.println("capture-driven: "+driven);
        System.out.println("timed: "+timed);
        assertTrue(driven.packets>300&&timed.packets>300);
        // The capture source delivers four frames each 20ms. A direct sender
        // intentionally emits bursts; the timed pipeline should spread them.
        assertTrue("Expected capture-driven bursts",driven.shortGaps>driven.packets/3);
        assertTrue("Timed mode should reduce bursts",timed.shortGaps<driven.shortGaps);
    }
    @Test public void concurrentAudioVideoSoak()throws Exception{
        loadNative();
        int seconds=Integer.getInteger("opal.gamestream.soak.seconds",0);
        Assume.assumeTrue(seconds>=1&&seconds<=600);
        Result timed=runAudio(true,seconds,true);
        System.out.println("Concurrent soak "+seconds+"s: "+timed);
        assertTrue("Sustained data rate",timed.rate()>=185&&timed.rate()<=215);
        assertTrue("Excessive long gaps",timed.longGaps<timed.packets/20+5);
    }
    private static Result runAudio(boolean timed,int seconds,boolean withVideo)throws Exception{
        Inet4Address loop=(Inet4Address)InetAddress.getByName("127.0.0.1");
        var error=new AtomicReference<Throwable>();
        var ready=new CountDownLatch(1);
        var videoPackets=new AtomicLong();
        try(var audioChannel=new GameStreamUdpChannel(loop,0,loop,TOKEN);
            var audioClient=new DatagramSocket(0,loop);
            var videoChannel=new GameStreamUdpChannel(loop,0,loop,TOKEN);
            var videoClient=new DatagramSocket(0,loop);
            var sender=new GameStreamAudioSender(audioChannel,KEY,100,5,128000,ready::countDown,
                message->error.compareAndSet(null,new AssertionError(message)));
            var directEncoder=new GameStreamOpusEncoder(5,128000);
            var directPacketizer=new GameStreamAudioPacketizer(KEY,100,5);
            var cipher=new GameStreamVideoCipher(KEY)){
            assertEquals("libopus",sender.backend());
            audioClient.setSoTimeout(500);
            videoClient.setSoTimeout(500);
            if(timed){sender.start();ping(audioClient,audioChannel,loop);assertTrue(ready.await(3,TimeUnit.SECONDS));}
            else{ping(audioClient,audioChannel,loop);audioChannel.awaitPeer(3000);}
            long start=System.nanoTime(),deadline=start+seconds*1_000_000_000L;
            Thread capture=worker("SoakCapture",error,()->{
                short[] pcm=new short[480];
                byte[] raw=new byte[960*4];
                byte[] opus=new byte[1275];
                long next=start;
                long frame=0;
                while(System.nanoTime()<deadline){
                    for(int j=0;j<4;j++){
                        for(int i=0;i<240;i++){
                            short sample=(short)(12000*Math.sin((frame*240+i)*2*Math.PI*440/48000));
                            pcm[i*2]=sample;pcm[i*2+1]=sample;
                        }
                        if(timed){
                            int base=j*960;
                            for(int i=0;i<480;i++){raw[base+2*i]=(byte)pcm[i];raw[base+2*i+1]=(byte)(pcm[i]>>8);}
                        }else{
                            int n=directEncoder.encodeInto(pcm,opus);
                            directPacketizer.sendOpus(opus,n,audioChannel::send);
                        }
                        frame++;
                    }
                    if(timed){sender.onPcm(raw,raw.length);sender.onCaptureTimestamp(frame*240,next+1);}
                    next+=20_000_000L;waitUntil(next);
                }
            });
            Thread video=null,drain=null;
            try{
                if(withVideo){
                    videoChannel.preferVideo();ping(videoClient,videoChannel,loop);videoChannel.awaitPeer(3000);
                    drain=worker("SoakVideoReceive",error,()->{
                        byte[] buf=new byte[1500];DatagramPacket p=new DatagramPacket(buf,buf.length);
                        while(!Thread.currentThread().isInterrupted()&&System.nanoTime()<deadline+500_000_000L){
                            try{p.setLength(buf.length);videoClient.receive(p);videoPackets.incrementAndGet();}
                            catch(SocketTimeoutException ignored){}
                        }
                    });
                    video=worker("SoakVideoSend",error,()->{
                        var packetizer=new GameStreamVideoPacketizer(1392,20,2);
                        byte[] nal=new byte[33000];nal[3]=1;nal[4]=0x65;
                        long next=start,pts=0;
                        while(System.nanoTime()<deadline){
                            var pacer=new GameStreamVideoPacer(packetizer.estimatedPackets(nal.length),60);
                            packetizer.sendFrame(nal,true,pts,p->{
                                try{
                                    long delay=pacer.delayNs(System.nanoTime());
                                    if(delay>0)LockSupport.parkNanos(delay);
                                    videoChannel.send(cipher.seal(p));
                                }catch(Exception ex){throw new java.io.IOException(ex);}
                            });
                            pts+=16667;next+=16_666_667L;waitUntil(next);
                        }
                    });
                }
                Result result=new Result();
                byte[] bytes=new byte[1500];DatagramPacket p=new DatagramPacket(bytes,bytes.length);
                while(System.nanoTime()<deadline){
                    try{p.setLength(bytes.length);audioClient.receive(p);}
                    catch(SocketTimeoutException ignored){continue;}
                    if((bytes[1]&127)==97)result.accept(p);
                    if(error.get()!=null)throw new AssertionError(error.get());
                }
                assertNull(error.get());
                if(timed){
                    long[] stats=sender.stats();
                    assertTrue(stats[5]<=80&&stats[8]<=15);
                    System.out.println("sender backend="+sender.backend()+" sent="+stats[0]+" drops="+stats[3]+" starvation="+stats[9]+" maxEncodeUs="+stats[19]+" maxWireUs="+stats[17]);
                }
                if(withVideo)assertTrue("Video concurrent traffic missing",videoPackets.get()>seconds*100);
                return result;
            }finally{stop(capture);stop(video);stop(drain);}
        }
    }
}
