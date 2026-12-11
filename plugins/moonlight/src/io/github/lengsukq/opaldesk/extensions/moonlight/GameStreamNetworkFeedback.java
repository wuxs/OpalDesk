package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.util.function.LongSupplier;

/** Moonlight SS_FRAME_FEC_STATUS (0x5502), packed big endian. Reports are loss-biased,
 * not a representative packet-loss sample. Use them as congestion signals only. */
public final class GameStreamNetworkFeedback {
    public interface Adjustment { void reduce(); void recover(); }
    private final LongSupplier clock;
    private final Adjustment adjustment;
    private long lastFrame=-1,lastAdjustment,lastLoss;
    private int lastBlock=-1;
    private long reports,missing;
    private int recentReports;
    public GameStreamNetworkFeedback(LongSupplier clock,Adjustment adjustment){
        this.clock=clock;this.adjustment=adjustment;
        lastAdjustment=lastLoss=clock.getAsLong();
    }
    public synchronized boolean accept(byte[] payload){
        if(payload==null||payload.length!=21)return false;
        ByteBuffer bb=ByteBuffer.wrap(payload);
        long frame=Integer.toUnsignedLong(bb.getInt());
        bb.getShort();bb.getShort();
        int lost=bb.getShort()&65535, data=bb.getShort()&65535, parity=bb.getShort()&65535;
        int receivedData=bb.getShort()&65535,receivedParity=bb.getShort()&65535;
        bb.get();int block=bb.get()&255,count=bb.get()&255;
        if(data<1||data+parity>255||receivedData>data||receivedParity>parity
                ||lost>data+parity||count<1||count>4||block>=count)return false;
        if(frame<lastFrame||(frame==lastFrame&&block<=lastBlock))return false;
        lastFrame=frame;lastBlock=block;reports++;missing+=lost;
        if(lost==0&&receivedData==data)return true;
        long now=clock.getAsLong();
        if(now-lastLoss>2000)recentReports=0;
        lastLoss=now;recentReports++;
        boolean unrecovered=data-receivedData>receivedParity;
        if(now-lastAdjustment>=2000&&(unrecovered||recentReports>=3)){
            lastAdjustment=now;recentReports=0;adjustment.reduce();
        }
        return true;
    }
    public synchronized void tick(){
        long now=clock.getAsLong();
        if(now-lastLoss>=15000&&now-lastAdjustment>=5000){
            lastAdjustment=now;adjustment.recover();
        }
    }
    public synchronized long reports(){return reports;}
    public synchronized long missing(){return missing;}
}
