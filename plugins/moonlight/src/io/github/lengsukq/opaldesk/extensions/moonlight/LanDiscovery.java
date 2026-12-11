package io.github.lengsukq.opaldesk.extensions.moonlight;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightDiscovery;
import java.net.Inet4Address;

/** LAN-only mDNS registration. */
final class LanDiscovery implements MoonlightDiscovery {
    private final Context context;
    private final Inet4Address address;
    private NsdManager manager;
    private NsdManager.RegistrationListener listener;
    private volatile boolean registered;
    private volatile boolean closed;
    private long retryAfterMs;

    LanDiscovery(Context context,Inet4Address address){this.context=context;this.address=address;}
    public boolean isRegistered(){return registered&&!closed;}

    public synchronized void start(){
        if(closed||listener!=null||android.os.SystemClock.elapsedRealtime()<retryAfterMs)return;
        retryAfterMs=android.os.SystemClock.elapsedRealtime()+15_000L;
        try{
            // Restrict discovery to the same Wi-Fi/Ethernet network as the listening socket.
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
            Network selected=null;
            if(cm!=null)for(Network n:cm.getAllNetworks()){
                var caps=cm.getNetworkCapabilities(n);
                var link=cm.getLinkProperties(n);
                if(caps==null||link==null||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                        ||(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))continue;
                for(var a:link.getLinkAddresses())if(address.equals(a.getAddress()))selected=n;
                if(selected!=null)break;
            }
            if(selected==null||Build.VERSION.SDK_INT<33)return;
            manager=context.getSystemService(NsdManager.class);
            if(manager==null)return;
            NsdServiceInfo info=new NsdServiceInfo();
            info.setServiceName("OpalDesk-"+Build.MODEL);
            info.setServiceType("_nvstream._tcp.");
            info.setPort(MoonlightControlPlane.HTTP_PORT);
            info.setNetwork(selected);
            listener=new NsdManager.RegistrationListener(){
                public void onServiceRegistered(NsdServiceInfo service){registered=!closed;}
                public void onRegistrationFailed(NsdServiceInfo service,int error){
                    synchronized(LanDiscovery.this){
                        if(listener!=this)return;
                        registered=false;listener=null;
                    }
                }
                public void onServiceUnregistered(NsdServiceInfo service){registered=false;}
                public void onUnregistrationFailed(NsdServiceInfo service,int error){registered=false;}
            };
            manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener);
        }catch(RuntimeException failure){
            registered=false;
            listener=null;
            System.err.println("OPALDESK_GAMESTREAM_NSD_UNAVAILABLE "+failure.getClass().getSimpleName());
        }
    }

    @Override public synchronized void close(){
        if(closed)return;
        closed=true;registered=false;
        if(manager!=null&&listener!=null)try{manager.unregisterService(listener);}catch(RuntimeException ignored){}
        listener=null;manager=null;
    }
}
