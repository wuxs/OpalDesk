package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamAudioSenderTest {
    @Test public void pcmCaptureCallbackSendsDecodableOpusOverUdp() throws Exception {
        Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
        String token = "abcd0123456789ef";
        byte[] key = new byte[16];
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<String> error = new AtomicReference<>();
        try (var channel = new GameStreamUdpChannel(loop, 0, loop, token);
             var client = new DatagramSocket(0, loop);
             var sender = new GameStreamAudioSender(channel, key, 100, 5, 256000, ready::countDown, error::set, new MoonlightExtensionImpl()::createJavaOpus)) {
            client.setSoTimeout(3000);
            sender.start();
            byte[] ping = ByteBuffer.allocate(20).put(token.getBytes(StandardCharsets.US_ASCII)).putInt(1).array();
            client.send(new DatagramPacket(ping, ping.length, loop, channel.port()));
            assertTrue(ready.await(3, TimeUnit.SECONDS));
            byte[] pcm = new byte[960];
            // Deliberately deliver a partial PCM read, then the remainder.
            sender.onPcm(pcm, 123);
            sender.onPcm(Arrays.copyOfRange(pcm, 123, pcm.length), pcm.length - 123);
            DatagramPacket packet = new DatagramPacket(new byte[1500], 1500);
            client.receive(packet);
            assertEquals(97, packet.getData()[1] & 255);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new IvParameterSpec(ByteBuffer.allocate(16).putInt(100).array()));
            byte[] opus = cipher.doFinal(Arrays.copyOfRange(packet.getData(), 12, packet.getLength()));
            var decoder = new OpusDecoder(48000, 2);
            assertEquals(240, decoder.decode(opus, 0, opus.length, new short[480], 0, 240, false));
            assertNull(error.get());
        }
    }

    @Test public void continuousWirePacingAndTimestamps() throws Exception {
        Inet4Address loop=(Inet4Address)InetAddress.getByName("127.0.0.1");
        String token="abcd0123456789ef";
        CountDownLatch ready=new CountDownLatch(1);
        AtomicReference<String> error=new AtomicReference<>();
        try(var channel=new GameStreamUdpChannel(loop,0,loop,token);
            var client=new DatagramSocket(0,loop);
            var sender=new GameStreamAudioSender(channel,new byte[16],100,5,128000,ready::countDown,error::set,new MoonlightExtensionImpl()::createJavaOpus)){
            client.setSoTimeout(3000);
            sender.start();
            byte[] ping=ByteBuffer.allocate(20).put(token.getBytes(StandardCharsets.US_ASCII)).putInt(1).array();
            client.send(new DatagramPacket(ping,ping.length,loop,channel.port()));
            assertTrue(ready.await(3,TimeUnit.SECONDS));
            Thread source=new Thread(()->{
                byte[] pcm=new byte[960*2];
                sender.onPcm(new byte[960*6],960*6);
                long next=System.nanoTime();
                while(!Thread.currentThread().isInterrupted()){
                    next+=10_000_000L;
                    long wait;
                    while((wait=next-System.nanoTime())>0&&!Thread.currentThread().isInterrupted())
                        java.util.concurrent.locks.LockSupport.parkNanos(wait);
                    if(Thread.currentThread().isInterrupted())return;
                    sender.onPcm(pcm,pcm.length);
                }
            });
            source.setDaemon(true);source.start();
            try{
                int count=0,lastSeq=-1,lastTimestamp=0;
                long first=0,last=0;
                while(count<400){
                    DatagramPacket packet=new DatagramPacket(new byte[1500],1500);
                    client.receive(packet);
                    if((packet.getData()[1]&127)!=97)continue;
                    ByteBuffer header=ByteBuffer.wrap(packet.getData());
                    int seq=Short.toUnsignedInt(header.getShort(2));
                    int stamp=header.getInt(4);
                    if(count>0){assertEquals((lastSeq+1)&65535,seq);assertEquals(lastTimestamp+5,stamp);}
                    else first=System.nanoTime();
                    last=System.nanoTime();lastSeq=seq;lastTimestamp=stamp;count++;
                }
                double packetsPerSecond=399*1e9/(last-first);
                assertTrue("Audio pacing: "+packetsPerSecond,packetsPerSecond>=165&&packetsPerSecond<=215);
                assertTrue(sender.stats()[5]<=80);
                assertTrue(sender.stats()[8]<=15);
                assertNull(error.get());
            }finally{source.interrupt();source.join(1000);}
        }
    }

    @Test public void captureBurstIsBoundedAndRecoversFromUnderrun() throws Exception {
        Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
        String token = "abcd0123456789ef";
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<String> error = new AtomicReference<>();
        try (var channel = new GameStreamUdpChannel(loop,0,loop,token);
             var client = new DatagramSocket(0,loop);
             var sender = new GameStreamAudioSender(channel,new byte[16],100,5,128000,ready::countDown,error::set,new MoonlightExtensionImpl()::createJavaOpus)) {
            sender.start();
            byte[] ping=ByteBuffer.allocate(20).put(token.getBytes(StandardCharsets.US_ASCII)).putInt(1).array();
            client.send(new DatagramPacket(ping,ping.length,loop,channel.port()));
            assertTrue(ready.await(3,TimeUnit.SECONDS));
            byte[] pcm=new byte[960*100];
            Arrays.fill(pcm,(byte)23);
            sender.onPcm(pcm,pcm.length);
            assertTrue(sender.stats()[3]>0);
            assertTrue(sender.stats()[5]<=80);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(sender.stats()[2]==0&&System.nanoTime()<deadline)Thread.sleep(5);
            assertTrue("Expected underrun after finite PCM burst",sender.stats()[2]>0);
            long silent=sender.stats()[1];
            sender.onPcm(pcm,960*10);
            deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(sender.stats()[5]>=50&&System.nanoTime()<deadline)Thread.sleep(5);
            assertTrue(sender.stats()[5]<50);
            assertTrue(sender.stats()[0]>0);
            assertTrue(sender.stats()[1]>=silent);
            assertNull(error.get());
        }
    }
}
