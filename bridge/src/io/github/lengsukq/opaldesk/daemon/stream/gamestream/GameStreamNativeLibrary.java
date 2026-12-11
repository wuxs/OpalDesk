package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import android.os.Build;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import io.github.lengsukq.opaldesk.daemon.util.DaemonStorage;
import io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginRuntime;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

/**
 * Loads the embedded preview library or an independently signed official Moonlight
 * payload. Never accepts caller-supplied paths or unverified executable bytes.
 */
public final class GameStreamNativeLibrary {
    private static final String ENTRY = "native/arm64-v8a/libopal_enet.so";
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static volatile boolean loaded;
    private static volatile boolean compatible;
    private static final int EXPECTED_NATIVE_ABI = 1;
    private static native int nativeAbiVersion();
    private GameStreamNativeLibrary() {}

    /** Ordinary builds do not contain a native library and must not expose this feature. */
    public static boolean isPackaged() {
        if (!Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")) return false;
        if (OfficialPluginRuntime.configured()) return OfficialPluginRuntime.moonlightVersion() > 0;
        try (ZipFile zip = new ZipFile(DaemonStorage.JAR)) {
            return zip.getEntry(ENTRY) != null;
        } catch (IOException failure) {
            return false;
        }
    }

    public static synchronized boolean requiresRestartForChange() { return loaded; }

    public static synchronized long installOfficial(InputStream source) throws IOException, GeneralSecurityException {
        if (loaded) throw new IllegalStateException("restart_required");
        return OfficialPluginRuntime.installMoonlight(source);
    }

    public static synchronized boolean uninstallOfficial() throws IOException, GeneralSecurityException {
        if (loaded) throw new IllegalStateException("restart_required");
        return OfficialPluginRuntime.uninstallMoonlight();
    }

    public static synchronized boolean load() throws IOException {
        if (loaded) return compatible;
        if (!Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")) return false;
        try {
            StructStat bin = Os.lstat(DaemonStorage.BIN);
            StructStat jar = Os.lstat(DaemonStorage.JAR);
            if (!OsConstants.S_ISDIR(bin.st_mode) || bin.st_uid != 2000 || (bin.st_mode & 0077) != 0
                    || !OsConstants.S_ISREG(jar.st_mode) || jar.st_uid != 2000
                    || (jar.st_mode & 0022) != 0) {
                throw new IOException("Untrusted GameStream library source");
            }
            byte[] bytes = null;
            io.github.lengsukq.opaldesk.daemon.plugin.sdk.MoonlightExtension extension = null;
            if (OfficialPluginRuntime.moonlightVersion() > 0) {
                try (InputStream input = OfficialPluginRuntime.readMoonlight().openPayload()) {
                    var payload = io.github.lengsukq.opaldesk.daemon.plugin.OfficialPluginCodePayload.read(input, true);
                    extension = io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime.prepareMoonlight(payload);
                    bytes = payload.nativeLibrary();
                } catch (GeneralSecurityException failure) {
                    throw new IOException("Untrusted Moonlight plugin", failure);
                }
            }
            if (bytes == null && OfficialPluginRuntime.configured()) return false;
            if (bytes == null) {
            try (ZipFile zip = new ZipFile(DaemonStorage.JAR)) {
                var entry = zip.getEntry(ENTRY);
                if (entry == null) return false;
                if (entry.getSize() < 64 || entry.getSize() > MAX_BYTES) {
                    throw new IOException("Invalid native library size");
                }
                try (var input = zip.getInputStream(entry)) {
                    bytes = io.github.lengsukq.opaldesk.daemon.util.BoundedInput.readUpTo(input, MAX_BYTES + 1);
                }
                if (bytes.length != entry.getSize()) throw new IOException("Truncated native library");
            }
            }
            if (bytes.length < 64 || bytes.length > MAX_BYTES || bytes[0] != 0x7f
                    || bytes[1] != 'E' || bytes[2] != 'L' || bytes[3] != 'F'
                    || bytes[4] != 2 || bytes[5] != 1
                    || (bytes[18] & 255) != 183 || bytes[19] != 0) {
                throw new IOException("Invalid arm64 ELF library");
            }
            Path path = Files.createTempFile(new File(DaemonStorage.BIN).toPath(), ".opal-enet-", ".so");
            try {
                Files.write(path, bytes);
                Os.chmod(path.toString(), 0500);
                System.load(path.toAbsolutePath().toString());
                loaded = true;
                // Never mark an incompatible mapped library as usable.
                if (nativeAbiVersion() != EXPECTED_NATIVE_ABI) {
                    throw new IOException("Incompatible Moonlight native ABI");
                }
                compatible = true;
                if (extension != null) io.github.lengsukq.opaldesk.daemon.plugin.PluginCodeRuntime.activateMoonlight(extension);
                GameStreamVideoFec.enableNative();
                return true;
            } finally {
                // The dynamic linker retains its mapped file; don't leave stale executable copies.
                try { Files.deleteIfExists(path); } catch (IOException ignored) {}
            }
        } catch (android.system.ErrnoException | UnsatisfiedLinkError failure) {
            throw new IOException("GameStream native library unavailable", failure);
        }
    }
}
