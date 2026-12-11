package io.github.lengsukq.opaldesk.daemon.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.DirectoryStream;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Predicate;

/** Pure JVM filesystem migration, shared by production and deterministic regression tests. */
final class StorageMigration {
    private static final String[] CONFIG_FILES = {
        "opaldesk_v2.conf", "opaldesk_profiles.conf", "opaldesk_app_counts.conf",
        "opaldesk_app_dpis.conf", "opaldesk_app_bounds.conf", "opaldesk_ime.conf",
        "opaldesk_input_bindings.json", "opaldesk_trusted_clients.conf",
        "opaldesk_trusted_peers.conf", "opaldesk_tls.p12", "opaldesk_tls_cert.p12"
    };
    private static final String[] BACKUP_FILES = {
        "opaldesk_ime_backup.conf", "opaldesk_compat_backup.conf", "opaldesk_audio_backup.conf",
        "opaldesk_ext_display_backup.conf", "opaldesk_ext_ime_policy_backup.conf",
        "opaldesk_blackout_backup.conf", "opaldesk_root_enhance_backup.conf"
    };

    private StorageMigration() {}

    /** Runs only after an explicit uninstall request and normal daemon teardown. */
    static void cleanForUninstall(Path legacy, Path root, boolean keepConfig,
                                  Predicate<Path> trusted, Predicate<Path> trustedDirectory) throws IOException {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe storage root");
        Path backup = root.resolve("backup");
        if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe recovery directory");
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(backup)) {
                if (entries.iterator().hasNext()) throw new IOException("Recovery journal still present");
            }
        }
        for (String name : BACKUP_FILES) {
            if (Files.exists(legacy.resolve(name), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Legacy recovery journal still present");
        }
        String[] legacyRuntimeDirs = {"opaldesk_cam", "opaldesk_apk_stage", "opaldesk_apk_work"};
        for (String name : legacyRuntimeDirs) {
            Path dir = legacy.resolve(name);
            if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)
                    && (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || !trustedDirectory.test(dir))) {
                throw new IOException("Unsafe legacy directory: " + name);
            }
        }
        for (String name : legacyRuntimeDirs) deleteTree(legacy.resolve(name));
        for (String name : new String[]{"bin", "logs", "cache"}) deleteTree(root.resolve(name));
        for (String name : new String[]{"opaldesk.jar", "opaldesk.log", "opaldesk.prev.log", "opaldesk.jar.new"}) {
            deleteLegacyFile(legacy.resolve(name), trusted);
        }
        if (!keepConfig) {
            for (String name : CONFIG_FILES) deleteLegacyFile(legacy.resolve(name), trusted);
            deleteTree(root.resolve("config"));
            Files.deleteIfExists(root.resolve(".layout-v1"));
            Files.deleteIfExists(backup);
        }
        // Only exact activation-staging names are eligible; no broad opaldesk* glob.
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(legacy)) {
            for (Path path : entries) {
                if (path.getFileName().toString().matches("opd_[0-9a-f]{16}\\.jar|opaldesk\\.[A-Za-z0-9]{6}|opd_src\\.apk")) {
                    deleteLegacyFile(path, trusted);
                }
            }
        }
        if (!keepConfig) Files.delete(root);
    }

    private static void deleteLegacyFile(Path path, Predicate<Path> trusted) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !trusted.test(path)) {
            throw new IOException("Unsafe legacy file: " + path.getFileName());
        }
        Files.delete(path);
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        // Do not follow links, including links inside an owned runtime directory.
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
                for (Path child : entries) deleteTree(child);
            }
        }
        Files.delete(path);
    }

    static void pruneStaleStaging(Path directory, long beforeMillis, Predicate<Path> trusted) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path path : entries) {
                String name = path.getFileName().toString();
                if (!name.matches("opd_[0-9a-f]{16}\\.jar|opaldesk\\.[A-Za-z0-9]{6}|opaldesk\\.jar\\.new|opd_src\\.apk")) continue;
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !trusted.test(path)) continue;
                if (Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis() < beforeMillis) {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        System.err.println("OPALDESK_STORAGE_STALE_RETAINED " + name);
                    }
                }
            }
        }
    }

    /** Destination always wins. Conflicting legacy files are kept, never overwritten or deleted. */
    static void migrate(Path legacy, Path root, Predicate<Path> trusted) throws IOException {
        // Verify known persistent targets even after the initial migration.
        for (String name : CONFIG_FILES) validateTarget(root.resolve("config").resolve(name));
        for (String name : BACKUP_FILES) validateTarget(root.resolve("backup").resolve(name));
        Path marker = root.resolve(".layout-v1");
        // Logs can still be written by legacy launchers after config migration.
        // They have an independent lifetime; never revive deleted config entries.
        Path previous = root.resolve("logs/opaldesk.prev.log");
        try {
            if (!Files.exists(previous, LinkOption.NOFOLLOW_LINKS)) {
                migrateOne(legacy.resolve("opaldesk.prev.log"), previous, trusted);
            }
        } catch (IOException e) {
            System.err.println("OPALDESK_STORAGE_PREVIOUS_LOG_RETAINED " + e.getMessage());
        }
        if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unsafe migration marker: " + marker);
            }
            return;
        }
        for (String name : CONFIG_FILES) migrateOne(legacy.resolve(name), root.resolve("config").resolve(name), trusted);
        for (String name : BACKUP_FILES) migrateOne(legacy.resolve(name), root.resolve("backup").resolve(name), trusted);
        AtomicFiles.writeAtomicUtf8(marker.toFile(), "1\n");
    }

    private static void validateTarget(Path target) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe daemon file: " + target);
        }
    }

    private static void migrateOne(Path source, Path target, Predicate<Path> trusted) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unsafe daemon file: " + target);
            }
            return;
        }
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS) || !trusted.test(source)) {
            System.err.println("OPALDESK_STORAGE_SKIP_UNTRUSTED " + source.getFileName());
            return;
        }
        String name = source.getFileName().toString();
        if ((name.equals("opaldesk_app_dpis.conf") || name.equals("opaldesk_app_bounds.conf"))
                && Files.size(source) == 0) {
            try {
                Files.deleteIfExists(source);
            } catch (IOException e) {
                System.err.println("OPALDESK_STORAGE_LEGACY_RETAINED " + name);
            }
            return;
        }
        // Copy before removing the source. Moving a root-owned 0600 file into the
        // new directory can make it permanently unreadable to uid 2000.
        if (!Files.isReadable(source)) throw new IOException("Legacy daemon file is unreadable: " + name);
        Path tmp = Files.createTempFile(target.getParent(), ".migrate-", ".tmp");
        try {
            if (!trusted.test(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unsafe migration source: " + name);
            }
            Files.copy(source, tmp, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS);
            if (!Files.isRegularFile(tmp, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe migration copy: " + name);
            // The copied file is owned by the daemon; do not inherit legacy permissions.
            FilePermissions.privateFile(tmp);
            try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(tmp, java.nio.file.StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
        try {
            if (trusted.test(source)) Files.deleteIfExists(source);
        } catch (IOException e) {
            System.err.println("OPALDESK_STORAGE_LEGACY_RETAINED " + name);
        }
    }

    private static final class FilePermissions {
        static void privateFile(Path path) throws IOException {
            Files.setPosixFilePermissions(path, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        }
    }

}
