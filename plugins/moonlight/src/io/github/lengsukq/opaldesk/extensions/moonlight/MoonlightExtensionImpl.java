package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamRtspNegotiation.Backend;
import java.security.SecureRandom;
import java.util.function.LongSupplier;

public final class MoonlightExtensionImpl implements MoonlightExtension {
    public int apiVersion() { return 1; }
    @Override public io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings settings() {
        return new io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings(java.util.List.of(
            new io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Option("streaming",
                io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings.Kind.HOST_PANEL,
                "串流与设备配对", "Streaming & pairing", "串流开关、连接状态、PIN 配对及信任设备", "Streaming, connection status, PIN pairing and trusted clients"),
            new PluginSettings.Option("show_diagnostics", PluginSettings.Kind.SWITCH,
                "显示详细串流统计", "Show detailed streaming statistics", "在插件设置中显示编码、帧率和音频诊断", "Show encoder, frame rate and audio diagnostics in settings",
                "true", java.util.List.of(),0,0,0),
            new PluginSettings.Option("reset_settings", PluginSettings.Kind.ACTION,
                "恢复插件默认设置", "Reset plugin settings", "保留设备配对信任", "Keep trusted clients")));
    }
    @Override public io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane controlPlane(java.net.Inet4Address address, int prefix,
            io.github.lengsukq.opaldesk.daemon.security.SelfSignedCertGenerator.ServerIdentity identity, java.io.File pins,
            io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightControlPlane.DesktopBackend desktop) throws Exception {
        return new ControlPlane(address,prefix,identity,pins,desktop);
    }
    @Override public JavaOpusEncoder createJavaOpus(int bitrate) throws Exception {
        return new JavaOpusFallback(bitrate);
    }
    @Override public io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightSession createSession(String fingerprint,
            io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources desktop, android.content.Context context,
            java.net.Inet4Address bind, java.net.Inet4Address peer, byte[] key, int keyId,
            int audioBitrate, boolean splitAudio, java.util.function.Supplier<java.util.Collection<Integer>> audioUids,
            io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities capabilities,
            java.util.function.Consumer<io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightSession> ended) {
        return new GameStreamDesktopSession(fingerprint,desktop,context,bind,peer,key,keyId,audioBitrate,splitAudio,audioUids,capabilities,ended);
    }
    @Override public io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightDiscovery discovery(android.content.Context context, java.net.Inet4Address address) {
        return new LanDiscovery(context,address);
    }
    public GameStreamStreamConfig parse(String sdp, GameStreamStreamConfig.Limits limits) {
        return SdpParser.parse(sdp, limits);
    }
    public Session negotiate(String peer, GameStreamStreamConfig.Limits limits, Backend backend,
                             SecureRandom random, LongSupplier clock) {
        return new RtspSession(peer, limits, backend, random, clock);
    }
}
