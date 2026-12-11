package io.github.lengsukq.opaldesk.daemon.stream;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Cursorless right-click fallback for the Linux {@code /dev/uhid} backend.
 *
 * <p>The UHID fallback device is a touchscreen + keyboard, not a mouse, so it cannot carry a real
 * {@code BUTTON_SECONDARY}. For a physical external mouse we synthesize a touch long-press at the
 * right-click coordinates instead: web remote desktops (noVNC / Guacamole / RustDesk Web) map a
 * touch long-press to their context menu, and most native Android views map it to
 * {@code onLongClick}. This is deliberately separate from the hardware-touchpad path, which keeps
 * the historical "right button = Back" mapping.
 */
final class UhidLongPressSynthesizer {
    interface ContactEmitter {
        boolean emit(float px, float py, int dispW, int dispH, boolean tipDown);
    }

    /** Slightly above Android's default 500ms long-press timeout. */
    static final long LONG_PRESS_MS = 520L;

    private final int displayId;
    private final BooleanSupplier isClosed;
    private final BooleanSupplier isUserTouchActive;
    private final ContactEmitter emitter;
    private final Object lock = new Object();

    private ScheduledExecutorService executor;
    private ScheduledFuture<?> pendingLift;
    private boolean active = false;
    private float x = 0f;
    private float y = 0f;
    private int dispW = 2;
    private int dispH = 2;

    UhidLongPressSynthesizer(
            int displayId,
            BooleanSupplier isClosed,
            BooleanSupplier isUserTouchActive,
            ContactEmitter emitter) {
        this.displayId = displayId;
        this.isClosed = isClosed;
        this.isUserTouchActive = isUserTouchActive;
        this.emitter = emitter;
    }

    boolean start(float px, float py, int width, int height) {
        if (isClosed.getAsBoolean() || isUserTouchActive.getAsBoolean()) return false;
        int safeW = Math.max(2, width);
        int safeH = Math.max(2, height);
        float clampedX = clamp(px, safeW);
        float clampedY = clamp(py, safeH);

        ScheduledExecutorService exec;
        synchronized (lock) {
            cancelLocked(true);
            exec = ensureExecutorLocked();
            active = true;
            x = clampedX;
            y = clampedY;
            dispW = safeW;
            dispH = safeH;
        }
        if (!emitter.emit(clampedX, clampedY, safeW, safeH, true)) {
            synchronized (lock) {
                active = false;
            }
            return false;
        }
        synchronized (lock) {
            if (!active || isClosed.getAsBoolean()) return false;
            pendingLift = exec.schedule(this::finish, LONG_PRESS_MS, TimeUnit.MILLISECONDS);
        }
        return true;
    }

    void cancel() {
        synchronized (lock) {
            cancelLocked(true);
        }
    }

    ScheduledExecutorService detachAndStopLocked() {
        synchronized (lock) {
            cancelLocked(true);
            ScheduledExecutorService exec = executor;
            executor = null;
            return exec;
        }
    }

    private void finish() {
        float lx;
        float ly;
        int lw;
        int lh;
        synchronized (lock) {
            pendingLift = null;
            if (!active) return;
            active = false;
            lx = x;
            ly = y;
            lw = dispW;
            lh = dispH;
        }
        if (!isClosed.getAsBoolean()) {
            emitter.emit(lx, ly, lw, lh, false);
        }
    }

    private void cancelLocked(boolean liftContactIfActive) {
        if (pendingLift != null) {
            pendingLift.cancel(false);
            pendingLift = null;
        }
        if (!active) return;
        active = false;
        if (liftContactIfActive && !isClosed.getAsBoolean()) {
            emitter.emit(x, y, dispW, dispH, false);
        }
    }

    private ScheduledExecutorService ensureExecutorLocked() {
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "OpalUhidLongPress-" + displayId);
                t.setDaemon(true);
                return t;
            });
        }
        return executor;
    }

    private static float clamp(float value, int dim) {
        if (!Float.isFinite(value)) return dim * 0.5f;
        return Math.max(0f, Math.min(dim - 1f, value));
    }
}
