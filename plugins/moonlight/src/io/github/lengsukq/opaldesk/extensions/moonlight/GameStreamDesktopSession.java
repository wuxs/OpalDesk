package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities;

import android.content.Context;
import io.github.lengsukq.opaldesk.daemon.audio.AudioStreamCapturer;
import java.net.Inet4Address;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One authenticated launch owns every media resource until cleanup finishes. */
final class GameStreamDesktopSession implements GameStreamRtspNegotiation.Backend, io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightSession {
    final String fingerprint;
    private final GameStreamDesktopResources desktop;
    private final Context context;
    private final Inet4Address bind, peer;
    private final byte[] key;
    private final int keyId, audioBitrate;
    private final boolean splitAudio;
    private final Supplier<Collection<Integer>> audioUids;
    private final GameStreamEncoderCapabilities capabilities;
    private final Consumer<io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightSession> ended;
    private final AtomicBoolean closing = new AtomicBoolean();
    private final AtomicBoolean failureScheduled = new AtomicBoolean();
    private final java.util.concurrent.CountDownLatch drained = new java.util.concurrent.CountDownLatch(1);
    private volatile GameStreamRtspTransport rtsp;
    private GameStreamUdpChannel audioChannel, videoChannel;
    private GameStreamEnetTransport controlTransport;
    private GameStreamVideoSender video;
    private GameStreamAudioSender audio;
    private GameStreamDesktopInput input;
    private GameStreamControlPump control;
    private GameStreamNetworkFeedback feedback;
    private AudioStreamCapturer capture;
    private volatile boolean playing;
    private long startedAtNs;
    private long lastAudioDiagnosticNs;
    private java.util.concurrent.ScheduledExecutorService audioRetry;
    private final GameStreamWifiLatency wifiLatency=new GameStreamWifiLatency();

    GameStreamDesktopSession(String fingerprint, GameStreamDesktopResources desktop, Context context,
            Inet4Address bind, Inet4Address peer, byte[] key, int keyId, int audioBitrate,
            boolean splitAudio, Supplier<Collection<Integer>> audioUids, GameStreamEncoderCapabilities capabilities,
            Consumer<io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightSession> ended) {
        this.fingerprint=fingerprint; this.desktop=desktop; this.context=context;
        this.bind=bind; this.peer=peer; this.key=key.clone(); this.keyId=keyId;
        this.audioBitrate=audioBitrate; this.splitAudio=splitAudio; this.audioUids=audioUids; this.capabilities=capabilities; this.ended=ended;
    }

    @Override public String fingerprint() { return fingerprint; }
    @Override public int inputFeatureFlags(){return 1;}

    public synchronized String open() throws Exception {
        if (closing.get() || rtsp!=null) throw new IllegalStateException("Launch unavailable");
        var negotiation=new GameStreamRtspNegotiation(peer.getHostAddress(),
                capabilities.limits(),this,new SecureRandom(),()->System.nanoTime()/1_000_000L);
        audioChannel=new GameStreamUdpChannel(bind,48000,peer,negotiation.pingPayload(GameStreamRtspNegotiation.Track.AUDIO));
        videoChannel=new GameStreamUdpChannel(bind,47998,peer,negotiation.pingPayload(GameStreamRtspNegotiation.Track.VIDEO));
        videoChannel.preferVideo();
        controlTransport=new GameStreamEnetTransport(bind,47999,peer,Long.parseUnsignedLong(negotiation.connectData()));
        rtsp=new GameStreamRtspTransport(bind,48010,peer,negotiation);
        rtsp.start();
        return "rtsp://"+bind.getHostAddress()+":"+rtsp.port();
    }

    @Override public synchronized int port(GameStreamRtspNegotiation.Track track) {
        if(closing.get())return -1;
        switch(track){
            case AUDIO:return audioChannel==null?-1:audioChannel.port();
            case VIDEO:return videoChannel==null?-1:videoChannel.port();
            case CONTROL:return controlTransport==null?-1:controlTransport.port();
            default:return -1;
        }
    }

