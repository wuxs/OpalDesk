package io.github.lengsukq.opaldesk.extensions.ipv6;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.Ipv6Extension;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import java.util.List;
import java.util.Map;
import io.github.lengsukq.opaldesk.daemon.stream.PublicIpv6Policy;
import io.github.lengsukq.opaldesk.daemon.stream.NetworkInterfaceClassifier;
import java.net.*;
import java.util.Enumeration;

public final class Ipv6ExtensionImpl implements Ipv6Extension {
    public int apiVersion() { return 1; }
    @Override public io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings settings() {
        return new io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings(java.util.List.of(
            new io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Option("public_access",
                io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Kind.HOST_PANEL,
                "公网连接与配对", "Public access & pairing", "公网开关、地址及配对二维码", "Public access, endpoint and pairing QR"),
            new io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Option("ddns",
                io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Kind.HOST_PANEL,
                "动态域名", "Dynamic DNS", "公网 IPv6 地址变化时更新域名", "Update DNS when the public IPv6 address changes"),
            new PluginSettings.Option("security", PluginSettings.Kind.SECTION,
                "连接限制", "Connection limits", "下次开启公网访问时生效", "Applies next time public access starts"),
            new PluginSettings.Option("pending_limit", PluginSettings.Kind.SELECT,
                "待配对连接上限", "Pending pairing limit", "限制尚未认证的公网连接数量", "Limit unauthenticated public connections",
                "4", List.of(new PluginSettings.Choice("1","1","1"), new PluginSettings.Choice("2","2","2"),
                    new PluginSettings.Choice("3","3","3"), new PluginSettings.Choice("4","4","4")),0,0,0),
            new PluginSettings.Option("invite_minutes", PluginSettings.Kind.SLIDER,
                "配对二维码有效期（分钟）", "Pairing QR lifetime (minutes)", "缩短邀请有效期；不会延长宿主安全上限", "Shorten invitation lifetime within host security limits",
                "5", List.of(),1,5,1),
            new PluginSettings.Option("reset_settings", PluginSettings.Kind.ACTION,
                "恢复插件默认设置", "Reset plugin settings", "不清除配对信任或 DDNS 凭据", "Keeps pairing trust and DDNS credentials")));
    }
    public int[] limits() { return new int[]{4, 8, 15000, 70000, 300000}; }
    @Override public int[] limits(Map<String, String> values) {
        int[] result = limits();
        result[0] = Integer.parseInt(values.getOrDefault("pending_limit", "4"));
        result[4] = Integer.parseInt(values.getOrDefault("invite_minutes", "5")) * 60000;
        return result;
    }
    public String detectAddress() {
        String fallback = "";
        try {
            Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
            while (nics != null && nics.hasMoreElements()) {
                NetworkInterface nic = nics.nextElement();
                if (!nic.isUp() || nic.isLoopback() || NetworkInterfaceClassifier.isIgnoredInterface(nic.getName())) continue;
                String name = nic.getName();
                if (name.startsWith("tun") || name.startsWith("tap") || name.startsWith("ppp")) continue;
                Enumeration<InetAddress> addrs = nic.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!PublicIpv6Policy.isGlobal(addr)) continue;
                    String host = addr.getHostAddress().split("%", 2)[0];
                    if (NetworkInterfaceClassifier.isWlanInterface(name)
                            || NetworkInterfaceClassifier.isEthernetOrUsbInterface(name)) return host;
                    if (fallback.isEmpty()) fallback = host;
                }
            }
        } catch (SocketException | SecurityException ignored) {}
        return fallback;
    }
}
