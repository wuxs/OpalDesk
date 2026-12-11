package io.github.lengsukq.opaldesk.daemon.util;

import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Private shell-owned runtime layout. Migrate only explicitly named legacy OpalDesk files. */
public final class DaemonStorage {
    public static final String LEGACY_ROOT = "/data/local/tmp";
    public static final String ROOT = LEGACY_ROOT + "/opaldesk";
    public static final String BIN = ROOT + "/bin";
    public static final String CONFIG = ROOT + "/config";
    public static final String LOGS = ROOT + "/logs";
    public static final String CACHE = ROOT + "/cache";
    public static final String BACKUP = ROOT + "/backup";
    public static final String JAR = BIN + "/opaldesk.jar";
    public static final String LOG = LOGS + "/opaldesk.log";
    public static final String PREVIOUS_LOG = LOGS + "/opaldesk.prev.log";

    private DaemonStorage() {}

    public static boolean cleanForUninstall(boolean keepConfig) {
        try {
            StructStat stat = Os.lstat(ROOT);
            if (!OsConstants.S_ISDIR(stat.st_mode) || stat.st_uid != 2000 || (stat.st_mode & 0022) != 0) return false;
            StorageMigration.cleanForUninstall(new File(LEGACY_ROOT).toPath(), new File(ROOT).toPath(),
                    keepConfig, DaemonStorage::trustedLegacyFile, DaemonStorage::trustedRuntimeDirectory);
            return true;
        } catch (IOException | android.system.ErrnoException | RuntimeException e) {
            System.err.println("OPALDESK_UNINSTALL_CLEANUP_WARN " + e.getMessage());
            return false;
        }
    }

    private static boolean trustedRuntimeDirectory(Path path) {
        try {
            StructStat stat = Os.lstat(path.toString());
            return OsConstants.S_ISDIR(stat.st_mode) && stat.st_uid == 2000 && (stat.st_mode & 0022) == 0;
        } catch (android.system.ErrnoException e) {
            return false;
        }
    }

    /** Called after dropping privileges and acquiring the daemon singleton lock. */
    public static void prepare() throws IOException {
        for (String dir : new String[]{ROOT, BIN, CONFIG, LOGS, CACHE, BACKUP}) {
            try {
                Os.mkdir(dir, 0700);
            } catch (android.system.ErrnoException e) {
                if (e.errno != OsConstants.EEXIST) throw new IOException("Cannot create " + dir, e);
            }
            try {
                StructStat stat = Os.lstat(dir);
                if (!OsConstants.S_ISDIR(stat.st_mode) || stat.st_uid != 2000
                        || (stat.st_mode & 0022) != 0) {
                    throw new IOException("Unsafe daemon directory: " + dir);
                }
                Os.chmod(dir, 0700);
            } catch (android.system.ErrnoException e) {
                throw new IOException("Cannot validate " + dir, e);
            }
        }
        StorageMigration.migrate(new File(LEGACY_ROOT).toPath(), new File(ROOT).toPath(), DaemonStorage::trustedLegacyFile);
        long staleBefore = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
        for (String dir : new String[]{LEGACY_ROOT, CACHE, BIN}) {
            try {
                StorageMigration.pruneStaleStaging(new File(dir).toPath(), staleBefore,
                        DaemonStorage::trustedLegacyFile);
            } catch (IOException e) {
                System.err.println("OPALDESK_STORAGE_CLEANUP_WARN " + e.getMessage());
            }
        }
    }

    private static boolean trustedLegacyFile(Path path) {
        try {
            StructStat stat = Os.lstat(path.toString());
            return OsConstants.S_ISREG(stat.st_mode) && (stat.st_uid == 2000 || stat.st_uid == 0);
        } catch (android.system.ErrnoException e) {
            return false;
        }
    }

    /** Root-only pre-drop enhancement uses the new journal if its shell-owned parent is safe. */
    public static File preDropRootBackup() {
        File legacy = new File(LEGACY_ROOT, "opaldesk_root_enhance_backup.conf");
        File next = new File(BACKUP, legacy.getName());
        try {
            for (String dir : new String[]{ROOT, BACKUP}) {
                StructStat stat = Os.lstat(dir);
                if (!OsConstants.S_ISDIR(stat.st_mode) || stat.st_uid != 2000 || (stat.st_mode & 0022) != 0) {
                    throw new IllegalStateException("Unsafe root backup directory: " + dir);
                }
            }
            if (Files.exists(next.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                if (!trustedLegacyFile(next.toPath())) throw new IllegalStateException("Unsafe root backup");
                return next;
            }
            // Honor an unfinished old recovery journal before creating a new one.
            if (!new File(ROOT, ".layout-v1").exists()
                    && Files.exists(legacy.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return checkedLegacyRootBackup(legacy);
            }
            return next;
        } catch (android.system.ErrnoException e) {
            if (e.errno == OsConstants.ENOENT) return checkedLegacyRootBackup(legacy);
            throw new IllegalStateException("Cannot validate root backup directory", e);
        }
    }

    private static File checkedLegacyRootBackup(File legacy) {
        if (Files.exists(legacy.toPath(), LinkOption.NOFOLLOW_LINKS) && !trustedLegacyFile(legacy.toPath())) {
            throw new IllegalStateException("Unsafe legacy root backup");
        }
        return legacy;
    }
}
