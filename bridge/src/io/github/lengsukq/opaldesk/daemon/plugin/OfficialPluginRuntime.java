package io.github.lengsukq.opaldesk.daemon.plugin;

import android.os.Build;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import io.github.lengsukq.opaldesk.daemon.BridgeBuildConfig;
import io.github.lengsukq.opaldesk.daemon.util.DaemonStorage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/** Only the installed host's build-time trust key can authorize extensions. */
public final class OfficialPluginRuntime {
    public static final long DAMAGED = -2;
    public static final long STORAGE_UNAVAILABLE = -3;
    private static OfficialPluginStore store;
    private static long cachedVersion = -1;
    private static long cachedIpv6Version = -1;
    private static String activeIpv6Digest = "";
    private static PublicIpv6PluginPolicy activeIpv6Policy;
    private static java.util.Map<String, String> activeIpv6Values = java.util.Collections.emptyMap();
    private static final java.util.Map<String, io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings> settingsCache = new java.util.HashMap<>();
    private OfficialPluginRuntime() {}

    public static boolean configured() {
        return !BridgeBuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY.isEmpty();
    }

    public static boolean supportsMoonlight() {
        return configured() && Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a");
    }

    private static synchronized OfficialPluginStore store() throws IOException, GeneralSecurityException {
        if (!configured()) throw new GeneralSecurityException("Plugin trust not configured");
        String dir = DaemonStorage.CONFIG + "/official-plugins";
        try {
            for (String parent : new String[]{DaemonStorage.ROOT, DaemonStorage.CONFIG}) validateDirectory(parent);
            try { Os.mkdir(dir, 0700); }
            catch (android.system.ErrnoException e) { if (e.errno != OsConstants.EEXIST) throw e; }
            validateDirectory(dir);
        } catch (android.system.ErrnoException e) {
            throw new IOException("Cannot verify private plugin storage", e);
        }
        if (store == null) {
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(
                    Base64.getDecoder().decode(BridgeBuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY)));
            String abi = supportsMoonlight() ? "arm64-v8a" : Build.SUPPORTED_ABIS.length > 0
                    ? Build.SUPPORTED_ABIS[0] : "any";
            store = new OfficialPluginStore(Paths.get(dir), key, abi);
        }
        return store;
    }

    private static void validateDirectory(String path) throws android.system.ErrnoException, IOException {
        StructStat stat = Os.lstat(path);
        if (!OsConstants.S_ISDIR(stat.st_mode) || stat.st_uid != 2000 || (stat.st_mode & 0077) != 0) {
            throw new IOException("Unsafe plugin directory");
        }
    }

    public static OfficialPluginPackage readMoonlight() throws IOException, GeneralSecurityException {
        if (!supportsMoonlight()) throw new GeneralSecurityException("Unsupported Moonlight ABI");
        OfficialPluginPackage pkg = store().read(OfficialPluginVerifier.Id.MOONLIGHT, 1);
        validateMoonlightPayload(pkg);
        return pkg;
    }

    public static synchronized long moonlightVersion() {
        if (!supportsMoonlight()) return 0;
        if (cachedVersion != -1) return cachedVersion;
        try {
            OfficialPluginStore current = store();
            cachedVersion = current.exists(OfficialPluginVerifier.Id.MOONLIGHT) ? DAMAGED : 0;
            if (cachedVersion == DAMAGED) cachedVersion = readMoonlight().manifest.version;
        } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError e) {
            System.err.println("OPALDESK_PLUGIN_STATUS moonlight " + e.getClass().getSimpleName());
            if (cachedVersion != DAMAGED) cachedVersion = STORAGE_UNAVAILABLE;
        }
        return cachedVersion;
    }

    public static synchronized long installMoonlight(InputStream source) throws IOException, GeneralSecurityException {
        if (!supportsMoonlight()) throw new GeneralSecurityException("Unsupported Moonlight ABI");
        cachedVersion = -1;
        settingsCache.remove("moonlight");
        return store().install(OfficialPluginVerifier.Id.MOONLIGHT, source, 1,
                pkg -> {
                    validateMoonlightPayload(pkg);
                    try (InputStream input = pkg.openPayload()) {
                        // Preflight the signed SDK entry before committing the update.
                        // Native code is not mapped until the user enables Moonlight.
                        PluginCodeRuntime.prepareMoonlight(OfficialPluginCodePayload.read(input, true));
                    }
                }).version;
    }

    public static synchronized boolean uninstallMoonlight() throws IOException, GeneralSecurityException {
        cachedVersion = -1;
        settingsCache.remove("moonlight");
        return store().uninstall(OfficialPluginVerifier.Id.MOONLIGHT);
    }

    private static PublicIpv6PluginPolicy parseIpv6(OfficialPluginPackage pkg) throws IOException {
        if (!"any".equals(pkg.manifest.abi) || pkg.manifest.size > OfficialPluginCodePayload.MAX_IPV6) {
            throw new IOException("Invalid IPv6 plugin metadata");
        }
        try (InputStream input = pkg.openPayload()) {
            return PublicIpv6PluginPolicy.fromLimits(
                    PluginCodeRuntime.prepareIpv6(OfficialPluginCodePayload.read(input, false)).limits());
        }
    }

    private static void validateIpv6Payload(OfficialPluginPackage pkg) throws IOException {
        if (!"any".equals(pkg.manifest.abi) || pkg.manifest.size > OfficialPluginCodePayload.MAX_IPV6)
            throw new IOException("Invalid IPv6 plugin metadata");
        try (InputStream input = pkg.openPayload()) { OfficialPluginCodePayload.read(input, false); }
    }

    public static synchronized long ipv6Version() {
        if (!configured()) return 0;
        if (cachedIpv6Version != -1) return cachedIpv6Version;
        try {
            OfficialPluginStore current = store();
            cachedIpv6Version = current.exists(OfficialPluginVerifier.Id.IPV6) ? DAMAGED : 0;
            if (cachedIpv6Version == DAMAGED) {
                OfficialPluginPackage pkg = current.read(OfficialPluginVerifier.Id.IPV6, 1);
                validateIpv6Payload(pkg);
                cachedIpv6Version = pkg.manifest.version;
            }
        } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError e) {
            System.err.println("OPALDESK_PLUGIN_STATUS ipv6 " + e.getClass().getSimpleName());
            if (cachedIpv6Version != DAMAGED) cachedIpv6Version = STORAGE_UNAVAILABLE;
        }
        return cachedIpv6Version;
    }

    public static synchronized byte[] exportIpv6(long expectedVersion) throws IOException, GeneralSecurityException {
        if (!configured() || expectedVersion <= 0 || ipv6Version() != expectedVersion)
            throw new IOException("Plugin unavailable");
        return store().exportIpv6(expectedVersion);
    }

    public static boolean ipv6Available() { return !configured() || ipv6Version() > 0; }

    private static PluginConfigStore configStore() throws IOException {
        String dir = DaemonStorage.CONFIG + (configured() ? "/official-plugin-settings" : "/preview-plugin-settings");
        try {
            for (String parent : new String[]{DaemonStorage.ROOT, DaemonStorage.CONFIG}) validateDirectory(parent);
            try { Os.mkdir(dir, 0700); }
            catch (android.system.ErrnoException e) { if (e.errno != OsConstants.EEXIST) throw e; }
            validateDirectory(dir);
        } catch (android.system.ErrnoException e) { throw new IOException("Unsafe plugin settings directory", e); }
        return new PluginConfigStore(Paths.get(dir));
    }

    public static synchronized java.util.Map<String, String> settingValues(String id)
            throws IOException, GeneralSecurityException {
        return configStore().read(id, settings(id));
    }

    public static final class SettingsSnapshot {
        public final io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings schema;
        public final java.util.Map<String, String> values;
        private SettingsSnapshot(io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings schema,
                java.util.Map<String, String> values) { this.schema = schema; this.values = values; }
    }

    public static synchronized SettingsSnapshot settingsSnapshot(String id, long expectedVersion)
            throws IOException, GeneralSecurityException {
        checkSettingsVersion(id, expectedVersion);
        var schema = settings(id);
        return new SettingsSnapshot(schema, configStore().read(id, schema));
    }

    private static void checkSettingsVersion(String id, long expectedVersion) throws IOException {
        long version = "moonlight".equals(id) ? moonlightVersion() : "ipv6".equals(id) ? ipv6Version() : -1;
        if (version < 0 || version != expectedVersion || (configured() && version <= 0))
            throw new IOException("Plugin version changed");
    }

    public static synchronized void changeSetting(String id, long expectedVersion, String option, String value)
            throws IOException, GeneralSecurityException {
        checkSettingsVersion(id, expectedVersion);
        configStore().change(id, settings(id), option, value);
    }

    /** Load declarations only on demand from installed verified code; never enable a service. */
    public static synchronized io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings settings(String id)
            throws IOException, GeneralSecurityException {
        boolean moon = "moonlight".equals(id);
        if (!moon && !"ipv6".equals(id)) throw new IOException("Unknown plugin");
        if (!configured()) {
            if (moon && !io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamNativeLibrary.isPackaged())
                throw new IOException("Moonlight not bundled");
            return PluginCodeRuntime.previewSettings(id);
        }
        if ((moon ? moonlightVersion() : ipv6Version()) <= 0) throw new IOException("Plugin not installed");
        var cached = settingsCache.get(id);
        if (cached != null) return cached;
        OfficialPluginPackage pkg = moon ? readMoonlight() : store().read(OfficialPluginVerifier.Id.IPV6, 1);
        try (InputStream input = pkg.openPayload()) {
            var payload = OfficialPluginCodePayload.read(input, moon);
            var settings = moon ? PluginCodeRuntime.prepareMoonlight(payload).settings()
                    : PluginCodeRuntime.prepareIpv6(payload).settings();
            settings = PluginCodeRuntime.validateSettings(id, settings);
            settingsCache.put(id, settings);
            return settings;
        }
    }

    public static long verifyReleaseManifest(String id, byte[] header) throws IOException, GeneralSecurityException {
        if (!configured()) throw new GeneralSecurityException("Plugin trust not configured");
        OfficialPluginVerifier.Id plugin;
        String abi;
        if ("moonlight".equals(id) && supportsMoonlight()) {
            plugin = OfficialPluginVerifier.Id.MOONLIGHT;
            abi = "arm64-v8a";
        } else if ("ipv6".equals(id)) {
            plugin = OfficialPluginVerifier.Id.IPV6;
            abi = "any";
        } else throw new GeneralSecurityException("Unknown or unsupported plugin");
        PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(
                Base64.getDecoder().decode(BridgeBuildConfig.OFFICIAL_PLUGIN_PUBLIC_KEY)));
        OfficialPluginVerifier.Manifest manifest = OfficialPluginPackage.readManifest(header, key, plugin, abi);
        long maximum = plugin == OfficialPluginVerifier.Id.MOONLIGHT ? OfficialPluginCodePayload.MAX_MOONLIGHT : OfficialPluginCodePayload.MAX_IPV6;
        if (!abi.equals(manifest.abi) || manifest.size > maximum) throw new IOException("Invalid release metadata");
        return manifest.version;
    }

    /** Re-verify actual signed policy bytes whenever public exposure is requested. */
    public static synchronized PublicIpv6PluginPolicy ipv6PolicyForActivation() {
        if (!configured()) {
            try {
                return PublicIpv6PluginPolicy.fromLimits(PluginCodeRuntime.previewIpv6().limits(settingValues("ipv6")));
            } catch (IOException | GeneralSecurityException | RuntimeException | LinkageError e) { return null; }
        }
        try {
            OfficialPluginPackage pkg = store().read(OfficialPluginVerifier.Id.IPV6, 1);
            var values = settingValues("ipv6");
            if (activeIpv6Policy != null && activeIpv6Digest.equals(pkg.manifest.sha256)
                    && activeIpv6Values.equals(values)) return activeIpv6Policy;
            validateIpv6Payload(pkg);
            io.github.lengsukq.opaldesk.daemon.plugin.sdk.Ipv6Extension entry;
            try (InputStream input = pkg.openPayload()) {
                entry = PluginCodeRuntime.prepareIpv6(OfficialPluginCodePayload.read(input, false));
            }
            activeIpv6Policy = PublicIpv6PluginPolicy.fromLimits(entry.limits(values));
            activeIpv6Values = values;
            activeIpv6Digest = pkg.manifest.sha256;
            PluginCodeRuntime.activateIpv6(entry);
            return activeIpv6Policy;
        } catch (IOException | GeneralSecurityException | LinkageError | RuntimeException e) {
            clearIpv6Code();
            return null;
        }
    }

    private static void clearIpv6Code() {
        activeIpv6Digest = "";
        activeIpv6Policy = null;
        activeIpv6Values = java.util.Collections.emptyMap();
        PluginCodeRuntime.clearIpv6();
    }

    public static synchronized long installIpv6(InputStream source) throws IOException, GeneralSecurityException {
        cachedIpv6Version = -1;
        settingsCache.remove("ipv6");
        long version = store().install(OfficialPluginVerifier.Id.IPV6, source, 1,
                pkg -> parseIpv6(pkg)).version;
        clearIpv6Code();
        return version;
    }

    public static synchronized boolean uninstallIpv6() throws IOException, GeneralSecurityException {
        cachedIpv6Version = -1;
        settingsCache.remove("ipv6");
        boolean removed = store().uninstall(OfficialPluginVerifier.Id.IPV6);
        clearIpv6Code();
        return removed;
    }

    private static void validateMoonlightPayload(OfficialPluginPackage pkg) throws IOException {
        try (InputStream input = pkg.openPayload()) {
            if (!"arm64-v8a".equals(pkg.manifest.abi) || pkg.manifest.size > OfficialPluginCodePayload.MAX_MOONLIGHT)
                throw new IOException("Invalid Moonlight code metadata");
            OfficialPluginCodePayload.read(input, true);
        }
    }
}
