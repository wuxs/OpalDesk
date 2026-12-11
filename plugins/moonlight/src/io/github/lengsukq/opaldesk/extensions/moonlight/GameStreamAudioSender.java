package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.lengsukq.opaldesk.daemon.audio.AudioStreamCapturer;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Session-local capture callback -> PCM framing -> Opus -> encrypted UDP audio.
 * Capture, encoding and network pacing are independent. Only the network worker
 * assigns RTP sequence numbers and timestamps.
 * The session owner is responsible for exclusive audio capture and stopping AudioRecord.
 */
public final class GameStreamAudioSender implements AudioStreamCapturer.PcmListener, AutoCloseable {
    private static final int ENCODED_CAPACITY = 3;
    private final Object lock = new Object();
    private final GameStreamPcmBuffer pcmBuffer;
    private final ArrayDeque<EncodedFrame> encoded = new ArrayDeque<>(ENCODED_CAPACITY);
    private final ArrayDeque<EncodedFrame> free = new ArrayDeque<>(ENCODED_CAPACITY+2);
    private static final class EncodedFrame {
        final byte[] data=new byte[1275];
        boolean silent;
        int length;
        long queuedAt;
    }

    @Override public void onCaptureTimestamp(long framePosition,long nanoTime){
        synchronized(lock){if(!closed)captureClock.observe(framePosition,nanoTime);}
    }
    private final GameStreamCaptureClock captureClock=new GameStreamCaptureClock();
    private final GameStreamUdpChannel channel;
    private final GameStreamPcmFramer framer;
    private final GameStreamOpusEncoder encoder;
    private final GameStreamAudioPacketizer packetizer;
    private final int durationMs;
    private final byte[] fallbackSilence;
    private final Runnable onPeerReady;
    private final Consumer<String> failure;
    private volatile boolean closed;
    private boolean ready;
    private boolean primed;
    private long silentFrames, underflows, droppedSamples, latePackets, sentFrames;
    private long maxSendGapNs, maxEncodeNs;
    private long encoderStarvations, correctedSamples, gapsOver10, gapsOver20, gapsOver40;
    private long generation;
    private long primarySentNs;
    private long maxCaptureNs,maxWireNs,maxEncodedWaitNs,totalEncodeNs,totalWireNs,encodedFrames;
    private final GameStreamPcmFramer.Consumer pcmConsumer=this::acceptPcmFrame;
    private void acceptPcmFrame(short[] frame){
        synchronized(lock){
            if(closed||!ready)return;
            droppedSamples+=pcmBuffer.append(frame);
            lock.notifyAll();
        }
    }
    public String backend(){return encoder.backend();}
    public long[] stats() {
        synchronized(lock) { return new long[]{sentFrames,silentFrames,underflows,
                droppedSamples/(48L*durationMs),latePackets,pcmBuffer.bufferedMs(),
                maxSendGapNs/1_000_000L,maxEncodeNs/1_000_000L,encoded.size()*durationMs,
                encoderStarvations,correctedSamples,gapsOver10,gapsOver20,gapsOver40,
                captureClock.observations(),Math.round(captureClock.ppm()),
                maxCaptureNs/1000,maxWireNs/1000,maxEncodedWaitNs/1000,
                encodedFrames==0?0:totalEncodeNs/encodedFrames/1000,sentFrames==0?0:totalWireNs/sentFrames/1000}; }
    }
    private Thread worker, encodeWorker;

    public GameStreamAudioSender(GameStreamUdpChannel channel, byte[] key, int keyId,
            int durationMs, int bitrate, Runnable onPeerReady, Consumer<String> failure) throws Exception {
        this(channel, key, keyId, durationMs, bitrate, onPeerReady, failure,
                b -> io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime.moonlight().createJavaOpus(b));
    }

    GameStreamAudioSender(GameStreamUdpChannel channel, byte[] key, int keyId,
            int durationMs, int bitrate, Runnable onPeerReady, Consumer<String> failure,
            GameStreamOpusEncoder.FallbackFactory fallbackFactory) throws Exception {
        this.channel = Objects.requireNonNull(channel);
        this.onPeerReady = Objects.requireNonNull(onPeerReady);
        this.failure = Objects.requireNonNull(failure);
        this.framer = new GameStreamPcmFramer(durationMs);
        this.encoder = new GameStreamOpusEncoder(durationMs, bitrate, true, fallbackFactory);
        this.packetizer = new GameStreamAudioPacketizer(key, keyId, durationMs);
        this.durationMs = durationMs;
        this.pcmBuffer = new GameStreamPcmBuffer(durationMs,30,80);
        for(int i=0;i<ENCODED_CAPACITY+2;i++)free.add(new EncodedFrame());
        // A valid CBR Opus silence packet is always available if the encoder
        // is descheduled. It uses the same negotiated duration and bitrate.
        this.fallbackSilence = encoder.encode(new short[durationMs * 48 * 2]);
        channel.preferAudio();
    }

    public void start() {
        synchronized (lock) {
            if (closed || worker != null) throw new IllegalStateException("Audio sender unavailable");
            worker = new Thread(this::run, "OpalGameStreamAudio");
            worker.setDaemon(true);
            worker.start();
        }
    }

    @Override public void onPcm(byte[] pcm, int length) {
        synchronized (lock) {
            if (!ready || closed) return;
        }
        try {
            long start=System.nanoTime();
            framer.appendReusable(pcm,length,pcmConsumer);
            synchronized(lock){maxCaptureNs=Math.max(maxCaptureNs,System.nanoTime()-start);}
        } catch (Exception error) {
            onAudioStateChanged(false);
        }
    }

