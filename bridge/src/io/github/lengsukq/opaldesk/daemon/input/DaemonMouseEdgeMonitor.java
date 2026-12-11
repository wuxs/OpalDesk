package io.github.lengsukq.opaldesk.daemon.input;

import android.os.SystemClock;
import android.view.Display;

import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.util.ShellCommand;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Rootless ({@code uid=2000}, group {@code input}) global physical-mouse edge-crossing monitor.
 *
 * <p>Reads raw {@code EV_REL} / {@code EV_KEY} packets from physical mouse {@code /dev/input/event*}
 * nodes (zero CPU when idle) and queries live cursor coordinates directly from AOSP's
 * {@code IInputManager.getCursorPositionInLogicalDisplay(int)} (~30us on Android 16/17), falling
 * back to throttled {@code dumpsys input} inspection on older Android releases. Never falls back to
 * uncalibrated blind open-loop coordinate guessing.
 */
final class DaemonMouseEdgeMonitor {
    private static final String SYSFS_INPUT_ROOT = "/sys/class/input";
    private static final long LEGACY_DUMP_INTERVAL_MS = 35L;
    private static final long LEGACY_NEAR_EDGE_INTERVAL_MS = 12L;
    private static final long LEGACY_IDLE_RESEED_MS = 220L;
    private static final int LEGACY_EDGE_PREFETCH_PX = 80;

    interface SwitchCallback {
        void onDaemonEdgeSwitch(DaemonMouseEdgePolicy.SwitchDecision decision);
    }

    private final AndroidServices services;
    private final SystemCursorWarper warper;
    private final SwitchCallback switchCallback;
    private volatile ExternalMouseRouter.TrackpadGestureListener gestureListener;
    private final DaemonMouseEdgePolicy.EdgeStateMachine stateMachine =
            new DaemonMouseEdgePolicy.EdgeStateMachine();

    private final Object lifecycleLock = new Object();
    private final Object rescanLock = new Object();
    private final List<FileInputStream> openStreams = new ArrayList<>();
    private final Set<String> openPaths = new LinkedHashSet<>();
    private final AtomicBoolean enabled = new AtomicBoolean(false);
    private volatile int generation = 0;
    private volatile int openReaderCount = 0;
    private volatile int configuredExternalDisplayId = -1;
    private volatile boolean shutdown = false;

