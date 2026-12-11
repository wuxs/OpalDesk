package io.github.lengsukq.opaldesk.plugins

import io.github.lengsukq.opaldesk.OfficialPluginState
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus

/** One registration for discovery, version lookup, installation and page presentation. */
internal data class OfficialPluginDescriptor(
    val id: String,
    val titleZh: String,
    val titleEn: String,
    val descriptionZh: String,
    val descriptionEn: String,
    val maxDownloadBytes: Long,
    val supported: (OfficialPluginState) -> Boolean,
    val version: (OfficialPluginState) -> Long,
    val bundled: (OfficialPluginState) -> Boolean,
    val updateBlocked: (OfficialPluginState, RemoteStreamStatus) -> Boolean,
    val removalBlocked: (OfficialPluginState) -> Boolean,
) {
    fun title(zh: Boolean) = if (zh) titleZh else titleEn
    fun description(zh: Boolean) = if (zh) descriptionZh else descriptionEn
    val releaseUrl: String get() = "https://github.com/lengsukq/OpalDesk/releases/download/plugins-$id/opaldesk-$id.oplugin"
}

internal object OfficialPluginCatalog {
    val entries = listOf(
        OfficialPluginDescriptor("moonlight", "Moonlight", "Moonlight",
            "局域网串流协议与原生编解码扩展", "LAN streaming protocol and native extensions",
            6L * 1024 * 1024 + 12 + 2048, { it.supported }, { it.version }, { it.moonlightBundled },
            { state, _ -> state.restartRequired }, { it.restartRequired }),
        OfficialPluginDescriptor("ipv6", "公网远程控制 (IPv6)", "Public remote access (IPv6)",
            "公网连接、二维码配对及动态域名", "Public access, QR pairing and dynamic DNS",
            256L * 1024, { it.ipv6Supported }, { it.ipv6Version }, { it.ipv6Bundled },
            { _, remote -> remote.isPublicIpv6Enabled }, { false }),
    )
    private val byId = entries.associateBy { it.id }.also { require(it.size == entries.size) }
    fun find(id: String): OfficialPluginDescriptor? = byId[id]
}
