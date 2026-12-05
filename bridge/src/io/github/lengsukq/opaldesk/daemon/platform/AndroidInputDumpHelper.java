package io.github.lengsukq.opaldesk.daemon.platform;

import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import io.github.lengsukq.opaldesk.daemon.input.InputDumpInspector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Bounded-timeout fallback reader for {@code dumpsys input} pointer coordinates on older Android
 * releases (Android 11–15) where {@code IInputManager.getCursorPositionInLogicalDisplay} is absent.
 */
final class AndroidInputDumpHelper {
    private static final long DUMP_TIMEOUT_MS = 1_500L;

    private static final ExecutorService DUMP_WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpalInputDumpWriter");
        t.setDaemon(true);
        return t;
    });

    private static final ExecutorService DUMP_READER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpalInputDumpReader");
        t.setDaemon(true);
        return t;
    });

    private AndroidInputDumpHelper() {}

    static InputDumpInspector.Snapshot inspectInputPointerState() {
        IBinder inputBinder = AndroidServices.getServiceBinder("input");
        if (inputBinder == null) return null;
        ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createPipe();
        } catch (IOException | RuntimeException e) {
            return null;
        }
        final ParcelFileDescriptor readEnd = pipe[0];
        final ParcelFileDescriptor writeEnd = pipe[1];
        DUMP_WRITER.execute(() -> {
            try {
                inputBinder.dump(writeEnd.getFileDescriptor(), new String[0]);
            } catch (RemoteException | RuntimeException ignored) {
            } finally {
                closeQuietly(writeEnd);
            }
        });
        Future<InputDumpInspector.Snapshot> parseFuture = DUMP_READER.submit(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(readEnd), StandardCharsets.UTF_8),
                    16384)) {
                return InputDumpInspector.parseReader(br);
            }
        });
        try {
            return parseFuture.get(DUMP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            parseFuture.cancel(true);
            closeQuietly(readEnd);
            closeQuietly(writeEnd);
            System.err.println("OPALDESK_INPUT_DUMP_TIMEOUT ms=" + DUMP_TIMEOUT_MS);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            parseFuture.cancel(true);
            closeQuietly(readEnd);
            closeQuietly(writeEnd);
            return null;
        } catch (ExecutionException | RuntimeException e) {
            closeQuietly(readEnd);
            closeQuietly(writeEnd);
            return null;
        }
    }

    private static void closeQuietly(ParcelFileDescriptor pfd) {
        if (pfd == null) return;
        try {
            pfd.close();
        } catch (IOException ignored) {
        }
    }
}