    private final ExecutorService rescanExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpalAutoEdgeRescan");
        t.setDaemon(true);
        return t;
    });

    // Coalesced evdev motion accumulator so high-polling mice (500-1000Hz) never flood sampleExec
    private final Object pendingLock = new Object();
    private int pendingDx = 0;
    private int pendingDy = 0;
    private volatile boolean liveButtonsHeld = false;
    private long pendingUptimeMs = 0L;
    private int pendingGen = 0;
    private boolean evalScheduled = false;

    // Legacy (Android 11-15 dumpsys-fallback) cursor cache, owned solely by sampleExec
    private float legacyEstX = Float.NaN;
    private float legacyEstY = Float.NaN;
    private int legacyEstDisplayId = -1;
    private long lastLegacyDumpMs = 0L;
    private long lastMotionMs = 0L;
    private boolean sawLegacyDumpCoords = false;

    private final ExecutorService sampleExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OpalAutoEdgeEval");
        t.setDaemon(true);
        return t;
    });

    DaemonMouseEdgeMonitor(
            AndroidServices services,
            SystemCursorWarper warper,
            SwitchCallback switchCallback) {
        this.services = services;
        this.warper = warper;
        this.switchCallback = switchCallback;
    }

    void setTrackpadGestureListener(ExternalMouseRouter.TrackpadGestureListener listener) {
        gestureListener = listener;
    }

    private boolean systemSwipesExplicitlyDisabled() {
        if (android.os.Build.VERSION.SDK_INT < 36 || services == null || services.context == null) return false;
        try {
            return android.provider.Settings.System.getInt(services.context.getContentResolver(),
                    "touchpad_system_gestures", -1) == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Updates global auto-edge configuration from Helper. Starts evdev readers when enabled with a
     * valid physical display layout, or tears them down cleanly when disabled.
     *
     * @return {@code true} if at least one physical mouse evdev reader is open and monitoring.
     */
    boolean configure(
            boolean wantEnabled,
            int externalDisplayId,
            List<DaemonMouseEdgePolicy.ArrangedDisplayRect> layout,
            int currentSideDisplayId,
            boolean hasSeed,
            int seedDisplayId,
            float seedX,
            float seedY) {
        if (shutdown || !wantEnabled || externalDisplayId <= 0 || layout == null || layout.size() < 2) {
            stop();
            return false;
        }
        configuredExternalDisplayId = externalDisplayId;
        stateMachine.configure(layout, currentSideDisplayId);
        if (hasSeed && seedDisplayId >= 0 && Float.isFinite(seedX) && Float.isFinite(seedY)) {
            sampleExec.execute(() -> {
                legacyEstDisplayId = seedDisplayId;
                legacyEstX = seedX;
                legacyEstY = seedY;
            });
        }
        boolean alreadyActive;
        synchronized (lifecycleLock) {
            alreadyActive = enabled.get() && openReaderCount > 0;
            if (!alreadyActive) {
                enabled.set(true);
            }
        }
        if (alreadyActive) {
            return true;
        }
        return startReadersSync();
    }

    /** Refreshes physical mouse evdev readers after an InputDevice add/remove topology event. */
    void onInputTopologyChanged() {
        if (shutdown || !enabled.get()) return;
        try {
            rescanExec.execute(() -> {
                if (!shutdown && enabled.get()) {
                    startReadersSync();
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    void onExternalSideChanged(int newSideDisplayId) {
        clearPendingDeltas();
        stateMachine.onExternalSideChanged(newSideDisplayId);
        if (!shutdown) {
            sampleExec.execute(() -> {
                legacyEstDisplayId = newSideDisplayId;
                legacyEstX = Float.NaN;
                legacyEstY = Float.NaN;
                lastLegacyDumpMs = 0L;
            });
        }
    }

    void onWarpSettled(int displayId, float finalX, float finalY, int logicalW, int logicalH) {
        clearPendingDeltas();
        long nowMs = SystemClock.uptimeMillis();
        stateMachine.onWarpSettled(displayId, finalX, finalY, logicalW, logicalH, nowMs);
        if (!shutdown) {
            sampleExec.execute(() -> {
                legacyEstDisplayId = displayId;
                legacyEstX = finalX;
                legacyEstY = finalY;
                lastLegacyDumpMs = nowMs;
            });
        }
    }

    void stop() {
        clearPendingDeltas();
        List<FileInputStream> toClose;
        synchronized (lifecycleLock) {
            enabled.set(false);
            generation++;
            openReaderCount = 0;
            configuredExternalDisplayId = -1;
            toClose = new ArrayList<>(openStreams);
            openStreams.clear();
            openPaths.clear();
        }
        for (FileInputStream fis : toClose) {
            try { fis.close(); } catch (IOException ignored) {}
        }
        stateMachine.configure(null, -1);
    }

    void shutdown() {
        shutdown = true;
        stop();
        rescanExec.shutdownNow();
        sampleExec.shutdownNow();
    }

    private boolean startReadersSync() {
        synchronized (rescanLock) {
            final int startGen;
            synchronized (lifecycleLock) {
                if (shutdown || !enabled.get() || configuredExternalDisplayId <= 0) {
                    return false;
                }
                startGen = generation;
            }
            List<DaemonMouseEdgePolicy.EvdevMouseSpec> specs = discoverPhysicalMice();
            Set<String> discoveredPaths = new LinkedHashSet<>();
            for (DaemonMouseEdgePolicy.EvdevMouseSpec spec : specs) {
                discoveredPaths.add(spec.path);
            }
            synchronized (lifecycleLock) {
                if (shutdown || !enabled.get() || generation != startGen || configuredExternalDisplayId <= 0) {
                    return false;
                }
                if (!discoveredPaths.isEmpty()
                        && openReaderCount == discoveredPaths.size()
                        && openPaths.equals(discoveredPaths)) {
                    return true;
                }
            }

            List<FileInputStream> oldStreams;
            final int gen;
            synchronized (lifecycleLock) {
                if (shutdown || !enabled.get() || generation != startGen || configuredExternalDisplayId <= 0) {
                    return false;
                }
                oldStreams = new ArrayList<>(openStreams);
                openStreams.clear();
                openPaths.clear();
                openReaderCount = 0;
                if (specs.isEmpty()) {
                    generation++;
                    for (FileInputStream fis : oldStreams) {
                        try { fis.close(); } catch (IOException ignored) {}
                    }
                    return false;
                }
                gen = ++generation;
            }
            for (FileInputStream fis : oldStreams) {
                try { fis.close(); } catch (IOException ignored) {}
            }

            int opened = 0;
            for (DaemonMouseEdgePolicy.EvdevMouseSpec spec : specs) {
                FileInputStream fis;
                try {
                    fis = new FileInputStream(spec.path);
                } catch (IOException e) {
                    System.err.println("OPALDESK_AUTO_EDGE_EVDEV_OPEN_WARN dev=" + spec.path + ": " + e.getMessage());
                    continue;
                }
                synchronized (lifecycleLock) {
                    if (shutdown || !enabled.get() || generation != gen) {
                        try { fis.close(); } catch (IOException ignored) {}
                        return false;
                    }
                    openStreams.add(fis);
                    openPaths.add(spec.path);
                    openReaderCount = openStreams.size();
                }
                opened++;
                final FileInputStream stream = fis;
                Thread t = new Thread(() -> readLoop(gen, spec, stream), "OpalAutoEdge-" + spec.path);
                t.setDaemon(true);
                t.start();
            }
            return opened > 0;
        }
    }

    private void readLoop(int gen, DaemonMouseEdgePolicy.EvdevMouseSpec spec, FileInputStream fis) {
        DaemonMouseEdgePolicy.EvdevMousePacketParser parser = new DaemonMouseEdgePolicy.EvdevMousePacketParser(
                spec.isTouchpad, spec.absDivX, spec.absDivY);
        ThreeFingerSwipeRecognizer gestures = spec.isTouchpad
                ? new ThreeFingerSwipeRecognizer(spec.absDivX, spec.absDivY) : null;
        int gestureWindow = -1;
        int gestureDisplay = -1;
        byte[] buf = new byte[DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64 * 16];
        try {
            while (!shutdown && enabled.get() && generation == gen) {
                int n = fis.read(buf);
                if (n < DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64) {
                    if (n < 0) break;
                    continue;
                }
                int count = n / DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64;
                int batchDx = 0;
                int batchDy = 0;
                int latestButtons = parser.getPressedButtonMask();
                for (int i = 0; i < count; i++) {
                    DaemonMouseEdgePolicy.EvdevFrame frame =
                            parser.feedRaw64(buf, i * DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64);
                    if (frame != null) {
                        batchDx += frame.dx;
                        batchDy += frame.dy;
                        latestButtons = frame.pressedButtonMask;
                    }
                    ExternalMouseRouter.TrackpadGestureListener listener = gestureListener;
                    if (gestures == null || listener == null) continue;
                    boolean wasTracking = gestures.isTracking();
                    long now = SystemClock.uptimeMillis();
                    ThreeFingerSwipeRecognizer.Action action = gestures.feedRaw64(buf,
                            i * DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64, now);
                    try {
                        if (!wasTracking && gestures.isTracking()) {
                            gestureWindow = -1;
                            gestureDisplay = stateMachine.getTrackedSideDisplayId();
                            if (gestureDisplay == configuredExternalDisplayId && latestButtons == 0
                                    && systemSwipesExplicitlyDisabled()) {
                                InputDumpInspector.PointerPosition pos = services.getDirectCursorPosition(gestureDisplay);
                                if (pos != null && Float.isFinite(pos.x) && Float.isFinite(pos.y)) {
                                    gestureWindow = listener.captureTarget(gestureDisplay, pos.x, pos.y);
                                }
                            }
                        }
                        if (action != null && gestureWindow > 0 && enabled.get() && generation == gen
                                && gestureDisplay == configuredExternalDisplayId && latestButtons == 0
                                && gestureDisplay == stateMachine.getTrackedSideDisplayId()
                                && systemSwipesExplicitlyDisabled()) {
                            InputDumpInspector.PointerPosition pos = services.getDirectCursorPosition(gestureDisplay);
                            if (pos != null && Float.isFinite(pos.x) && Float.isFinite(pos.y)
                                    && listener.captureTarget(gestureDisplay, pos.x, pos.y) == gestureWindow) {
                                listener.onGesture(gestureDisplay, gestureWindow, pos.x, pos.y, action, now);
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // 手势识别失败不能中断原有的跨屏鼠标读取器。
                        gestureWindow = -1;
                    }
                    if (!gestures.isTracking()) gestureWindow = -1;
                }
                liveButtonsHeld = (latestButtons != 0);
                if (batchDx != 0 || batchDy != 0) {
                    enqueueCoalescedSample(gen, batchDx, batchDy, SystemClock.uptimeMillis());
                }
            }
        } catch (IOException e) {
            if (!shutdown && enabled.get() && generation == gen) {
                System.err.println("OPALDESK_AUTO_EDGE_EVDEV_IO_WARN dev=" + spec.path + ": " + e.getMessage());
            }
        } finally {
            synchronized (lifecycleLock) {
                if (openStreams.remove(fis)) {
                    openPaths.remove(spec.path);
                }
                openReaderCount = openStreams.size();
            }
            try { fis.close(); } catch (IOException ignored) {}
        }
    }

    private void evaluateSample(int gen, int relDx, int relDy, boolean buttonsHeld, long nowMs) {
        if (shutdown || !enabled.get() || generation != gen || services == null) return;
        if (warper != null && warper.isWarpingOrGraceActive()) return;
        int side = stateMachine.getTrackedSideDisplayId();
        if (side < 0) side = Display.DEFAULT_DISPLAY;

        int[] extent = services.getDisplayLogicalExtent(side);
        if (extent == null || extent[0] <= 0 || extent[1] <= 0) return;
        int logicalW = extent[0];
        int logicalH = extent[1];

        float curX;
        float curY;
        boolean liveConfirmed;

        if (services.hasDirectCursorPositionApi()) {
            // Android 16/17 fast path: exact live logical cursor position directly over Binder (~30us).
            InputDumpInspector.PointerPosition live = services.getDirectCursorPosition(side);
            if (live == null || !Float.isFinite(live.x) || !Float.isFinite(live.y)) {
                return;
            }
            curX = clamp(live.x, 0f, logicalW - 1f);
            curY = clamp(live.y, 0f, logicalH - 1f);
            liveConfirmed = true;
        } else {
            // Android 11-15 fallback: throttled dumpsys input sync, always requiring live confirmation
            // before triggering an edge switch (never blind open-loop center guessing).
            float[] legacy = resolveLegacyDumpCursor(side, relDx, relDy, logicalW, logicalH, nowMs);
            if (legacy == null) return;
            curX = legacy[0];
            curY = legacy[1];
            liveConfirmed = (legacy[2] > 0.5f);
            boolean inTriggerZone = stateMachine.isArmed() && stateMachine.isNearJoinedEdge(
                    side, curX, curY, logicalW, logicalH, DaemonMouseEdgePolicy.DEFAULT_TRIGGER_BAND_PX + 1);
            if (inTriggerZone && !liveConfirmed) {
                InputDumpInspector.Snapshot snap = services.inspectInputPointerState();
                lastLegacyDumpMs = nowMs;
                InputDumpInspector.PointerPosition live = (snap != null) ? snap.getForDisplay(side) : null;
                if (live == null || !Float.isFinite(live.x) || !Float.isFinite(live.y)) {
                    return;
                }
                sawLegacyDumpCoords = true;
                legacyEstDisplayId = side;
                curX = clamp(live.x, 0f, logicalW - 1f);
                curY = clamp(live.y, 0f, logicalH - 1f);
                legacyEstX = curX;
                legacyEstY = curY;
                liveConfirmed = true;
            }
            if (!sawLegacyDumpCoords) return;
        }

        int extId = configuredExternalDisplayId;
        int otherDisplayId = (side == Display.DEFAULT_DISPLAY) ? extId : Display.DEFAULT_DISPLAY;
        int[] targetExtent = (otherDisplayId >= 0) ? services.getDisplayLogicalExtent(otherDisplayId) : null;
        int targetW = (targetExtent != null && targetExtent[0] > 0) ? targetExtent[0] : 0;
        int targetH = (targetExtent != null && targetExtent[1] > 0) ? targetExtent[1] : 0;

        DaemonMouseEdgePolicy.SwitchDecision decision = stateMachine.onSample(
                side,
                curX,
                curY,
                relDx,
                relDy,
                logicalW,
                logicalH,
                targetW,
                targetH,
                buttonsHeld,
                nowMs);
        if (decision != null && switchCallback != null) {
            legacyEstDisplayId = decision.toDisplayId;
            legacyEstX = decision.targetX;
            legacyEstY = decision.targetY;
            switchCallback.onDaemonEdgeSwitch(decision);
        }
    }

    private float[] resolveLegacyDumpCursor(
            int side, int relDx, int relDy, int logicalW, int logicalH, long nowMs) {
        boolean hasEst = (legacyEstDisplayId == side) && Float.isFinite(legacyEstX) && Float.isFinite(legacyEstY);
        boolean needReseed = !hasEst || (nowMs - lastMotionMs) > LEGACY_IDLE_RESEED_MS;
        lastMotionMs = nowMs;
        if (hasEst) {
            legacyEstX = clamp(legacyEstX + relDx, 0f, logicalW - 1f);
            legacyEstY = clamp(legacyEstY + relDy, 0f, logicalH - 1f);
        }
        boolean nearEdge = hasEst && stateMachine.isNearJoinedEdge(
                side, legacyEstX, legacyEstY, logicalW, logicalH, LEGACY_EDGE_PREFETCH_PX);
        long sinceDumpMs = nowMs - lastLegacyDumpMs;
        boolean dumpDue = needReseed
                || (nearEdge && sinceDumpMs >= LEGACY_NEAR_EDGE_INTERVAL_MS)
                || sinceDumpMs >= LEGACY_DUMP_INTERVAL_MS;
        boolean confirmedLive = false;
        if (dumpDue) {
            InputDumpInspector.Snapshot snap = services.inspectInputPointerState();
            lastLegacyDumpMs = nowMs;
            InputDumpInspector.PointerPosition live = (snap != null) ? snap.getForDisplay(side) : null;
            if (live != null && Float.isFinite(live.x) && Float.isFinite(live.y)) {
                sawLegacyDumpCoords = true;
                confirmedLive = true;
                legacyEstDisplayId = side;
                legacyEstX = clamp(live.x, 0f, logicalW - 1f);
                legacyEstY = clamp(live.y, 0f, logicalH - 1f);
            }
        }
        if (!Float.isFinite(legacyEstX) || !Float.isFinite(legacyEstY)) return null;
        return new float[]{legacyEstX, legacyEstY, confirmedLive ? 1f : 0f};
    }

    private void enqueueCoalescedSample(int gen, int dx, int dy, long nowMs) {
        boolean shouldSchedule;
        synchronized (pendingLock) {
            if (gen != pendingGen) {
                pendingDx = dx;
                pendingDy = dy;
                pendingGen = gen;
            } else {
                pendingDx += dx;
                pendingDy += dy;
            }
            pendingUptimeMs = nowMs;
            if (!evalScheduled) {
                evalScheduled = true;
                shouldSchedule = true;
            } else {
                shouldSchedule = false;
            }
        }
        if (shouldSchedule) {
            try {
                sampleExec.execute(this::drainAndEvaluatePendingSample);
            } catch (RuntimeException ignored) {
                synchronized (pendingLock) {
                    evalScheduled = false;
                }
            }
        }
    }

    private void drainAndEvaluatePendingSample() {
        int dx;
        int dy;
        long nowMs;
        int gen;
        synchronized (pendingLock) {
            dx = pendingDx;
            dy = pendingDy;
            nowMs = pendingUptimeMs;
            gen = pendingGen;
            pendingDx = 0;
            pendingDy = 0;
            evalScheduled = false;
        }
        if (dx != 0 || dy != 0) {
            evaluateSample(gen, dx, dy, liveButtonsHeld, nowMs);
        }
    }

    private void clearPendingDeltas() {
        synchronized (pendingLock) {
            pendingDx = 0;
            pendingDy = 0;
        }
    }

    private static List<DaemonMouseEdgePolicy.EvdevMouseSpec> discoverPhysicalMice() {
        String dump = ShellCommand.runOutput("getevent", "-p");
        return DaemonMouseEdgePolicy.parsePhysicalMouseDevicesFromDump(dump, DaemonMouseEdgeMonitor::probeSysfs);
    }

    private static DaemonMouseEdgePolicy.SysfsInfo probeSysfs(String devPath) {
        if (devPath == null || !devPath.startsWith("/dev/input/")) {
            return DaemonMouseEdgePolicy.SysfsInfo.EMPTY;
        }
        String eventName = devPath.substring("/dev/input/".length()).trim();
        if (eventName.isEmpty() || eventName.contains("/") || eventName.contains("..")) {
            return DaemonMouseEdgePolicy.SysfsInfo.EMPTY;
        }
        File deviceDir = new File(new File(SYSFS_INPUT_ROOT, eventName), "device");
        String bus = readFirstLineQuietly(new File(new File(deviceDir, "id"), "bustype"));
        String phys = readFirstLineQuietly(new File(deviceDir, "phys"));
        String canon = "";
        if (deviceDir.exists()) {
            try { canon = deviceDir.getCanonicalPath(); } catch (IOException ignored) {}
        }
        return new DaemonMouseEdgePolicy.SysfsInfo(bus, phys, canon);
    }

    private static String readFirstLineQuietly(File f) {
        if (f == null || !f.isFile()) return "";
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            return (line != null) ? line.trim() : "";
        } catch (IOException ignored) {
            return "";
        }
    }

    private static float clamp(float v, float lo, float hi) {
        if (!Float.isFinite(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
