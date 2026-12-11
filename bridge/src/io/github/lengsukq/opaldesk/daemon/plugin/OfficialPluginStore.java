package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.Objects;

/** Single-owner, private store. Signed pending packages survive interrupted commits. */
public final class OfficialPluginStore {
    @FunctionalInterface
    public interface PayloadValidator {
        void validate(OfficialPluginPackage pkg) throws IOException, GeneralSecurityException;
    }
    private final Path directory;
    private final PublicKey trustedKey;
    private final String abi;

    public OfficialPluginStore(Path directory, PublicKey trustedKey, String abi) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        this.trustedKey = Objects.requireNonNull(trustedKey);
        this.abi = Objects.requireNonNull(abi);
        Files.createDirectories(this.directory);
        if (!Files.isDirectory(this.directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid private plugin directory");
        }
    }

    private Path path(OfficialPluginVerifier.Id id) { return directory.resolve(id.value + ".oplugin"); }
    private Path pending(OfficialPluginVerifier.Id id) { return directory.resolve(id.value + ".pending"); }
    private Path floorPath(OfficialPluginVerifier.Id id) { return directory.resolve(id.value + ".version-floor"); }

    private static final class Floor {
        final long version;
        final String digest;
        Floor(long version, String digest) { this.version = version; this.digest = digest; }
        boolean matches(OfficialPluginVerifier.Manifest m) {
            return version == m.version && digest != null && digest.equals(m.sha256);
        }
        void check(OfficialPluginVerifier.Manifest m) throws GeneralSecurityException {
            if (m.version < version || (m.version == version && digest != null && !digest.equals(m.sha256))) {
                throw new GeneralSecurityException("Plugin downgrade or version reuse");
            }
        }
    }

