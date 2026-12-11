package io.github.lengsukq.opaldesk.daemon.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Bounded read compatible with the daemon's Android 11 runtime (no Java 11 InputStream APIs). */
public final class BoundedInput {
    private BoundedInput() {}

    public static byte[] readUpTo(InputStream input, int limit) throws IOException {
        if (limit < 0) throw new IllegalArgumentException("Negative read limit");
        byte[] buffer = new byte[Math.min(8192, limit)];
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(8192, limit));
        while (output.size() < limit) {
            int n = input.read(buffer, 0, Math.min(buffer.length, limit - output.size()));
            if (n < 0) break;
            if (n == 0) {
                int value = input.read();
                if (value < 0) break;
                output.write(value);
            } else output.write(buffer, 0, n);
        }
        return output.toByteArray();
    }
}
