package io.github.lengsukq.opaldesk.ddns

import dalvik.system.InMemoryDexClassLoader
import io.github.lengsukq.opaldesk.BuildConfig
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.officialPluginState
import io.github.lengsukq.opaldesk.exportOfficialIpv6
import io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginCodePayload
import io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginPackage
import io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginVerifier
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.DdnsProviderExtension
import java.io.ByteArrayInputStream
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Independently verify the committed signed package in the app process.
 * The plugin is trusted official code, not an arbitrary third-party sandbox.
 */
internal object DdnsPluginRuntime {
    private const val ENTRY = "io.github.lengsukq.opaldesk.extensions.ipv6.DdnsProviderImpl"
    private val official = BuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY.isNotEmpty()

    data class Loaded(val version: Long, val provider: DdnsProviderExtension)

    fun currentVersion(): Long {
        val state = BridgeClient.officialPluginState()
        return if (official && state.ipv6Supported && state.ipv6Version > 0) state.ipv6Version
        else if (!official && state.ipv6Bundled) 0L else -1L
    }

    fun load(version: Long): Loaded {
        try {
            require(version >= 0 && currentVersion() == version)
            val parent = DdnsProviderExtension::class.java.classLoader!!
            val loader = if (official) {
                require(version > 0)
                val bytes = BridgeClient.exportOfficialIpv6(version) ?: error("Missing committed plugin")
                require(bytes.size in 1..OfficialPluginCodePayload.MAX_IPV6_PACKAGE)
                val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(
                    Base64.getDecoder().decode(BuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY)))
                val pkg = OfficialPluginPackage.read(ByteArrayInputStream(bytes), key,
                    OfficialPluginVerifier.Id.IPV6, "any", version)
                require(pkg.manifest.version == version && pkg.manifest.abi == "any" &&
                    pkg.manifest.size <= OfficialPluginCodePayload.MAX_IPV6)
                val payload = pkg.openPayload().use { OfficialPluginCodePayload.read(it, false) }
                InMemoryDexClassLoader(payload.dexBuffer(), parent)
            } else {
                require(version == 0L)
                parent
            }
            val type = Class.forName(ENTRY, false, loader)
            require(type.classLoader == loader && DdnsProviderExtension::class.java.isAssignableFrom(type))
            val entry = DdnsProviderExtension::class.java.cast(type.getDeclaredConstructor().newInstance())!!
            require(entry.apiVersion() == OfficialPluginVerifier.HOST_API && currentVersion() == version)
            return Loaded(version, entry)
        } catch (_: Exception) { throw DdnsFailure(DdnsError.PLUGIN_UNAVAILABLE) }
        catch (_: LinkageError) { throw DdnsFailure(DdnsError.PLUGIN_UNAVAILABLE) }
    }
}