    @Override public void onAudioStateChanged(boolean active) {
        if (!active && !closed) {
            framer.reset();
            synchronized (lock) {
                generation++; pcmBuffer.clear(); captureClock.reset();
                while(!encoded.isEmpty())free.addLast(encoded.removeFirst());
                primed=false; lock.notifyAll();
            }
        }
    }

    private void encodeLoop() {
        try {
            setAudioPriority(false);
            short[] frame = new short[durationMs*48*2];
            while(!closed) {
                boolean silent;
                long epoch;
                EncodedFrame slot;
                synchronized(lock) {
                    while(!closed&&(encoded.size()>=ENCODED_CAPACITY||free.isEmpty()))lock.wait();
                    if(closed)return;
                    slot=free.removeFirst();
                    if(!primed&&pcmBuffer.canPrime())primed=true;
                    int consumed=primed?pcmBuffer.readFrame(frame,captureClock.ppm()):0;
                    if(primed&&consumed==0){primed=false;underflows++;}
                    silent=consumed==0;
                    if(silent)java.util.Arrays.fill(frame,(short)0);
                    else correctedSamples+=consumed-48L*durationMs;
                    epoch=generation;
                }
                long begin=System.nanoTime();
                slot.length=encoder.encodeInto(frame,slot.data);
                slot.silent=silent;
                long cost=System.nanoTime()-begin;
                synchronized(lock) {
                    if(closed)return;
                    maxEncodeNs=Math.max(maxEncodeNs,cost);
                    totalEncodeNs+=cost;encodedFrames++;
                    slot.queuedAt=System.nanoTime();
                    if(epoch==generation)encoded.addLast(slot);
                    else free.addLast(slot);
                    lock.notifyAll();
                }
            }
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
        }catch(Exception error){
            if(!closed)fail("GameStream audio encoder failed: "+error.getClass().getSimpleName());
        }
    }

    private static void setAudioPriority(boolean sender) {
        try {
            android.os.Process.setThreadPriority(sender?android.os.Process.THREAD_PRIORITY_URGENT_AUDIO:
                    android.os.Process.THREAD_PRIORITY_AUDIO);
        }catch(RuntimeException|LinkageError ignored){
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);}
            catch(RuntimeException|LinkageError ignoredAgain){}
        }
    }

    private void run() {
        try {
            setAudioPriority(true);
            channel.awaitPeer(10000);
            synchronized (lock) {
                if (closed) return;
                ready = true;
                encodeWorker=new Thread(this::encodeLoop,"OpalGameStreamOpus");
                encodeWorker.setDaemon(true);
                encodeWorker.start();
            }
            onPeerReady.run();
            synchronized(lock){
                long until=System.nanoTime()+25_000_000L;
                long left;
                while(!closed&&encoded.size()<2&&(left=until-System.nanoTime())>0)
                    java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(lock,left);
            }
            GameStreamAudioClock clock = new GameStreamAudioClock(durationMs, System.nanoTime());
            long lastSent = 0;
            while (!closed) {
                clock.await();
                if(closed)return;
                EncodedFrame frame;
                synchronized(lock){
                    frame=encoded.pollFirst();
                    if(frame==null)encoderStarvations++;
                    if(frame==null||frame.silent)silentFrames++;
                    if(frame!=null)maxEncodedWaitNs=Math.max(maxEncodedWaitNs,System.nanoTime()-frame.queuedAt);
                    lock.notifyAll();
                }
                primarySentNs=0;
                long wireStart=System.nanoTime();
                try {
                    packetizer.sendOpus(frame==null?fallbackSilence:frame.data,
                        frame==null?fallbackSilence.length:frame.length,packet->{
                        channel.send(packet);
                        if((packet[1]&127)==97)primarySentNs=System.nanoTime();
                    });
                }finally{
                    synchronized(lock){if(frame!=null&&!closed)free.addLast(frame);lock.notifyAll();}
                }
                long wireCost=System.nanoTime()-wireStart;
                long sentAt=primarySentNs;
                synchronized(lock) {
                    sentFrames++;
                    totalWireNs+=wireCost;maxWireNs=Math.max(maxWireNs,wireCost);
                    if(clock.advance(sentAt))latePackets++;
                    if(lastSent!=0){
                        long gap=sentAt-lastSent;
                        maxSendGapNs=Math.max(maxSendGapNs,gap);
                        if(gap>10_000_000L)gapsOver10++;
                        if(gap>20_000_000L)gapsOver20++;
                        if(gap>40_000_000L)gapsOver40++;
                    }
                    lastSent=sentAt;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception error) {
            if (!closed) fail("GameStream audio sender failed: " + error.getClass().getSimpleName());
        } finally {
            close();
        }
    }

    private void fail(String reason) {
        boolean notify = stop();
        if (notify) failure.accept(reason);
    }

    private boolean stop() {
        Thread thread, coding;
        synchronized (lock) {
            if (closed) return false;
            closed = true;
            ready = false;
            pcmBuffer.clear(); encoded.clear();
            thread = worker;
            coding = encodeWorker;
            lock.notifyAll();
        }
        channel.close();
        if (thread != null && thread != Thread.currentThread()) thread.interrupt();
        if (coding != null && coding != Thread.currentThread()) coding.interrupt();
        packetizer.close();
        encoder.close();
        return true;
    }

    @Override public void close() {
        stop();
    }
}