    @Override public synchronized boolean prepare(GameStreamStreamConfig config) throws Exception {
        if(closing.get()||video!=null||config==null||!capabilities.supports(config)
                ||(config.encryptionFlags&7)!=7||!config.encryptedAudio)return false;
        video=new GameStreamVideoSender(videoChannel,new GameStreamVideoPacketizer(config.packetSize,20,config.minFecPackets),
                desktop::requestIdr,this::fail,new GameStreamVideoCipher(key));
        video.setOversizeRecovery(desktop::reduceBitrate);
        video.setPacingFps(config.fps);
        if(!desktop.prepare(config,video)||closing.get())return false;
        input=new GameStreamDesktopInput(desktop);
        control=new GameStreamControlPump(controlTransport,key,input,desktop::requestIdr,this::fail);
        feedback=new GameStreamNetworkFeedback(()->System.nanoTime()/1_000_000L,new GameStreamNetworkFeedback.Adjustment(){
            public void reduce(){desktop.reduceBitrate();}
            public void recover(){desktop.recoverBitrate();}
        });
        control.setNetworkFeedback(feedback);
        audio=new GameStreamAudioSender(audioChannel,key,keyId,config.audioPacketMs,audioBitrate,()->{},this::fail);
        capture=AudioStreamCapturer.forPcm(context,audio);
        Arrays.fill(key,(byte)0);
        return true;
    }