    private Floor floor(OfficialPluginVerifier.Id id) throws IOException {
        Path file = floorPath(id);
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return new Floor(1, null);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 90)
            throw new IOException("Invalid plugin version record");
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            String raw = new String(io.github.lengsukq.opaldesk.daemon.util.BoundedInput.readUpTo(input, 91), StandardCharsets.US_ASCII);
            if (!raw.matches("[1-9][0-9]{0,8} [a-f0-9]{64}")) throw new IOException("Invalid plugin version record");
            String[] fields = raw.split(" ");
            return new Floor(Long.parseLong(fields[0]), fields[1]);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid plugin version record", e);
        }
    }

    private void syncDirectory() throws IOException {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) { channel.force(true); }
    }

    private void persistFloor(OfficialPluginVerifier.Id id, OfficialPluginVerifier.Manifest manifest)
            throws IOException, GeneralSecurityException {
        Floor previous = floor(id);
        previous.check(manifest);
        if (previous.matches(manifest)) return;
        Path staged = Files.createTempFile(directory, ".floor-", ".tmp");
        try {
            Files.write(staged, (manifest.version + " " + manifest.sha256).getBytes(StandardCharsets.US_ASCII));
            try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) { channel.force(true); }
            Files.move(staged, floorPath(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
        } finally { Files.deleteIfExists(staged); }
    }

    /** Recover an interrupted promotion only when the signed payload matches the committed record. */
    private void recover(OfficialPluginVerifier.Id id) throws IOException, GeneralSecurityException {
        Path staged = pending(id);
        if (!Files.exists(staged, LinkOption.NOFOLLOW_LINKS)) return;
        Floor record = floor(id);
        OfficialPluginPackage candidate;
        try { candidate = readAt(staged, id, record.version); }
        catch (IOException | GeneralSecurityException failure) {
            Files.deleteIfExists(staged);
            return;
        }
        if (record.matches(candidate.manifest)) {
            Files.move(staged, path(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
        } else Files.deleteIfExists(staged);
    }

    public synchronized boolean exists(OfficialPluginVerifier.Id id) {
        return Files.exists(path(id), LinkOption.NOFOLLOW_LINKS) || Files.exists(pending(id), LinkOption.NOFOLLOW_LINKS);
    }

    public synchronized OfficialPluginPackage read(OfficialPluginVerifier.Id id, long minimumVersion)
            throws IOException, GeneralSecurityException {
        recover(id);
        Floor record = floor(id);
        OfficialPluginPackage pkg = readAt(path(id), id, Math.max(minimumVersion, record.version));
        record.check(pkg.manifest);
        if (!record.matches(pkg.manifest)) throw new GeneralSecurityException("Missing or inconsistent committed plugin record");
        return pkg;
    }

    /** Export only a committed, re-verified IPv6 package, never a caller-selected path. */
    public synchronized byte[] exportIpv6(long expectedVersion) throws IOException, GeneralSecurityException {
        var id = OfficialPluginVerifier.Id.IPV6;
        recover(id);
        Floor record = floor(id);
        Path file = path(id);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing IPv6 plugin");
        byte[] bytes;
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = io.github.lengsukq.opaldesk.daemon.util.BoundedInput.readUpTo(input, OfficialPluginCodePayload.MAX_IPV6_PACKAGE + 1);
        }
        if (bytes.length > OfficialPluginCodePayload.MAX_IPV6_PACKAGE) throw new IOException("IPv6 plugin too large");
        var pkg = OfficialPluginPackage.read(new java.io.ByteArrayInputStream(bytes), trustedKey, id, abi, expectedVersion);
        if (pkg.manifest.version != expectedVersion || !record.matches(pkg.manifest)
                || !"any".equals(pkg.manifest.abi) || pkg.manifest.size > OfficialPluginCodePayload.MAX_IPV6)
            throw new GeneralSecurityException("Plugin export version mismatch");
        return bytes;
    }

    private OfficialPluginPackage readAt(Path file, OfficialPluginVerifier.Id id, long minimumVersion)
            throws IOException, GeneralSecurityException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || Files.size(file) > OfficialPluginPackage.MAX_PACKAGE_BYTES) {
            throw new IOException("Missing or invalid plugin file");
        }
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return OfficialPluginPackage.read(input, trustedKey, id, abi, minimumVersion);
        }
    }

    public synchronized OfficialPluginVerifier.Manifest install(OfficialPluginVerifier.Id id,
                                                                InputStream download, long minimumVersion)
            throws IOException, GeneralSecurityException {
        return install(id, download, minimumVersion, pkg -> {});
    }

    public synchronized OfficialPluginVerifier.Manifest install(OfficialPluginVerifier.Id id,
                                                                InputStream download, long minimumVersion,
                                                                PayloadValidator validator)
            throws IOException, GeneralSecurityException {
        recover(id);
        Path target = path(id);
        Floor record = floor(id);
        OfficialPluginPackage existing = null;
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            try { existing = read(id, 1); }
            catch (IOException | GeneralSecurityException failure) {
                // A damaged package with no trustworthy version history requires
                // explicit administrator recovery; never guess its previous version.
                if (record.digest == null) throw failure;
            }
            record = floor(id);
        }
        Path staged = Files.createTempFile(directory, ".install-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(staged)) {
                byte[] buffer = new byte[8192];
                long count = 0;
                int n;
                while ((n = download.read(buffer)) != -1) {
                    if (n == 0) continue;
                    count += n;
                    if (count > OfficialPluginPackage.MAX_PACKAGE_BYTES) throw new IOException("Plugin too large");
                    output.write(buffer, 0, n);
                }
            }
            OfficialPluginPackage verified = readAt(staged, id, Math.max(minimumVersion, record.version));
            record.check(verified.manifest);
            validator.validate(verified);
            if (existing != null && record.matches(verified.manifest)
                    && existing.manifest.sha256.equals(verified.manifest.sha256)) return existing.manifest;
            try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) { channel.force(true); }
            // Durable pending payload first, then commit the version/digest, then promote.
            // Recovery can finish a committed transaction after process/power interruption.
            Files.move(staged, pending(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
            persistFloor(id, verified.manifest);
            Files.move(pending(id), target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
            return verified.manifest;
        } finally { Files.deleteIfExists(staged); }
    }

    public synchronized boolean uninstall(OfficialPluginVerifier.Id id) throws IOException, GeneralSecurityException {
        recover(id);
        if (!Files.exists(path(id), LinkOption.NOFOLLOW_LINKS)) return false;
        Floor record = floor(id);
        try { read(id, 1); }
        catch (IOException | GeneralSecurityException failure) {
            if (record.digest == null) throw failure;
        }
        // The version/digest record survives even a damaged installed payload.
        boolean removed = Files.deleteIfExists(path(id));
        syncDirectory();
        return removed;
    }
}
