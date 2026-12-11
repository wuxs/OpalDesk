package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

/**
 * Stereo sample FIFO. Caller owns the session lock. Sample-clock correction
 * changes the number of input samples consumed, not the negotiated Opus frame
 * duration or RTP timestamp. This keeps the receiver's playback clock stable.
 */
final class GameStreamPcmBuffer {
    private final short[] ring;
    private final int samplesPerFrame, targetSamples, capacitySamples;
    private int read, size;
    private double fractionalCorrection;
    GameStreamPcmBuffer(int durationMs, int targetMs, int maxMs) {
        samplesPerFrame=48*durationMs;
        targetSamples=48*targetMs;
        capacitySamples=48*maxMs;
        ring=new short[capacitySamples*2];
    }
    int samples(){return size;}
    int bufferedMs(){return size/48;}
    boolean canPrime(){return size>=targetSamples;}
    void clear(){read=0;size=0;fractionalCorrection=0;}

    /** Returns dropped stereo sample pairs, never discards an entire backlog. */
    int append(short[] pcm) {
        if(pcm.length%2!=0)throw new IllegalArgumentException("Incomplete stereo sample");
        int incoming=pcm.length/2;
        int skip=Math.max(0,incoming-capacitySamples);
        int keep=incoming-skip;
        int drop=Math.max(0,size+keep-capacitySamples);
        read=(read+drop)%capacitySamples;
        size-=drop;
        int write=(read+size)%capacitySamples;
        int first=Math.min(keep,capacitySamples-write);
        System.arraycopy(pcm,skip*2,ring,write*2,first*2);
        System.arraycopy(pcm,(skip+first)*2,ring,0,(keep-first)*2);
        size+=keep;
        return drop+skip;
    }

    /**
     * Return the number of stereo samples consumed, or zero on underrun.
     * Apply at most ~2% correction when the queue is far from its target.
     * Linear interpolation spreads the adjustment over the entire frame.
     */
    int readFrame(short[] out) {
        return readFrame(out,0);
    }

    int readFrame(short[] out,double capturePpm) {
        if(out.length!=samplesPerFrame*2)throw new IllegalArgumentException("Wrong frame size");
        int consume=samplesPerFrame;
        int deviation=size-targetSamples;
        if(deviation>48*25)consume+=Math.max(1,samplesPerFrame/50);
        else if(deviation>48*10)consume++;
        else if(deviation< -48*10)consume--;
        else {
            // Hardware feed-forward only inside the stable queue band.
            fractionalCorrection+=samplesPerFrame*Math.max(-1000,Math.min(1000,capturePpm))/1e6;
            int adjust=(int)fractionalCorrection;
            consume+=adjust;
            fractionalCorrection-=adjust;
        }
        if(size<consume)return 0;
        if(consume==samplesPerFrame){
            int first=Math.min(consume,capacitySamples-read);
            System.arraycopy(ring,read*2,out,0,first*2);
            System.arraycopy(ring,0,out,first*2,(consume-first)*2);
        }else{
            int denominator=samplesPerFrame-1;
            for(int i=0;i<samplesPerFrame;i++){
                int position=i*(consume-1);
                int left=position/denominator,frac=position%denominator;
                int a=((read+left)%capacitySamples)*2;
                int b=((read+Math.min(left+1,consume-1))%capacitySamples)*2;
                for(int c=0;c<2;c++){
                    int value=(ring[a+c]*(denominator-frac)+ring[b+c]*frac)/denominator;
                    out[2*i+c]=(short)value;
                }
            }
        }
        read=(read+consume)%capacitySamples;
        size-=consume;
        return consume;
    }
}
