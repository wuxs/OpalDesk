package io.github.lengsukq.opaldesk.daemon.util;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** Keeps the current append-mode log bounded while retaining recent crash context. */
final class RuntimeLogMaintenance {
    static final long MAX_BYTES = 4L * 1024 * 1024;
    static final int KEEP_BYTES = 256 * 1024;
    private RuntimeLogMaintenance() {}

    static void trim(File log, long maxBytes, int keepBytes) throws IOException {
        if (log == null || !Files.isRegularFile(log.toPath(), LinkOption.NOFOLLOW_LINKS)
                || log.length() <= maxBytes || keepBytes <= 0 || keepBytes >= maxBytes) return;
        try (RandomAccessFile file = new RandomAccessFile(log, "rw")) {
            long len = file.length();
            if (len <= maxBytes) return;
            byte[] tail = new byte[(int) Math.min(len, keepBytes)];
            file.seek(len - tail.length);
            file.readFully(tail);
            // Drop the potentially incomplete first line of the retained UTF-8 tail.
            int start = 0;
            while (start < tail.length && tail[start] != '\n') start++;
            start = start < tail.length ? start + 1 : 0;
            file.seek(0);
            file.write(tail, start, tail.length - start);
            file.setLength(tail.length - start);
        }
    }
}
