package io.github.lengsukq.opaldesk.ddns

import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale

internal enum class DdnsProvider(val label: String) {
    CLOUDFLARE("Cloudflare"), ALIYUN("阿里云 DNS"), DNSPOD("腾讯云 DNSPod"), DUCKDNS("DuckDNS");
    val needsAccessId get() = this == ALIYUN || this == DNSPOD
    val needsZone get() = this == CLOUDFLARE || this == DNSPOD
    val needsRecord get() = this != DUCKDNS
}

/** Credentials never enter the public UI state, logs, saved-instance state, or daemon IPC. */
internal data class DdnsConfig(
    val provider: DdnsProvider,
    val hostname: String,
    val zone: String,
    val recordId: String,
    val accessId: String,
    val secret: String,
    val enabled: Boolean,
) {
    override fun toString() = "DdnsConfig(provider=${provider.name}, enabled=$enabled)"
    fun publicSettings() = DdnsSettings(provider, hostname, zone, recordId, enabled, true)
}

internal data class DdnsSettings(
    val provider: DdnsProvider = DdnsProvider.CLOUDFLARE,
    val hostname: String = "",
    val zone: String = "",
    val recordId: String = "",
    val enabled: Boolean = false,
    val configured: Boolean = false,
)

internal enum class DdnsError { INVALID_CONFIG, NO_ADDRESS, RECORD_MISMATCH, PROXIED, DISABLED_RECORD, API_REJECTED, NETWORK, STORAGE, INACTIVE, PLUGIN_UNAVAILABLE }
internal class DdnsFailure(val kind: DdnsError) : Exception(kind.name)

internal object DdnsValidation {
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    fun hostname(raw: String): String? {
        val name = raw.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (name.length !in 3..253 || !name.contains('.') || name.split('.').any { !label.matches(it) }) return null
        if (name.substringAfterLast('.').all { it.isDigit() }) return null
        return name
    }

    fun normalizeIpv6(raw: String): String? {
        if (!raw.contains(':') || !raw.matches(Regex("[0-9a-fA-F:]+"))) return null
        val addr = runCatching { InetAddress.getByName(raw) as? Inet6Address }.getOrNull() ?: return null
        val b = addr.address
        if ((b[0].toInt() and 0xe0) != 0x20) return null
        if (b[0] == 0x20.toByte() && b[1] == 0x01.toByte() && b[2] == 0x0d.toByte() && b[3] == 0xb8.toByte()) return null
        return addr.hostAddress?.substringBefore('%')
    }

    fun sameAddress(a: String, b: String): Boolean {
        val x = normalizeIpv6(a) ?: return false
        return x == normalizeIpv6(b)
    }

    fun recordName(zone: String, rr: String) = hostname(if (rr == "@") zone else "$rr.$zone")

    fun validate(c: DdnsConfig): DdnsConfig {
        val host = hostname(c.hostname) ?: throw DdnsFailure(DdnsError.INVALID_CONFIG)
        val zone = c.zone.trim().lowercase(Locale.ROOT)
        val id = c.recordId.trim()
        val access = c.accessId.trim()
        val secret = c.secret.trim()
        fun invalid(): Nothing = throw DdnsFailure(DdnsError.INVALID_CONFIG)
        if (secret.isEmpty() || secret.length > 512 || secret.any { it.code < 33 || it.code > 126 }) invalid()
        if (c.provider.needsAccessId && (access.isEmpty() || access.length > 256 || !access.matches(Regex("[A-Za-z0-9_-]+")))) invalid()
        when (c.provider) {
            DdnsProvider.CLOUDFLARE -> if (!zone.matches(Regex("[0-9a-f]{32}")) || !id.matches(Regex("[0-9a-fA-F]{32}"))) invalid()
            DdnsProvider.ALIYUN -> if (!id.matches(Regex("[0-9]{1,32}"))) invalid()
            DdnsProvider.DNSPOD -> {
                val root = hostname(zone) ?: invalid()
                if ((host != root && !host.endsWith(".$root")) || id.toLongOrNull()?.let { it > 0 } != true) invalid()
            }
            DdnsProvider.DUCKDNS -> if (!host.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.duckdns\\.org"))) invalid()
        }
        return c.copy(hostname = host, zone = if (c.provider.needsZone) zone else "",
            recordId = if (c.provider.needsRecord) id else "", accessId = if (c.provider.needsAccessId) access else "", secret = secret)
    }
}

internal object DdnsUpdatePolicy {
    const val CHECK_INTERVAL_MS = 300_000L
    fun active(configuredAndEnabled: Boolean, publicIpv6: Boolean, daemonConnected: Boolean, serviceRunning: Boolean) =
        configuredAndEnabled && publicIpv6 && daemonConnected && serviceRunning
    fun needsUpdate(address: String, lastSuccessful: String?, force: Boolean) = force || lastSuccessful != address
    fun retryMs(failures: Int): Long = (30_000L * (1L shl (failures - 1).coerceIn(0, 5))).coerceAtMost(900_000L)
}
