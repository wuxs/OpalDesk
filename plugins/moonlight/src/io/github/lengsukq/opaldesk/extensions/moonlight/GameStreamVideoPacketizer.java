package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * GameStream short-frame video packetizer for Annex-B H.264/HEVC access units.
 * One instance per stream; synchronous single-writer usage. The sink must not retain
 * packets beyond its own bounded send queue. On send failure terminate this session.
 */
public final class GameStreamVideoPacketizer {
    public interface DatagramSink { void send(byte[] datagram) throws java.io.IOException; }
    private static final int HEADER_BYTES = 32;
    private static final int FRAME_HEADER = 8;
    private final int packetSize;
    private final int fecPercent;
    private final int maxDataPerBlock;
    private final int minFecPackets;
    private long sequence;
    private int frameIndex = 1;
    private long firstTimestampUs = -1;
    private long lastTimestampUs = -1;

    public GameStreamVideoPacketizer(int packetSize, int fecPercent) {
        this(packetSize, fecPercent, 0);
    }

    public GameStreamVideoPacketizer(int packetSize, int fecPercent, int minFecPackets) {
        if (packetSize < 512 || packetSize > 1392 || (packetSize & 15) != 0
                || fecPercent < 0 || fecPercent > 50 || minFecPackets < 0 || minFecPackets > 2) {
            throw new IllegalArgumentException("Invalid video packet configuration");
        }
        this.packetSize = packetSize;
        this.fecPercent = fecPercent;
        this.minFecPackets = minFecPackets;
        this.maxDataPerBlock = Math.min(255 - minFecPackets, 25500 / (100 + fecPercent));
    }

    public int maxFrameBytes() { return 4 * maxDataPerBlock * (packetSize - 16) - FRAME_HEADER; }

    int estimatedPackets(int length) {
        if(length<4||length>maxFrameBytes())return 0;
        int payload=packetSize-16;
        int shards=(length+FRAME_HEADER+payload-1)/payload;
        int blocks=(shards+maxDataPerBlock-1)/maxDataPerBlock;
        int blockCapacity=(shards+blocks-1)/blocks;
        int count=0;
        for(int block=0;block<blocks;block++){
            int data=Math.min(blockCapacity,shards-block*blockCapacity);
            int percent=Math.max(fecPercent,minFecPackets==0?0:(100*minFecPackets)/data);
            count+=data+(data*percent+99)/100;
        }
        return count;
    }

    public synchronized void sendFrame(byte[] annexB, boolean idr, long timestampUs,
            DatagramSink sink) throws java.io.IOException {
        sendFrame(annexB, annexB == null ? 0 : annexB.length, idr, timestampUs, sink);
    }

    public synchronized void sendFrame(byte[] annexB, int length, boolean idr, long timestampUs,
            DatagramSink sink) throws java.io.IOException {
        if (annexB == null || length < 4 || length > annexB.length || !hasStartCode(annexB)
                || timestampUs < 0 || timestampUs < lastTimestampUs) {
            throw new IllegalArgumentException("Invalid Annex-B frame or timestamp");
        }
        int payload = packetSize - 16;
        long total = (long) length + FRAME_HEADER;
        long shardsLong = (total + payload - 1) / payload;
        if (shardsLong > 4L * maxDataPerBlock) {
            throw new IllegalArgumentException("Frame exceeds negotiated four-block FEC capacity");
        }
        int shards = (int) shardsLong;
        int blocks = (shards + maxDataPerBlock - 1) / maxDataPerBlock;
        int blockCapacity = (shards + blocks - 1) / blocks;
        byte[] frameHeader = new byte[FRAME_HEADER];
        ByteBuffer header = ByteBuffer.wrap(frameHeader).order(ByteOrder.LITTLE_ENDIAN);
        header.put((byte)1).putShort((short)0).put((byte)(idr ? 2 : 1))
                .putShort((short)((total - 1) % payload + 1));
        if (firstTimestampUs < 0) firstTimestampUs = timestampUs;
        lastTimestampUs = timestampUs;
        long deltaUs = timestampUs - firstTimestampUs;
        int rtpTimestamp = (int)((deltaUs / 1000) * 90 + (deltaUs % 1000) * 90 / 1000);
        int offset = 0;
        for (int block = 0; block < blocks; block++) {
            int dataCount = Math.min(blockCapacity, shards - block * blockCapacity);
            int percent = Math.max(fecPercent, minFecPackets == 0 ? 0
                    : (100 * minFecPackets) / dataCount);
            int parityCount = (dataCount * percent + 99) / 100;
            byte[][] data = new byte[dataCount][];
            int blockFlags = (block << 4) | ((blocks - 1) << 6);
            for (int i = 0; i < dataCount; i++) {
                byte[] packet = new byte[packetSize + 16];
                int flags = 1 | (i == 0 ? 4 : 0) | (i == dataCount - 1 ? 2 : 0);
                ByteBuffer nv = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
                nv.putInt(16, (int)((sequence + i) << 8));
                packet[24] = (byte)flags;
                packet[26] = 0x10;
                fillRest(packet, sequence + i, rtpTimestamp, frameIndex, blockFlags,
                        dataCount, i, percent);
                int available = (int)Math.min(payload, total - offset);
                int written = 0;
                if (offset < FRAME_HEADER) {
                    int count = Math.min(available, FRAME_HEADER - offset);
                    System.arraycopy(frameHeader, offset, packet, HEADER_BYTES, count);
                    written = count;
                }
                if (written < available) {
                    System.arraycopy(annexB, offset + written - FRAME_HEADER, packet,
                            HEADER_BYTES + written, available - written);
                }
                offset += available;
                data[i] = packet;
            }
            byte[][] parity = GameStreamVideoFec.encode(data, parityCount);
            for (int i = 0; i < dataCount; i++) sink.send(data[i]);
            for (int i = 0; i < parityCount; i++) {
                // Preserve encoded sequence-index/flags bytes needed for client reconstruction.
                fillRest(parity[i], sequence + dataCount + i, rtpTimestamp, frameIndex, blockFlags,
                        dataCount, dataCount + i, percent);
                sink.send(parity[i]);
            }
            sequence += dataCount + parityCount;
        }
        frameIndex++;
    }

    private static void fillRest(byte[] packet, long seq, int timestamp, int frame,
            int block, int dataCount, int index, int percent) {
        ByteBuffer bb = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN);
        packet[0] = (byte)0x90;
        packet[1] = 0;
        bb.putShort(2, (short)seq).putInt(4, timestamp).putInt(8, 0);
        bb.order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(20, frame);
        packet[27] = (byte)block;
        bb.putInt(28, (dataCount << 22) | (index << 12) | (percent << 4));
    }

    static boolean hasStartCode(byte[] data) {
        return data.length >= 4 && data[0] == 0 && data[1] == 0
                && (data[2] == 1 || (data[2] == 0 && data[3] == 1));
    }
}
