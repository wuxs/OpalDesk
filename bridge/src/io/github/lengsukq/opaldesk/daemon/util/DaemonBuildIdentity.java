package io.github.lengsukq.opaldesk.daemon.util;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.Locale;

/** Capture the launched archive once. A later replacement on disk must not
 * change the identity advertised by the still-running process. */
public final class DaemonBuildIdentity {
    private static volatile String launchedSha256 = "";
    private DaemonBuildIdentity() {}

    public static void captureAtStartup() {
        String cp = System.getenv("CLASSPATH");
        if (cp == null || cp.isEmpty()) cp = System.getProperty("java.class.path", "");
        for (String entry : cp.split(File.pathSeparator)) {
            File jar = new File(entry);
            if (!jar.getName().equals("opaldesk.jar") || !jar.isFile()) continue;
            launchedSha256 = hash(jar);
            return;
        }
    }

    public static String sha256() { return launchedSha256; }

    static String hash(File file) {
        try (FileInputStream input = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) != -1) md.update(buffer, 0, n);
            StringBuilder hex = new StringBuilder(64);
            for (byte value : md.digest()) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return hex.toString();
        } catch (Exception unavailable) {
            return "";
        }
    }
}
