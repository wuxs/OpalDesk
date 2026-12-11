package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

/** Estimates hardware sample-clock drift from monotonic AudioRecord observations. */
final class GameStreamCaptureClock {
    private long frame=-1, time=-1, observations;
    private double ppm;
    void reset(){frame=-1;time=-1;observations=0;ppm=0;}
    void observe(long position,long ns){
        if(position<0||ns<=0)return;
        if(time<0){frame=position;time=ns;return;}
        long dt=ns-time,df=position-frame;
        if(dt<=0||df<0||dt>5_000_000_000L){reset();frame=position;time=ns;return;}
        // Longer windows suppress quantization of device timestamp reporting.
        if(dt<1_000_000_000L)return;
        double rate=df*1e9/dt;
        double estimate=(rate/48000.0-1)*1e6;
        frame=position;time=ns;
        if(Math.abs(estimate)>5000)return;
        ppm=observations==0?estimate:ppm*.8+estimate*.2;
        observations++;
    }
    long observations(){return observations;}
    double ppm(){return ppm;}
}
