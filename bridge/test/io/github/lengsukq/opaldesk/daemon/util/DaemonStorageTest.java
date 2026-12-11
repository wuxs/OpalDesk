package io.github.lengsukq.opaldesk.daemon.util;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class DaemonStorageTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Path legacy;
    private Path root;

    @Before public void setup() throws IOException {
        legacy = tmp.newFolder("legacy").toPath();
        root = Files.createDirectory(legacy.resolve("opaldesk"));
        for (String dir : new String[]{"config", "backup", "logs", "bin", "cache"}) {
            Files.createDirectory(root.resolve(dir));
        }
    }

    @Test public void cleanUninstallRejectsLegacyDirectorySymlinkBeforeDeletingFiles() throws IOException {
        Path outside = tmp.newFolder("outside").toPath();
        write(outside.resolve("untouched"), "safe");
        Files.createSymbolicLink(legacy.resolve("opaldesk_cam"), outside);
        write(root.resolve("bin/opaldesk.jar"), "jar");
        try {
            StorageMigration.cleanForUninstall(legacy, root, false, path -> true, path -> true);
            fail("Unsafe legacy directory must block cleanup");
        } catch (IOException expected) {
            assertTrue(Files.exists(root.resolve("bin/opaldesk.jar")));
            assertEquals("safe", read(outside.resolve("untouched")));
        }
    }

    @Test public void cleanUninstallCanKeepConfiguration() throws IOException {
        write(root.resolve("config/opaldesk_v2.conf"), "dpi=240");
        write(root.resolve("bin/opaldesk.jar"), "jar");
        write(legacy.resolve("opaldesk.log"), "log");
        write(legacy.resolve("other.log"), "other");
        Path camera = Files.createDirectory(legacy.resolve("opaldesk_cam"));
        write(camera.resolve("meta.json"), "{}");
        StorageMigration.cleanForUninstall(legacy, root, true, path -> true, path -> true);
        assertFalse(Files.exists(camera));
        assertTrue(Files.exists(root.resolve("config/opaldesk_v2.conf")));
        assertFalse(Files.exists(root.resolve("bin")));
        assertFalse(Files.exists(legacy.resolve("opaldesk.log")));
        assertTrue(Files.exists(legacy.resolve("other.log")));
    }

    @Test public void cleanUninstallRemovesConfigWithoutFollowingSymlinks() throws IOException {
        Path outside = tmp.newFile("untouched").toPath();
        write(outside, "safe");
        write(root.resolve("config/opaldesk_v2.conf"), "dpi=240");
        write(legacy.resolve("opaldesk_profiles.conf"), "old");
        Files.createSymbolicLink(root.resolve("cache/link"), outside);
        StorageMigration.cleanForUninstall(legacy, root, false, path -> true, path -> true);
        assertFalse(Files.exists(root));
        assertFalse(Files.exists(legacy.resolve("opaldesk_profiles.conf")));
        assertEquals("safe", read(outside));
    }

    @Test public void cleanUninstallKeepsPendingRecoveryJournal() throws IOException {
        Path journal = root.resolve("backup/opaldesk_ime_backup.conf");
        write(journal, "restore=1");
        write(root.resolve("config/opaldesk_v2.conf"), "dpi=240");
        try {
            StorageMigration.cleanForUninstall(legacy, root, false, path -> true, path -> true);
            fail("Pending recovery must block cleanup");
        } catch (IOException expected) {
            assertTrue(Files.exists(journal));
            assertTrue(Files.exists(root.resolve("config/opaldesk_v2.conf")));
        }
    }

    @Test public void legacyPreviousLogCanArriveAfterConfigMigration() throws IOException {
        StorageMigration.migrate(legacy, root, path -> true);
        Path old = legacy.resolve("opaldesk.prev.log");
        write(old, "legacy crash");
        StorageMigration.migrate(legacy, root, path -> true);
        assertEquals("legacy crash", read(root.resolve("logs/opaldesk.prev.log")));
        assertFalse(Files.exists(old));
        write(old, "older crash");
        StorageMigration.migrate(legacy, root, path -> true);
        assertEquals("legacy crash", read(root.resolve("logs/opaldesk.prev.log")));
        assertEquals("older crash", read(old));
    }

    @Test public void migratedConfigUsesPrivatePermissions() throws IOException {
        Path old = legacy.resolve("opaldesk_v2.conf");
        write(old, "dpi=240");
        Files.setPosixFilePermissions(old, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        StorageMigration.migrate(legacy, root, path -> true);
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"),
                Files.getPosixFilePermissions(root.resolve("config/opaldesk_v2.conf")));
    }

    private void write(Path path, String value) throws IOException {
        Files.write(path, value.getBytes(StandardCharsets.UTF_8));
    }

    private String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    @Test public void migratesConfigBackupAndTrustWithoutTouchingOtherFiles() throws IOException {
        write(legacy.resolve("opaldesk_v2.conf"), "dpi=240");
        write(legacy.resolve("opaldesk_ime.conf"), "ime=original");
        write(legacy.resolve("opaldesk_root_enhance_backup.conf"), "restore=1");
        write(legacy.resolve("opaldesk_trusted_peers.conf"), "peer");
        write(legacy.resolve("other.log"), "unrelated");
        StorageMigration.migrate(legacy, root, path -> true);
        assertEquals("dpi=240", read(root.resolve("config/opaldesk_v2.conf")));
        assertEquals("ime=original", read(root.resolve("config/opaldesk_ime.conf")));
        assertEquals("restore=1", read(root.resolve("backup/opaldesk_root_enhance_backup.conf")));
        assertEquals("peer", read(root.resolve("config/opaldesk_trusted_peers.conf")));
        assertFalse(Files.exists(legacy.resolve("opaldesk_v2.conf")));
        assertEquals("unrelated", read(legacy.resolve("other.log")));
    }

    @Test public void newerDestinationWinsAndMigrationNeverResurrectsClearedConfig() throws IOException {
        Path old = legacy.resolve("opaldesk_app_dpis.conf");
        Path current = root.resolve("config/opaldesk_app_dpis.conf");
        write(old, "old=160");
        write(current, "new=240");
        StorageMigration.migrate(legacy, root, path -> true);
        assertEquals("new=240", read(current));
        assertEquals("old=160", read(old));
        Files.delete(current);
        StorageMigration.migrate(legacy, root, path -> true);
        assertFalse(Files.exists(current));
    }

    @Test public void emptyOptionalConfigsDoNotCreateFiles() throws IOException {
        Path old = legacy.resolve("opaldesk_app_bounds.conf");
        write(old, "");
        StorageMigration.migrate(legacy, root, path -> true);
        assertFalse(Files.exists(root.resolve("config/opaldesk_app_bounds.conf")));
        assertFalse(Files.exists(old));
    }

    @Test public void rejectsLegacySymlinksAndUntrustedFiles() throws IOException {
        Path outside = tmp.newFile("outside").toPath();
        write(outside, "untouched");
        Files.createSymbolicLink(legacy.resolve("opaldesk_v2.conf"), outside);
        write(legacy.resolve("opaldesk_ime.conf"), "untrusted");
        StorageMigration.migrate(legacy, root, path -> false);
        assertFalse(Files.exists(root.resolve("config/opaldesk_v2.conf")));
        assertFalse(Files.exists(root.resolve("config/opaldesk_ime.conf")));
        assertEquals("untouched", read(outside));
    }

    @Test public void staleCleanupOnlyRemovesOldOwnedKnownStagingFiles() throws IOException {
        Path stale = legacy.resolve("opd_1234567890abcdef.jar");
        Path fresh = legacy.resolve("opd_abcdef1234567890.jar");
        Path unknown = legacy.resolve("other.jar");
        Path untrusted = legacy.resolve("opaldesk.jar.new");
        for (Path path : new Path[]{stale, fresh, unknown, untrusted}) write(path, "data");
        long now = System.currentTimeMillis();
        for (Path path : new Path[]{stale, unknown, untrusted})
            Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(now - 10000));
        StorageMigration.pruneStaleStaging(legacy, now - 5000, path -> !path.equals(untrusted));
        assertFalse(Files.exists(stale));
        assertTrue(Files.exists(fresh));
        assertTrue(Files.exists(unknown));
        assertTrue(Files.exists(untrusted));
    }

    @Test public void boundedLogRetainsLatestCompleteLines() throws IOException {
        Path log = root.resolve("logs/opaldesk.log");
        write(log, "old line\n".repeat(100) + "latest one\nlatest two\n");
        RuntimeLogMaintenance.trim(log.toFile(), 300, 40);
        assertTrue(Files.size(log) <= 40);
        assertTrue(read(log).endsWith("latest one\nlatest two\n"));
        Path small = root.resolve("logs/short.log");
        write(small, "keep");
        RuntimeLogMaintenance.trim(small.toFile(), 300, 40);
        assertEquals("keep", read(small));
    }

    @Test public void rejectsDestinationSymlinkEvenAfterMigration() throws IOException {
        StorageMigration.migrate(legacy, root, path -> true);
        Path outside = tmp.newFile("outside").toPath();
        Files.createSymbolicLink(root.resolve("config/opaldesk_v2.conf"), outside);
        try {
            StorageMigration.migrate(legacy, root, path -> true);
            fail("Expected unsafe destination rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Unsafe daemon file"));
        }
    }
}
