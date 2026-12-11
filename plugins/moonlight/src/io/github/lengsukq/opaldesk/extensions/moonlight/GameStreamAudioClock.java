package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

/** Session-local monotonic audio pacing, independent of PCM capture callbacks. */
final class GameStreamAudioClock {
    final long periodNs;
    private long deadlineNs;
    private long phaseNs;
    GameStreamAudioClock(int durationMs, long nowNs) {
        if (durationMs != 5 && durationMs != 10) throw new IllegalArgumentException("Invalid audio frame duration");
        periodNs = durationMs * 1_000_000L;
        deadlineNs = nowNs + periodNs;
        phaseNs=deadlineNs;
    }
    long deadlineNs() { return deadlineNs; }
    private boolean nativeWaitAvailable=true;
    void await() throws InterruptedException {
        long remaining;
        while((remaining=deadlineNs-System.nanoTime())>0){
            if(Thread.interrupted())throw new InterruptedException();
            if(nativeWaitAvailable){
                try{nativeWait(Math.min(10_000_000L,remaining));continue;}
                catch(LinkageError unavailable){nativeWaitAvailable=false;}
            }
            // Java fallback: wake slightly early to avoid repeatedly paying
            // scheduler rounding. Bound the final busy wait to 200us.
            if(remaining>200_000L)java.util.concurrent.locks.LockSupport.parkNanos(remaining-200_000L);
        }
    }
    private static native void nativeWait(long nanos);
    // Keep the ideal phase separate from the constrained send deadline.
    // A routine wakeup delay must not permanently reduce packet rate. A
    // serious stall is re-anchored rather than creating a long catch-up burst.
    boolean advance(long sentAtNs) {
        boolean late = sentAtNs - deadlineNs > periodNs;
        if(sentAtNs-phaseNs>8*periodNs)phaseNs=sentAtNs;
        phaseNs+=periodNs;
        deadlineNs=Math.max(phaseNs,sentAtNs+periodNs/2);
        return late;
    }
}
