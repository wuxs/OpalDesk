package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities;

import android.content.Context;
import android.net.wifi.WifiManager;

/** Best effort only: Android's low latency mode depends on foreground/screen state,
 * device support and the shell process having permission to acquire a WifiLock. */
final class GameStreamWifiLatency implements AutoCloseable {
    private WifiManager.WifiLock lock;
    synchronized boolean acquire(Context ctx) {
        if(lock!=null)return held();
        try{
            WifiManager wifi=ctx.getSystemService(WifiManager.class);
            if(wifi==null||!wifi.isWifiEnabled())return false;
            WifiManager.WifiLock candidate=wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
                    "OpalDesk:Moonlight");
            candidate.setReferenceCounted(false);
            candidate.acquire();
            lock=candidate;
            return held();
        }catch(RuntimeException|LinkageError unavailable){
            System.err.println("OPALDESK_GAMESTREAM_WIFI_LOCK_UNAVAILABLE "+unavailable.getClass().getSimpleName());
            return false;
        }
    }
    synchronized boolean held(){
        try{return lock!=null&&lock.isHeld();}catch(RuntimeException unavailable){return false;}
    }
    @Override public synchronized void close(){
        WifiManager.WifiLock current=lock;lock=null;
        if(current!=null)try{if(current.isHeld())current.release();}catch(RuntimeException ignored){}
    }
}