    @Override public synchronized boolean play() {
        if(closing.get()||playing||video==null||capture==null||!desktop.isReady())return false;
        wifiLatency.acquire(context);
        if(!capture.start(splitAudio,splitAudio?audioUids.get():null))
            System.err.println("OPALDESK_GAMESTREAM_AUDIO_SILENCE");
        if(closing.get())return false;
        audio.start();video.start();control.start();
        startedAtNs=System.nanoTime();
        playing=true;
        audioRetry=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->{
            Thread t=new Thread(r,"OpalGameStreamAudioRetry");t.setDaemon(true);return t;
        });
        audioRetry.scheduleWithFixedDelay(this::retryCapture,3,3,java.util.concurrent.TimeUnit.SECONDS);
        return true;
    }

    private synchronized void retryCapture(){
        if(closing.get()||!playing||capture==null)return;
        if(!capture.isActive()) {
            try { capture.start(splitAudio,splitAudio?audioUids.get():null); }
            catch(RuntimeException ignored){}
        }
        // Reuse the existing maintenance thread; no extra work on PCM capture,
        // Opus encoding or UDP pacing threads. Persist counters for feedback reports.
        long now=System.nanoTime();
        if(audio!=null && (lastAudioDiagnosticNs==0L || now-lastAudioDiagnosticNs>=30_000_000_000L)) {
            lastAudioDiagnosticNs=now;
            long[] a=audio.stats();
            System.out.println("OPALDESK_GAMESTREAM_AUDIO_DIAG active="+capture.isActive()
                    +" backend="+audio.backend()+" packets="+a[0]+" silent="+a[1]
                    +" underflows="+a[2]+" dropped="+a[3]+" late="+a[4]
                    +" bufferedMs="+a[5]+" maxGapMs="+a[6]+" maxEncodeMs="+a[7]
                    +" encodedBufferedMs="+a[8]+" starvation="+a[9]
                    +" gapsOver20Ms="+a[12]+" gapsOver40Ms="+a[13]
                    +" capturePpm="+a[15]+" maxWireUs="+a[17]);
        }
    }

    public boolean isPlaying(){return playing&&!closing.get();}
    public synchronized org.json.JSONObject stats() throws org.json.JSONException {
        var out=new org.json.JSONObject();
        if(!isPlaying()||video==null)return out;
        long elapsed=Math.max(1L,(System.nanoTime()-startedAtNs)/1_000_000L);
        out.put("elapsedMs",elapsed);
        out.put("frames",video.framesSent());
        out.put("avgFps",video.framesSent()*1000.0/elapsed);
        out.put("wireKbps",video.bytesSent()*8.0/elapsed);
        out.put("encoderKbps",desktop.currentBitrate());
        var g=desktop.geometry();
        if(g!=null){out.put("width",g.width);out.put("height",g.height);out.put("dpi",g.dpi);out.put("fps",g.fps);}
        out.put("droppedFrames",video.droppedFrames());
        out.put("audioCaptureActive",capture!=null&&capture.isActive());
        out.put("wifiLatencyLockHeld",wifiLatency.held());
        if(audio!=null){
            long[] a=audio.stats();
            out.put("audioPackets",a[0]);out.put("audioSilentFrames",a[1]);
            out.put("audioUnderflows",a[2]);out.put("audioDroppedFrames",a[3]);
            out.put("audioLatePackets",a[4]);out.put("audioBufferedMs",a[5]);
            out.put("audioMaxSendGapMs",a[6]);out.put("audioMaxEncodeMs",a[7]);
            out.put("audioPacketsPerSecond",a[0]*1000.0/elapsed);
            out.put("audioEncodedBufferedMs",a[8]);out.put("audioEncoderStarvations",a[9]);
            out.put("audioClockCorrectedSamples",a[10]);
            out.put("audioGapsOver10Ms",a[11]);out.put("audioGapsOver20Ms",a[12]);
            out.put("audioGapsOver40Ms",a[13]);
            out.put("audioBackend",audio.backend());
            out.put("audioCaptureClockObservations",a[14]);out.put("audioCaptureClockPpm",a[15]);
            out.put("audioCaptureMaxUs",a[16]);out.put("audioWireMaxUs",a[17]);out.put("audioQueueMaxUs",a[18]);
            out.put("audioEncodeAvgUs",a[19]);out.put("audioWireAvgUs",a[20]);
        }
        out.put("fecReports",feedback==null?0:feedback.reports());
        return out;
    }
    public boolean awaitDrained(long millis) {
        try { return drained.await(millis,java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
    }
    int displayId(){return closing.get()?-1:desktop.displayId();}
    public GameStreamDesktopResources.Geometry geometry(){return closing.get()?null:desktop.geometry();}

    public synchronized void syncAudioUids(){
        if(!closing.get()&&playing&&splitAudio&&capture!=null)capture.updateTargetUids(audioUids.get());
    }

    private void fail(String reason){
        // Never clean up the encoder or recorder from their own callbacks.
        if(closing.get()||!failureScheduled.compareAndSet(false,true))return;
        System.err.println("OPALDESK_GAMESTREAM_END "+reason);
        Thread thread=new Thread(this::close,"OpalGameStreamCleanup");
        thread.setDaemon(true);thread.start();
    }

    @Override public void release(){close();}

    @Override public void close(){
        if(!closing.compareAndSet(false,true))return;
        // Do not hold the session monitor while taking the RTSP negotiation monitor.
        GameStreamRtspTransport launchTransport;
        synchronized(this){launchTransport=rtsp;}
        closeQuietly(launchTransport);
        synchronized(this){
            playing=false;
            if(audioRetry!=null)audioRetry.shutdownNow();
            closeQuietly(wifiLatency);
            closeQuietly(control);
            closeQuietly(input);
            closeQuietly(audio);
            if(capture!=null)try{capture.stop();}catch(RuntimeException ignored){}
            closeQuietly(video);
            closeQuietly(controlTransport);
            closeQuietly(audioChannel);
            closeQuietly(videoChannel);
            Arrays.fill(key,(byte)0);
            // Release the shared lease only after all input/audio/media owners stop.
            closeQuietly(desktop);
        }
        try { ended.accept(this); } finally { drained.countDown(); }
    }
    private static void closeQuietly(AutoCloseable resource){
        if(resource!=null)try{resource.close();}catch(Exception ignored){}
    }
}
