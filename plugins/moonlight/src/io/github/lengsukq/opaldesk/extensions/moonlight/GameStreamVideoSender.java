package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import io.github.lengsukq.opaldesk.daemon.sink.RemoteStreamSink;
import io.github.lengsukq.opaldesk.daemon.stream.OpalCastProtocol;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Adapts the production hardware encoder's listener to GameStream RTP.
 * A bounded queue keeps FEC and UDP work off the MediaCodec drain thread.
 * Only start when the authenticated desktop lease has been prepared.
 */
public final class GameStreamVideoSender implements RemoteStreamSink.FrameListener, AutoCloseable {
    private static final int QUEUE_LIMIT = 3;
    private static final int MAX_FRAME = 2 * 1024 * 1024;
    private static final int MAX_CONFIG = 64 * 1024;
    private final Object lock = new Object();
    private final ArrayDeque<Frame> queue = new ArrayDeque<>(QUEUE_LIMIT);
    private final ArrayDeque<byte[]> framePool = new ArrayDeque<>(QUEUE_LIMIT + 1);
    private final GameStreamUdpChannel channel;
    private final GameStreamVideoPacketizer packetizer;
    private final Runnable requestIdr;
    private final Consumer<String> failure;
    private final GameStreamVideoCipher cipher;
    private byte[] config = new byte[0];
    private boolean ready, needIdr = true, idrRequested;
    private int consecutiveOversize;
    private long idrDeadlineNs;
    private volatile long oversizeDrops, queueDrops, framesSent, bytesSent;
    private Runnable reduceBitrate = () -> {};
    private volatile boolean closed;
    private Thread worker;

    private static final class Frame {
        final byte[] bytes;
        final int length;
        final boolean key;
        final long pts;
        Frame(byte[] bytes, int length, boolean key, long pts) {
            this.bytes = bytes; this.length = length; this.key = key; this.pts = pts;
        }
    }

    public long framesSent() { return framesSent; }
    public long bytesSent() { return bytesSent; }
    public long droppedFrames() { return oversizeDrops + queueDrops; }

    // Only accessed under lock. Keep bounded memory; no stale pooled bytes reach the wire.
    private byte[] acquire(int length) {
        byte[] best = null;
        for (byte[] bytes : framePool) if (bytes.length >= length && (best == null || bytes.length < best.length)) best = bytes;
        if (best != null) { framePool.remove(best); return best; }
        int capacity = 4096;
        while (capacity < length) capacity <<= 1;
        return new byte[capacity];
    }
    private void recycle(Frame frame) {
        if (!closed && framePool.size() < QUEUE_LIMIT + 1) framePool.addLast(frame.bytes);
    }
    private void clearQueue() {
        Frame frame;
        while ((frame = queue.pollFirst()) != null) recycle(frame);
    }

    public void setOversizeRecovery(Runnable reduceBitrate) {
        this.reduceBitrate = Objects.requireNonNull(reduceBitrate);
    }

    private volatile int pacingFps;
    public void setPacingFps(int fps){pacingFps=fps;}

    public GameStreamVideoSender(GameStreamUdpChannel channel, GameStreamVideoPacketizer packetizer,
            Runnable requestIdr, Consumer<String> failure) {
        this(channel, packetizer, requestIdr, failure, null);
    }

    public GameStreamVideoSender(GameStreamUdpChannel channel, GameStreamVideoPacketizer packetizer,
            Runnable requestIdr, Consumer<String> failure, GameStreamVideoCipher cipher) {
        this.channel = Objects.requireNonNull(channel);
        this.packetizer = Objects.requireNonNull(packetizer);
        this.requestIdr = Objects.requireNonNull(requestIdr);
        this.failure = Objects.requireNonNull(failure);
        this.cipher = cipher;
    }

    public void start() {
        synchronized (lock) {
            if (closed || worker != null) throw new IllegalStateException("Video sender unavailable");
            worker = new Thread(this::run, "OpalGameStreamVideo");
            worker.setDaemon(true);
            worker.start();
        }
    }

    @Override public void onVideoConfig(OpalCastProtocol.VideoConfig value, long timestampUs) {
        if (value == null || value.csdAnnexB.length == 0 || value.csdAnnexB.length > MAX_CONFIG
                || !GameStreamVideoPacketizer.hasStartCode(value.csdAnnexB)) return;
        synchronized (lock) {
            if (closed || Arrays.equals(config, value.csdAnnexB)) return;
            config = value.csdAnnexB.clone();
            clearQueue();
            needIdr = true;
            idrRequested = false;
            lock.notifyAll();
        }
    }

    @Override public void onVideoFrame(byte[] bytes, int flags, long timestampUs) {
        if (bytes != null) enqueue(bytes, bytes.length, flags, timestampUs);
    }

    @Override public void onVideoFrame(byte[] bytes, int length, int flags, long timestampUs,
            Consumer<byte[]> release) {
        try { enqueue(bytes, length, flags, timestampUs); }
        finally { if (bytes != null && release != null) release.accept(bytes); }
    }

