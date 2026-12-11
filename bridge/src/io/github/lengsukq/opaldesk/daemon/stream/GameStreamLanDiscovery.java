package io.github.lengsukq.opaldesk.daemon.stream;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.InterfaceAddress;
import java.util.Enumeration;

/** LAN-only discovery; failure leaves explicit IP connection available. */
final class GameStreamLanDiscovery {
    static final class Endpoint {
        final Inet4Address address;
        final int prefix;
        Endpoint(Inet4Address address,int prefix){this.address=address;this.prefix=prefix;}
    }

    static Endpoint selectEndpoint() throws Exception {
        Endpoint ethernet=null;
        Enumeration<NetworkInterface> nics=NetworkInterface.getNetworkInterfaces();
        while(nics!=null&&nics.hasMoreElements()){
            NetworkInterface nic=nics.nextElement();
            if(!nic.isUp()||nic.isLoopback()||nic.isVirtual())continue;
            String name=nic.getName();
            boolean wlan=name.startsWith("wlan")||name.startsWith("swlan");
            boolean eth=name.startsWith("eth")&&!NetworkInterfaceClassifier.isUsbTetheringInterface(name);
            if(!wlan&&!eth)continue;
            for(InterfaceAddress entry:nic.getInterfaceAddresses()){
                if(!(entry.getAddress() instanceof Inet4Address)||!entry.getAddress().isSiteLocalAddress()
                        ||entry.getNetworkPrefixLength()<8||entry.getNetworkPrefixLength()>32)continue;
                Endpoint endpoint=new Endpoint((Inet4Address)entry.getAddress(),entry.getNetworkPrefixLength());
                if(wlan)return endpoint;
                if(ethernet==null)ethernet=endpoint;
            }
        }
        return ethernet;
    }

    static boolean isLocalLanAddress(Inet4Address addr,int prefix){
        try{
            NetworkInterface nic=NetworkInterface.getByInetAddress(addr);
            if(nic==null||!nic.isUp()||nic.isLoopback()||nic.isVirtual())return false;
            String name=nic.getName();
            if(!name.startsWith("wlan")&&!name.startsWith("swlan")&&!name.startsWith("eth"))return false;
            for(InterfaceAddress entry:nic.getInterfaceAddresses())
                if(addr.equals(entry.getAddress())&&prefix==entry.getNetworkPrefixLength())return true;
        }catch(Exception ignored){}
        return false;
    }

}
