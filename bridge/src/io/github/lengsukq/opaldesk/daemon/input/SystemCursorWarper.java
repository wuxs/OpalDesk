package io.github.lengsukq.opaldesk.daemon.input;

import android.os.SystemClock;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.stream.UhidWarpMouse;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pre-positions the real system mouse cursor on the destination display <em>before</em> physical
 * mouse rebinding, using {@link UhidWarpMouse} plus real cursor coordinates from
 * {@link AndroidServices#getDirectCursorPosition(int)} (Android 16/17, ~30us) with automatic
 * {@code dumpsys input} fallback on older Android releases.
 *
 * <p>All positioning completes before the physical mouse is rebound onto the destination display so
 * the virtual warp mouse never fights the user's hand or triggers post-switch corner slams.
 */
final class SystemCursorWarper {
    private static final long ASSOC_SETTLE_MS = 12L;
    private static final long DIRECT_STEP_SETTLE_MS = 5L;
    private static final long DUMP_STEP_SETTLE_MS = 10L;
    private static final long POST_WARP_GRACE_MS = 120L;
    private static final long MAX_WARP_ACTIVE_MS = 500L;

    static final class WarpResult {
        final float finalX;
        final float finalY;
        final boolean converged;

        WarpResult(float finalX, float finalY, boolean converged) {
            this.finalX = finalX;
            this.finalY = finalY;
            this.converged = converged;
        }
    }

    private final AndroidServices services;
    private final Object mouseLock = new Object();
    private final AtomicLong generation = new AtomicLong(0L);
    private final AtomicBoolean warping = new AtomicBoolean(false);
    private volatile long warpingDeadlineUptimeMs = 0L;
    private volatile long suppressUntilUptimeMs = 0L;
    private volatile float lastCalibratedGain = CursorWarpPlanner.DEFAULT_GAIN;
    private volatile boolean shutdown = false;
    private UhidWarpMouse warpMouse;

    private final ExecutorService bgExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpalCursorWarp");
        t.setDaemon(true);
        return t;
    });

    SystemCursorWarper(AndroidServices services) {
        this.services = services;
    }

    boolean isWarpingOrGraceActive() {
        long now = SystemClock.uptimeMillis();
        return (warping.get() && now < warpingDeadlineUptimeMs) || now < suppressUntilUptimeMs;
    }

    /** Pre-warms the UHID warp mouse asynchronously on the opposite (next-target) display. */
    void prewarmAsync(String displayUniqueId, int displayPort) {
        if (shutdown || services == null || services.inputManager == null) return;
        if ((displayUniqueId == null || displayUniqueId.isEmpty()) && displayPort < 0) return;
        final long gen = generation.get();
        try {
            bgExec.execute(() -> {
                if (shutdown || generation.get() != gen) return;
                UhidWarpMouse mouse = ensureMouse();
                if (mouse != null) {
                    mouse.ensureOpenAndAssociated(displayUniqueId, displayPort);
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    /**
     * Quietly re-arms {@link UhidWarpMouse} onto the opposite display after the physical mouse has
     * been rebound, so both displays keep active {@code MousePointerController}s ready for the next
     * return crossing.
     */
    void rearmOppositeAsync(String nextUniqueId, int nextPort) {
        suppressUntilUptimeMs = SystemClock.uptimeMillis() + POST_WARP_GRACE_MS;
        prewarmAsync(nextUniqueId, nextPort);
    }

    /** Cancels any pending async prewarm (e.g. manual mouse switch or display removal). */
    void cancelPending() {
        generation.incrementAndGet();
        warping.set(false);
    }

    /**
     * Synchronously positions the cursor on {@code targetDisplayId} BEFORE the physical mouse is
     * rebound onto it. Because the physical mouse is not yet routed to {@code targetDisplayId},
     * closed-loop calibration observes pure warp displacement with zero hand-motion interference.
     */
    WarpResult prePositionBeforeRebindSync(
            int targetDisplayId,
            String displayUniqueId,
            int displayPort,
            int entryEdge,
            float targetX,
            float targetY,
            int displayWidth,
            int displayHeight) {
        if (shutdown || services == null || services.inputManager == null
                || entryEdge == BridgeProtocol.MOUSE_ENTRY_EDGE_NONE
                || displayWidth <= 0 || displayHeight <= 0
                || !Float.isFinite(targetX) || !Float.isFinite(targetY)) {
            return new WarpResult(targetX, targetY, false);
        }

        final long gen = generation.incrementAndGet();
        warpingDeadlineUptimeMs = SystemClock.uptimeMillis() + MAX_WARP_ACTIVE_MS;
        warping.set(true);
        float finalX = targetX;
        float finalY = targetY;
        boolean converged = false;
        try {
            UhidWarpMouse mouse = ensureMouse();
            if (mouse == null) return new WarpResult(targetX, targetY, false);
            boolean wasReady = mouse.isOpenAndAssociatedWith(displayUniqueId, displayPort);
            if (!wasReady) {
                if (!mouse.ensureOpenAndAssociated(displayUniqueId, displayPort)) {
                    return new WarpResult(targetX, targetY, false);
                }
                SystemClock.sleep(ASSOC_SETTLE_MS);
            }
            if (shutdown || generation.get() != gen) {
                return new WarpResult(targetX, targetY, false);
            }

            boolean directApi = services.hasDirectCursorPositionApi();
            long settleMs = directApi ? DIRECT_STEP_SETTLE_MS : DUMP_STEP_SETTLE_MS;
            InputDumpInspector.PointerPosition pos = readLivePointerPosition(targetDisplayId);
            if (pos != null) {
                float curX = pos.x;
                float curY = pos.y;
                float gain = lastCalibratedGain;
                finalX = curX;
                finalY = curY;
                int steps = 0;

                for (int iter = 0; iter < CursorWarpPlanner.MAX_CLOSED_LOOP_ITERATIONS; iter++) {
                    if (shutdown || generation.get() != gen) break;
                    if (CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY)) {
                        converged = true;
                        break;
                    }
                    CursorWarpPlanner.StepPlan plan = CursorWarpPlanner.planClosedLoopStep(
                            curX, curY, targetX, targetY, gain);
                    if (plan.packets.isEmpty()) {
                        converged = true;
                        break;
                    }
                    if (!emitBurst(mouse, plan.packets)) break;
                    steps++;

                    SystemClock.sleep(settleMs);
                    InputDumpInspector.PointerPosition next = readLivePointerPosition(targetDisplayId);
                    if (next == null) break;

                    gain = CursorWarpPlanner.updateGainEstimate(
                            gain, plan.totalCountsX, plan.totalCountsY,
                            curX, curY, next.x, next.y, displayWidth, displayHeight);
                    lastCalibratedGain = gain;
                    curX = next.x;
                    curY = next.y;
                    finalX = curX;
                    finalY = curY;
                    if (CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY)) {
                        converged = true;
                        break;
                    }
                }
                if (!converged) {
                    System.err.println("OPALDESK_CURSOR_WARP_UNCONVERGED api=" + (directApi ? "binder" : "dump")
                            + " displayId=" + targetDisplayId
                            + " target=(" + Math.round(targetX) + "," + Math.round(targetY) + ")"
                            + " final=(" + Math.round(finalX) + "," + Math.round(finalY) + ")"
                            + " steps=" + steps
                            + " gain=" + String.format(java.util.Locale.US, "%.2f", lastCalibratedGain));
                }
                return new WarpResult(finalX, finalY, converged);
            }

            // Fallback only when no live cursor position API exists (e.g. older ROMs without
            // dumpsys cursor output): single pre-rebind 1D-slam burst, never repeated after rebind.
            List<CursorWarpPlanner.DeltaPacket> burst = CursorWarpPlanner.planInstantEdgeEntryBurst(
                    entryEdge, Float.NaN, Float.NaN, targetX, targetY,
                    displayWidth, displayHeight, lastCalibratedGain);
            converged = !burst.isEmpty() && emitBurst(mouse, burst);
            if (!converged) {
                System.err.println("OPALDESK_CURSOR_WARP_BURST_FAIL displayId=" + targetDisplayId
                        + " edge=" + entryEdge + " packets=" + burst.size());
            }
            return new WarpResult(targetX, targetY, converged);
        } finally {
            suppressUntilUptimeMs = SystemClock.uptimeMillis() + POST_WARP_GRACE_MS;
            warping.set(false);
        }
    }

    void releaseAndClose() {
        generation.incrementAndGet();
        warping.set(false);
        UhidWarpMouse toClose;
        synchronized (mouseLock) {
            toClose = warpMouse;
            warpMouse = null;
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    void shutdown() {
        shutdown = true;
        releaseAndClose();
        bgExec.shutdownNow();
    }

    private UhidWarpMouse ensureMouse() {
        synchronized (mouseLock) {
            if (shutdown || services == null || services.inputManager == null) return null;
            if (warpMouse == null) {
                warpMouse = new UhidWarpMouse(services.inputManager, services.iInputManager);
            }
            return warpMouse;
        }
    }

    private InputDumpInspector.PointerPosition readLivePointerPosition(int displayId) {
        if (services == null) return null;
        if (services.hasDirectCursorPositionApi()) {
            return services.getDirectCursorPosition(displayId);
        }
        InputDumpInspector.Snapshot snap = services.inspectInputPointerState();
        return (snap != null) ? snap.getForDisplay(displayId) : null;
    }

    private static boolean emitBurst(UhidWarpMouse mouse, List<CursorWarpPlanner.DeltaPacket> packets) {
        if (mouse == null || packets == null || packets.isEmpty()) return true;
        int n = packets.size();
        int[] dxs = new int[n];
        int[] dys = new int[n];
        for (int i = 0; i < n; i++) {
            CursorWarpPlanner.DeltaPacket p = packets.get(i);
            dxs[i] = p.dx;
            dys[i] = p.dy;
        }
        return mouse.sendRelativeMovesBatch(dxs, dys);
    }
}