    private void enqueue(byte[] bytes, int length, int flags, long pts) {
        if (bytes == null || length < 4 || length > bytes.length || pts < 0
                || !GameStreamVideoPacketizer.hasStartCode(bytes)) return;
        boolean key = (flags & OpalCastProtocol.FLAG_VIDEO_KEYFRAME) != 0;
        boolean inline = (flags & OpalCastProtocol.FLAG_VIDEO_CONFIG_INLINE) != 0;
        synchronized (lock) {
            if (closed || !ready) return;
            if (queue.size() >= QUEUE_LIMIT) {
                queueDrops += queue.size();
                clearQueue();
                needIdr = true;
                idrRequested = false;
                lock.notifyAll();
            }
            if (needIdr && !key) { queueDrops++; return; }
            if (key && !inline && config.length == 0) {
                needIdr = true;
                if (!idrRequested) lock.notifyAll();
                lock.notifyAll();
                return;
            }
            int prefix = key && !inline ? config.length : 0;
            if (length + prefix > Math.min(MAX_FRAME, packetizer.maxFrameBytes())) {
                clearQueue();
                needIdr = true;
                idrRequested = false;
                oversizeDrops++;
                consecutiveOversize++;
                lock.notifyAll();
                return;
            }
            byte[] copy = acquire(length + prefix);
            if (prefix > 0) System.arraycopy(config, 0, copy, 0, prefix);
            System.arraycopy(bytes, 0, copy, prefix, length);
            if (key) {
                needIdr = false;
                idrRequested = false;
            }
            queue.addLast(new Frame(copy, length + prefix, key, pts));
            lock.notifyAll();
        }
    }

    private void run() {
        try {
            channel.awaitPeer(10000);
            synchronized (lock) {
                if (closed) return;
                ready = true;
                needIdr = true;
            }
            while (!closed) {
                Frame frame = null;
                boolean ask = false;
                synchronized (lock) {
                    while (!closed && queue.isEmpty() && (!needIdr || idrRequested)) {
                        if (needIdr && System.nanoTime() >= idrDeadlineNs) {
                            idrRequested = false;
                            consecutiveOversize++;
                            break;
                        }
                        lock.wait(250);
                    }
                    if (closed) return;
                    if (needIdr && !idrRequested) {
                        idrRequested = true;
                        idrDeadlineNs = System.nanoTime() + 1_000_000_000L;
                        ask = true;
                    } else {
                        frame = queue.pollFirst();
                    }
                }
                if (ask) {
                    int failures;
                    synchronized (lock) { failures = consecutiveOversize; }
                    if (failures >= 8) throw new IOException("No usable keyframe after recovery");
                    if (failures > 0) reduceBitrate.run();
                    requestIdr.run();
                }
                if (frame != null) {
                    try {
                        GameStreamVideoPacer pacer=new GameStreamVideoPacer(packetizer.estimatedPackets(frame.length),pacingFps);
                        packetizer.sendFrame(frame.bytes, frame.length, frame.key, frame.pts, packet -> {
                            try {
                                long delay=pacer.delayNs(System.nanoTime());
                                if(delay>0)java.util.concurrent.locks.LockSupport.parkNanos(delay);
                                if(closed||Thread.currentThread().isInterrupted())throw new IOException("Video sender closed");
                                byte[] wire = cipher == null ? packet : cipher.seal(packet);
                                channel.send(wire);
                                bytesSent += wire.length;
                            }
                            catch (java.security.GeneralSecurityException e) { throw new IOException("Video encryption failed", e); }
                        });
                        framesSent++;
                        if (frame.key) synchronized (lock) { consecutiveOversize = 0; }
                    } catch (IllegalArgumentException oversizedFrame) {
                        synchronized (lock) {
                            clearQueue();
                            needIdr = true;
                            idrRequested = false;
                            consecutiveOversize++;
                            oversizeDrops++;
                            lock.notifyAll();
                        }
                    } finally {
                        synchronized (lock) { recycle(frame); }
                    }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            if (!closed) onEncoderError("GameStream video sender failed: " + error.getClass().getSimpleName());
        } finally {
            close();
        }
    }

    @Override public void onEncoderError(String reason) {
        boolean notify;
        synchronized (lock) {
            notify = !closed;
            closed = true;
            ready = false;
            queue.clear();
            framePool.clear();
            framePool.clear();
            lock.notifyAll();
        }
        channel.close();
        if (notify) failure.accept(reason);
    }

    @Override public void close() {
        Thread thread;
        synchronized (lock) {
            closed = true;
            ready = false;
            queue.clear();
            config = new byte[0];
            thread = worker;
            lock.notifyAll();
        }
        channel.close();
        if (thread != null && thread != Thread.currentThread()) thread.interrupt();
        if (cipher != null) cipher.close();
    }
}
