package io.github.lengsukq.opaldesk.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Launches only the approved receiver, over an already-authorized ADB connection. */
public final class UsbAdbReceiverLauncher {
    public static final class NoReceiverException extends IOException {
        NoReceiverException() { super("No compatible receiver installed"); }
    }
    public static final class ReceiverLaunchException extends IOException {
        ReceiverLaunchException() { super("Receiver launch failed"); }
    }
    private static final int MAX_OUTPUT = 64 * 1024;
    private final UsbAdbConnection adb;

    public UsbAdbReceiverLauncher(UsbAdbConnection adb) {
        this.adb = adb;
    }

    public String launch(UsbAdbReverseRoute route, boolean mirror, String fingerprint, String secret) throws IOException {
        if (route == null || !route.belongsTo(adb) || !route.isReady()) throw new IOException("USB reverse route not ready");
        int port = route.remotePort();
        if (port < 1024 || port > 65535) throw new IOException("Invalid USB receiver port");
        // Do not fall back merely because starting an installed OpalCast failed.
        // A missing package is different from a denied or broken launch.
        boolean castInstalled = isInstalled(UsbAdbReceiverLaunch.CAST_PACKAGE);
        String pkg = UsbAdbReceiverLaunch.selectPackage(castInstalled,
                !castInstalled && isInstalled(UsbAdbReceiverLaunch.DESK_PACKAGE));
        if (pkg == null) throw new NoReceiverException();
        if (!route.isReady()) throw new IOException("USB reverse route closed");
        String output = shell(UsbAdbReceiverLaunch.command(pkg, port, mirror, true, fingerprint, secret));
        if (!output.contains("Status: ok") || output.contains("Error:") || output.contains("Exception")) {
            throw new ReceiverLaunchException();
        }
        return pkg;
    }

    private boolean isInstalled(String pkg) throws IOException {
        String output = shell("pm path --user current " + pkg).trim();
        for (String line : output.split("\\r?\\n")) {
            if (line.startsWith("package:") && line.length() > 8) return true;
        }
        if (output.isEmpty() || output.contains("Unknown package") || output.contains("not found")) return false;
        throw new IOException("Unable to inspect receiver installation");
    }

    private String shell(String command) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        try (UsbAdbConnection.Stream stream = adb.open("shell:" + command)) {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            for (;;) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new IOException("USB receiver command timed out");
                byte[] data = stream.read(TimeUnit.NANOSECONDS.toMillis(remaining) + 1);
                if (data == null) break;
                if (result.size() + data.length > MAX_OUTPUT) throw new IOException("ADB response too large");
                result.write(data, 0, data.length);
            }
            return new String(result.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
