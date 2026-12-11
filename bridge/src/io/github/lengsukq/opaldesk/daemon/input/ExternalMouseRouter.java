package io.github.lengsukq.opaldesk.daemon.input;

import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Handler;

import io.github.lengsukq.opaldesk.daemon.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;
import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.util.AtomicFiles;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Daemon-level physical mouse & keyboard display router ({@code uid=2000},
 * {@code ASSOCIATE_INPUT_DEVICE_TO_DISPLAY}). Delegates low-level InputDevice discovery and
 * AOSP UniqueId/Port association binding to {@link ExternalMouseEventSynthesizer}.
 */
public final class ExternalMouseRouter {
    /** Callback notified whenever a physical Bluetooth/USB alphabetic keyboard connects or disconnects. */
    public interface PhysicalKeyboardListener {
        void onPhysicalKeyboardPresenceChanged(boolean connected);
    }

    /** Settings diagnostics only; a successful native call is not proof of a verified target. */
    String describeBinding(String descriptor, Integer actual) {
        if (descriptor == null) return "system";
        synchronized (lock) {
            ExternalMouseEventSynthesizer.BoundMouse bound = boundByKey.get(descriptor);
            if (bound == null) return "system";
            String method = bound.bindKind == 1 ? "descriptor" : "port";
            String verified = actual == null ? "unverified" :
                    (actual == bound.targetDisplayId ? "verified" : "mismatch");
            return method + " / target " + bound.targetDisplayId + " / " + verified;
        }
    }

    interface DelayScheduler {
        void postDelayed(Runnable task, long delayMs);
        void removeCallbacks(Runnable task);
    }

    private static final class HandlerDelayScheduler implements DelayScheduler {
        private final Handler handler;

        HandlerDelayScheduler(Handler handler) {
            this.handler = handler;
        }

        @Override
        public void postDelayed(Runnable task, long delayMs) {
            handler.postDelayed(task, delayMs);
        }

        @Override
        public void removeCallbacks(Runnable task) {
            handler.removeCallbacks(task);
        }
    }

    static final long PHYSICAL_KBD_DISCONNECT_DEBOUNCE_MS = 3_000L;

    private final AndroidServices services;
    private final DaemonConfig config;
    private final Handler mainHandler;
    private final ExternalMouseEventSynthesizer synthesizer;
    private final DelayScheduler delayScheduler;
    private final Object lock = new Object();
    private final Map<String, ExternalMouseEventSynthesizer.BoundMouse> boundByKey = new HashMap<>();
    private final AtomicLong routingEpoch = new AtomicLong(0L);

    private volatile int activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
    private volatile int activeExternalDisplayId = -1;
    private volatile String activeDisplayUniqueId = null;
    private volatile int activeDisplayPort = -1;
    private volatile int observedExternalDisplayId = -1;
    private volatile String observedExternalDisplayUniqueId = null;
    private volatile boolean comboKeyboardBoundToOuter = false;
    private volatile boolean remoteDesktopActive = false;
    private int imePolicyOverriddenDisplayId = -1;
    private int imePolicyOriginalValue = -1;
    private volatile boolean physicalKeyboardConnected = false;
    private volatile boolean externalTouchscreenConnected = false;
    private Runnable pendingKbdDisconnectRunnable = null;
    private volatile PhysicalKeyboardListener physicalKeyboardListener;
    private volatile Runnable externalImeContextListener;
    private volatile Runnable externalDisplayAddedListener;
    private volatile Runnable comboKeyboardStateListener;
    private volatile boolean localDesktopPinned = false;
    private boolean absoluteCompatibility;
    private boolean absolutePenExternal = true;
    private boolean absoluteTouchExternal;
    private volatile java.util.function.BooleanSupplier nativeRoutingActive = () -> true;
    private volatile Runnable peripheralRoutingListener;
    private volatile Runnable autoEdgeRouteChangeListener;
    private volatile boolean listenersRegistered = false;
    private volatile int temporaryMouseTargetMode = -1;
    private Runnable pendingMouseTargetRestore;
    private long mouseTargetGeneration;

    private PlatformListeners platformListeners;
    private final SystemCursorWarper cursorWarper;
    private final DaemonMouseEdgeMonitor autoEdgeMonitor;

    public ExternalMouseRouter(AndroidServices services, DaemonConfig config, Handler mainHandler) {
        this(services, config, mainHandler, new ExternalMouseEventSynthesizer(services));
    }

    ExternalMouseRouter(
            AndroidServices services,
            DaemonConfig config,
            Handler mainHandler,
            ExternalMouseEventSynthesizer synthesizer) {
        this(
                services,
                config,
                mainHandler,
                synthesizer,
                (mainHandler != null) ? new HandlerDelayScheduler(mainHandler) : null);
    }

    ExternalMouseRouter(
            AndroidServices services,
            DaemonConfig config,
            Handler mainHandler,
            ExternalMouseEventSynthesizer synthesizer,
            DelayScheduler delayScheduler) {
        this.services = services;
        this.config = config;
        this.activeTargetMode = (config != null) ? config.getMouseTargetMode() : BridgeProtocol.MOUSE_TARGET_LOCAL;
        this.mainHandler = mainHandler;
        this.synthesizer = synthesizer;
        this.delayScheduler = delayScheduler;
        this.cursorWarper = (services != null && services.inputManager != null)
                ? new SystemCursorWarper(services)
                : null;
        this.autoEdgeMonitor = (services != null && services.inputManager != null)
                ? new DaemonMouseEdgeMonitor(services, this.cursorWarper, this::handleDaemonAutoEdgeSwitch)
                : null;
    }

    public interface TrackpadGestureListener {
        int captureTarget(int displayId, float x, float y);
        void onGesture(int displayId, int windowId, float x, float y,
                       ThreeFingerSwipeRecognizer.Action action, long uptimeMs);
    }

    public void setTrackpadGestureListener(TrackpadGestureListener listener) {
        if (autoEdgeMonitor != null) autoEdgeMonitor.setTrackpadGestureListener(listener);
    }

    public void setPhysicalKeyboardListener(PhysicalKeyboardListener listener) { this.physicalKeyboardListener = listener; }
    public void setExternalImeContextListener(Runnable listener) { this.externalImeContextListener = listener; }
    public void setExternalDisplayAddedListener(Runnable listener) { this.externalDisplayAddedListener = listener; }
    public void setNativeRoutingActiveSupplier(java.util.function.BooleanSupplier supplier) {
        nativeRoutingActive = supplier;
    }
    public void setPeripheralRoutingListener(Runnable listener) { peripheralRoutingListener = listener; }
    public void setAutoEdgeRouteChangeListener(Runnable listener) { autoEdgeRouteChangeListener = listener; }
    public boolean isNativeRoutingSuspended() {
        return localDesktopPinned || remoteDesktopActive
                || temporaryMouseTargetMode == BridgeProtocol.MOUSE_TARGET_LOCAL;
    }
    public void setComboKeyboardStateListener(Runnable listener) { this.comboKeyboardStateListener = listener; }

    public boolean hasPhysicalKeyboard() { return physicalKeyboardConnected; }
    public boolean hasExternalTouchscreen() { return externalTouchscreenConnected; }

    public boolean hasPhysicalExternalDisplay() {
        int extId = observedExternalDisplayId;
        String extUid = observedExternalDisplayUniqueId;
        return extId > 0 && (extUid == null || !extUid.startsWith("virtual:"));
    }

    public boolean hasComboKeyboardBoundToOuterDisplay() { return comboKeyboardBoundToOuter; }

    public void start() {
        if (listenersRegistered || services == null) return;
        listenersRegistered = true;
        synchronized (lock) {
            if (activeExternalDisplayId <= 0 && !localDesktopPinned) {
                synthesizer.sweepClearConnectedDeviceAssociations();
            }
            recoverExternalDisplayImePolicyFromPreviousCrashLocked();
        }
        refreshPhysicalKeyboardState(false);
        platformListeners = new PlatformListeners(this, services, mainHandler);
        platformListeners.register();
    }

    /**
     * Restores any physical external display {@code DisplayImePolicy} override persisted by a
     * previously crashed daemon and deletes the stale backup file.
     */
    public boolean recoverExternalDisplayImePolicyFromPreviousCrash() {
        synchronized (lock) {
            return recoverExternalDisplayImePolicyFromPreviousCrashLocked();
        }
    }

    private synchronized void onExternalDisplayRemoved(int displayId) {
        if (displayId > 0 && (displayId == activeExternalDisplayId || displayId == observedExternalDisplayId)) {
            cancelTemporaryMouseTarget();
            System.out.println("OPALDESK_MOUSE_EXT_DISPLAY_REMOVED id=" + displayId + " -> returning mouse to Display 0");
            if (autoEdgeMonitor != null) autoEdgeMonitor.stop();
            if (cursorWarper != null) cursorWarper.releaseAndClose();
            boolean prevPhysicalExt = hasPhysicalExternalDisplay();
            synchronized (lock) {
                routingEpoch.incrementAndGet();
                if (displayId == activeExternalDisplayId) {
                    activeExternalDisplayId = -1;
                    activeDisplayUniqueId = null;
                    activeDisplayPort = -1;
                    activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
                }
                if (displayId == observedExternalDisplayId) {
                    observedExternalDisplayId = -1;
                    observedExternalDisplayUniqueId = null;
                }
                if (displayId == imePolicyOverriddenDisplayId) {
                    imePolicyOverriddenDisplayId = -1;
                    imePolicyOriginalValue = -1;
                    deleteExtImePolicyBackupQuietlyLocked();
                }
            }
            resyncBindings();
            if (prevPhysicalExt != hasPhysicalExternalDisplay()) notifyExternalImeContextChanged();
            if (services != null && !localDesktopPinned && !remoteDesktopActive
                    && !hasPhysicalExternalDisplay()) services.restoreDefaultDisplayTopFocus();
        }
    }

    private void onExternalDisplayAdded(int displayId) {
        if (displayId <= 0) return;
        String uid = synthesizer.getDisplayUniqueId(displayId);
        if (uid != null && uid.startsWith("virtual:")) return;
        scheduleExternalDisplaySystemDensitySync(displayId);
        Runnable listener = this.externalDisplayAddedListener;
        if (listener != null) listener.run();
    }

    private void scheduleExternalDisplaySystemDensitySync(int displayId) {
        if (displayId <= 0 || services == null) return;
        Thread t = new Thread(() -> {
            if (!listenersRegistered) return;
            services.ensureExternalDisplaySystemDensity160(displayId);
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
            if (listenersRegistered) {
                services.ensureExternalDisplaySystemDensity160(displayId);
            }
        }, "OpalExtDensity160");
        t.setDaemon(true);
        t.start();
    }

    void onExternalDisplayChanged(int displayId) {
        if (displayId <= 0) return;
        if ((displayId == activeExternalDisplayId || displayId == observedExternalDisplayId)
                && !synthesizer.isDisplayLiveAndValid(displayId)) {
            onExternalDisplayRemoved(displayId);
        }
    }

    private void onExternalDisplayConnectedDisabled(int displayId) {
        if (displayId <= 0 || services == null) return;
        System.out.println("OPALDESK_EXT_DISPLAY_CONNECTED_EVENT id=" + displayId + " -> scheduling enable check");
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
            if (listenersRegistered) {
                services.enableDisabledConnectedExternalDisplays();
            }
        }, "OpalEnableExtDisplay");
        t.setDaemon(true);
        t.start();
    }

    private static final long INPUT_TOPOLOGY_DEBOUNCE_MS = 150L;
    private final Runnable debouncedTopologyResync = this::runDebouncedTopologyResync;

    private void runDebouncedTopologyResync() {
        if (!listenersRegistered) return;
        refreshPhysicalKeyboardState(true);
        resyncBindings();
        if (autoEdgeMonitor != null) autoEdgeMonitor.onInputTopologyChanged();
    }

    private void onInputTopologyChanged() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(debouncedTopologyResync);
            mainHandler.postDelayed(debouncedTopologyResync, INPUT_TOPOLOGY_DEBOUNCE_MS);
        } else {
            refreshPhysicalKeyboardState(true);
            resyncBindings();
        }
    }

    public synchronized void shutdown() {
        cancelTemporaryMouseTarget();
        routingEpoch.incrementAndGet();
        if (mainHandler != null) {
            mainHandler.removeCallbacks(debouncedTopologyResync);
        }
        Runnable pendingDisconnect;
        synchronized (lock) {
            pendingDisconnect = clearPendingKbdDisconnectLocked();
        }
        if (pendingDisconnect != null && delayScheduler != null) {
            delayScheduler.removeCallbacks(pendingDisconnect);
        }
        localDesktopPinned = false;
        remoteDesktopActive = false;
        if (autoEdgeMonitor != null) autoEdgeMonitor.shutdown();
        if (cursorWarper != null) cursorWarper.shutdown();
        unbindAllInternal(true, true);
        if (services != null && !remoteDesktopActive) {
            services.restoreDefaultDisplayTopFocus();
        }
        if (!listenersRegistered || services == null) return;
        listenersRegistered = false;
        if (platformListeners != null) {
            platformListeners.unregister();
            platformListeners = null;
        }
    }

    private static final class PlatformListeners {
        private final ExternalMouseRouter owner;
        private final AndroidServices services;
        private final Handler mainHandler;
        private InputManager.InputDeviceListener inputListener;
        private DisplayManager.DisplayListener displayListener;
        private DisplayManager.DisplayListener connectionDisplayListener;

        PlatformListeners(ExternalMouseRouter owner, AndroidServices services, Handler mainHandler) {
            this.owner = owner;
            this.services = services;
            this.mainHandler = mainHandler;
        }

        void register() {
            if (services.inputManager != null) {
                inputListener = new InputManager.InputDeviceListener() {
                    @Override public void onInputDeviceAdded(int deviceId) {
                        if (!isInternalOpalVirtualDevice(deviceId)) owner.onInputTopologyChanged();
                    }
                    @Override public void onInputDeviceRemoved(int deviceId) {
                        owner.onInputTopologyChanged();
                    }
                    @Override public void onInputDeviceChanged(int deviceId) {
                        if (!isInternalOpalVirtualDevice(deviceId)) owner.onInputTopologyChanged();
                    }
                };
                try {
                    services.inputManager.registerInputDeviceListener(inputListener, mainHandler);
                } catch (RuntimeException e) {
                    System.err.println("OPALDESK_MOUSE_LISTENER_WARN: " + e.getMessage());
                }
            }
            if (services.displayManager != null) {
                displayListener = new DisplayManager.DisplayListener() {
                    @Override public void onDisplayAdded(int displayId) { owner.onExternalDisplayAdded(displayId); }
                    @Override public void onDisplayChanged(int displayId) { owner.onExternalDisplayChanged(displayId); }
                    @Override public void onDisplayRemoved(int displayId) { owner.onExternalDisplayRemoved(displayId); }
                };
                try {
                    services.displayManager.registerDisplayListener(displayListener, mainHandler);
                } catch (RuntimeException e) {
                    System.err.println("OPALDESK_MOUSE_DISP_LISTENER_WARN: " + e.getMessage());
                }
                registerConnectionChangedListenerReflectively();
            }
        }

        private boolean isInternalOpalVirtualDevice(int deviceId) {
            if (services.inputManager == null || deviceId < 0) return false;
            try {
                android.view.InputDevice dev = services.inputManager.getInputDevice(deviceId);
                if (dev == null) return false;
                String name = dev.getName();
                return name != null && name.startsWith("OpalDesk Virtual");
            } catch (RuntimeException ignored) {
                return false;
            }
        }

        private void registerConnectionChangedListenerReflectively() {
            try {
                java.lang.reflect.Field flagField =
                        DisplayManager.class.getField("EVENT_FLAG_DISPLAY_CONNECTION_CHANGED");
                long connFlag = flagField.getLong(null);
                if (connFlag == 0L) return;
                java.lang.reflect.Method regMethod = null;
                boolean executorFirst = false;
                try {
                    regMethod = DisplayManager.class.getMethod(
                            "registerDisplayListener",
                            DisplayManager.DisplayListener.class,
                            Handler.class,
                            long.class);
                } catch (NoSuchMethodException ignored) {
                    try {
                        regMethod = DisplayManager.class.getMethod(
                                "registerDisplayListener",
                                java.util.concurrent.Executor.class,
                                long.class,
                                DisplayManager.DisplayListener.class);
                        executorFirst = true;
                    } catch (NoSuchMethodException ignored2) {
                        return;
                    }
                }
                DisplayManager.DisplayListener proxy = (DisplayManager.DisplayListener)
                        java.lang.reflect.Proxy.newProxyInstance(
                                DisplayManager.DisplayListener.class.getClassLoader(),
                                new Class<?>[]{DisplayManager.DisplayListener.class},
                                (p, method, args) -> {
                                    String name = method.getName();
                                    if ("onDisplayConnected".equals(name)
                                            && args != null && args.length >= 1 && args[0] instanceof Integer) {
                                        int dispId = (Integer) args[0];
                                        owner.onExternalDisplayConnectedDisabled(dispId);
                                    }
                                    return null;
                                });
                if (executorFirst) {
                    java.util.concurrent.Executor exec = r -> {
                        if (mainHandler != null) mainHandler.post(r);
                        else r.run();
                    };
                    regMethod.invoke(services.displayManager, exec, connFlag, proxy);
                } else {
                    regMethod.invoke(services.displayManager, proxy, mainHandler, connFlag);
                }
                connectionDisplayListener = proxy;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }

        void unregister() {
            if (services.inputManager != null && inputListener != null) {
                try { services.inputManager.unregisterInputDeviceListener(inputListener); } catch (RuntimeException ignored) {}
            }
            if (services.displayManager != null && displayListener != null) {
                try { services.displayManager.unregisterDisplayListener(displayListener); } catch (RuntimeException ignored) {}
            }
            if (services.displayManager != null && connectionDisplayListener != null) {
                try { services.displayManager.unregisterDisplayListener(connectionDisplayListener); } catch (RuntimeException ignored) {}
                connectionDisplayListener = null;
            }
        }
    }

    public int setMouseTarget(int targetMode, int externalDisplayId) {
        return setMouseTarget(targetMode, externalDisplayId, true);
    }

    public int getEffectiveMouseTargetMode() {
        return activeTargetMode;
    }

    public int setMouseTarget(int targetMode, int externalDisplayId, boolean persist) {
        return setMouseTarget(targetMode, externalDisplayId, persist, false,
                BridgeProtocol.MOUSE_ENTRY_EDGE_NONE, 0f, 0f, 0, 0);
    }

    public int setMouseTarget(int targetMode, int externalDisplayId, boolean hasEntryPos,
            int entryEdge, float entryX, float entryY, int targetWidthPx, int targetHeightPx) {
        return setMouseTarget(targetMode, externalDisplayId, true, hasEntryPos,
                entryEdge, entryX, entryY, targetWidthPx, targetHeightPx);
    }

    public synchronized int setMouseTarget(int targetMode, int externalDisplayId, boolean persist,
            boolean hasEntryPos, int entryEdge, float entryX, float entryY, int targetWidthPx, int targetHeightPx) {
        if (targetMode == BridgeProtocol.MOUSE_TARGET_PIN_LOCAL_DISPLAY0) {
            localDesktopPinned = true;
            refreshPhysicalKeyboardState(true);
            return resyncBindings(false);
        }
        if (targetMode == BridgeProtocol.MOUSE_TARGET_UNPIN_LOCAL_DISPLAY0) {
            localDesktopPinned = false;
            int bound = resyncBindings(false);
            if (services != null && !hasPhysicalExternalDisplay()
                    && MouseRoutingPolicy.shouldRestoreDefaultDisplayFocusOnLocalExit(
                    false, getBoundDisplayId(), remoteDesktopActive)) {
                services.restoreDefaultDisplayTopFocus();
            }
            return bound;
        }
        if (targetMode == BridgeProtocol.MOUSE_TARGET_RELEASE_EXTERNAL) {
            releaseToLocal();
            return 0;
        }

        final boolean isAutoCrossing = hasEntryPos;
        final long startEpoch;
        if (isAutoCrossing) {
            if (remoteDesktopActive || temporaryMouseTargetMode >= 0) return getBoundMouseCount();
            startEpoch = routingEpoch.get();
        } else {
            startEpoch = routingEpoch.incrementAndGet();
            if (cursorWarper != null) cursorWarper.cancelPending();
            cancelTemporaryMouseTarget();
            if (persist) {
                config.setMouseTargetMode(targetMode);
            } else {
                temporaryMouseTargetMode = targetMode;
                if (delayScheduler != null) {
                    long generation = mouseTargetGeneration;
                    pendingMouseTargetRestore = () -> {
                        synchronized (ExternalMouseRouter.this) {
                            if (temporaryMouseTargetMode < 0 || generation != mouseTargetGeneration) return;
                            setMouseTarget(config.getMouseTargetMode(), externalDisplayId, true);
                        }
                    };
                    delayScheduler.postDelayed(pendingMouseTargetRestore, 120_000L);
                }
            }
        }
        String uniqueId = (externalDisplayId > 0) ? synthesizer.getDisplayUniqueId(externalDisplayId) : null;
        int physPort = (externalDisplayId > 0) ? synthesizer.getDisplayPhysicalPort(externalDisplayId) : -1;
        boolean prevPhysicalExt = hasPhysicalExternalDisplay();

        synchronized (lock) {
            if (!isAutoCrossing) {
                if (externalDisplayId > 0) {
                    observedExternalDisplayId = externalDisplayId;
                    observedExternalDisplayUniqueId = uniqueId;
                } else {
                    observedExternalDisplayId = -1;
                    observedExternalDisplayUniqueId = null;
                }
            } else if (externalDisplayId > 0 && observedExternalDisplayId <= 0) {
                observedExternalDisplayId = externalDisplayId;
                observedExternalDisplayUniqueId = uniqueId;
            }
        }
        refreshPhysicalKeyboardState(true);

        if (targetMode != BridgeProtocol.MOUSE_TARGET_EXTERNAL || externalDisplayId <= 0) {
            String localUid = synthesizer.getDisplayUniqueId(android.view.Display.DEFAULT_DISPLAY);
            int localPort = synthesizer.getDisplayPhysicalPort(android.view.Display.DEFAULT_DISPLAY);
            int[] localDim = isAutoCrossing
                    ? resolveWarpTargetExtent(android.view.Display.DEFAULT_DISPLAY, targetWidthPx, targetHeightPx)
                    : null;
            SystemCursorWarper.WarpResult warp = (isAutoCrossing && localDim != null && cursorWarper != null)
                    ? cursorWarper.prePositionBeforeRebindSync(
                            android.view.Display.DEFAULT_DISPLAY,
                            localUid, localPort, entryEdge,
                            entryX, entryY, localDim[0], localDim[1])
                    : null;
            synchronized (lock) {
                if (isAutoCrossing && (routingEpoch.get() != startEpoch || remoteDesktopActive)) {
                    return getBoundMouseCount();
                }
                activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
                activeExternalDisplayId = -1;
                activeDisplayUniqueId = null;
                activeDisplayPort = -1;
                syncExternalDisplayImePolicyLocked();
            }
            int bound = resyncBindings(true);
            if (!isAutoCrossing && !localDesktopPinned && externalDisplayId <= 0) {
                synthesizer.sweepClearConnectedDeviceAssociations();
            }
            if (prevPhysicalExt != hasPhysicalExternalDisplay()) notifyExternalImeContextChanged();
            if (services != null && !localDesktopPinned) services.restoreDefaultDisplayTopFocus();
            if (isAutoCrossing && localDim != null) {
                if (autoEdgeMonitor != null) {
                    if (warp != null && warp.converged) {
                        autoEdgeMonitor.onWarpSettled(
                                android.view.Display.DEFAULT_DISPLAY, warp.finalX, warp.finalY, localDim[0], localDim[1]);
                    } else {
                        autoEdgeMonitor.onExternalSideChanged(android.view.Display.DEFAULT_DISPLAY);
                    }
                }
                if (cursorWarper != null) {
                    cursorWarper.rearmOppositeAsync(uniqueId, physPort);
                }
            } else if (autoEdgeMonitor != null) {
                autoEdgeMonitor.onExternalSideChanged(android.view.Display.DEFAULT_DISPLAY);
            }
            return bound;
        }
        if ((uniqueId == null || uniqueId.isEmpty()) && physPort < 0) {
            System.err.println("OPALDESK_MOUSE_ROUTE_SKIP no uniqueId/port for displayId=" + externalDisplayId);
            synchronized (lock) {
                if (isAutoCrossing && routingEpoch.get() != startEpoch) {
                    return getBoundMouseCount();
                }
                activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
                activeExternalDisplayId = -1;
                activeDisplayUniqueId = null;
                activeDisplayPort = -1;
                syncExternalDisplayImePolicyLocked();
            }
            int bound = resyncBindings(true);
            if (prevPhysicalExt != hasPhysicalExternalDisplay()) notifyExternalImeContextChanged();
            return bound;
        }
        String localUid = synthesizer.getDisplayUniqueId(android.view.Display.DEFAULT_DISPLAY);
        int localPort = synthesizer.getDisplayPhysicalPort(android.view.Display.DEFAULT_DISPLAY);
        int[] extDim = isAutoCrossing
                ? resolveWarpTargetExtent(externalDisplayId, targetWidthPx, targetHeightPx)
                : null;
        SystemCursorWarper.WarpResult warp = (isAutoCrossing && extDim != null && cursorWarper != null)
                ? cursorWarper.prePositionBeforeRebindSync(
                        externalDisplayId, uniqueId, physPort, entryEdge,
                        entryX, entryY, extDim[0], extDim[1])
                : null;
        synchronized (lock) {
            if (isAutoCrossing
                    && (routingEpoch.get() != startEpoch
                            || remoteDesktopActive
                            || !synthesizer.isDisplayLiveAndValid(externalDisplayId))) {
                return getBoundMouseCount();
            }
            activeTargetMode = BridgeProtocol.MOUSE_TARGET_EXTERNAL;
            activeExternalDisplayId = externalDisplayId;
            activeDisplayUniqueId = uniqueId;
            activeDisplayPort = physPort;
            syncExternalDisplayImePolicyLocked();
        }
        int bound = resyncBindings(true);
        if (prevPhysicalExt != hasPhysicalExternalDisplay()) notifyExternalImeContextChanged();
        if (isAutoCrossing && extDim != null) {
            if (bound <= 0) {
                // Physical mouse failed to bind to the external display: keep state machine honest on Display 0.
                synchronized (lock) {
                    if (routingEpoch.get() == startEpoch) {
                        activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
                        activeExternalDisplayId = -1;
                        activeDisplayUniqueId = null;
                        activeDisplayPort = -1;
                        syncExternalDisplayImePolicyLocked();
                    }
                }
                resyncBindings(true);
                if (autoEdgeMonitor != null) {
                    autoEdgeMonitor.onExternalSideChanged(android.view.Display.DEFAULT_DISPLAY);
                }
                return 0;
            }
            if (autoEdgeMonitor != null) {
                if (warp != null && warp.converged) {
                    autoEdgeMonitor.onWarpSettled(externalDisplayId, warp.finalX, warp.finalY, extDim[0], extDim[1]);
                } else {
                    autoEdgeMonitor.onExternalSideChanged(externalDisplayId);
                }
            }
            if (cursorWarper != null) {
                cursorWarper.rearmOppositeAsync(localUid, localPort);
            }
        } else if (autoEdgeMonitor != null) {
            autoEdgeMonitor.onExternalSideChanged(bound > 0 ? externalDisplayId : android.view.Display.DEFAULT_DISPLAY);
        }
        return bound;
    }

    /**
     * Configures daemon-side global physical mouse edge monitoring (active even on Display 0's
     * Home Screen / Launcher). Returns {@code true} when daemon evdev monitoring is active.
     */
    public boolean configureAutoEdge(
            boolean enabled,
            int externalDisplayId,
            List<DaemonMouseEdgePolicy.ArrangedDisplayRect> layout,
            boolean hasSeed,
            int seedDisplayId,
            float seedX,
            float seedY) {
        if (autoEdgeMonitor == null) return false;
        if (!enabled || remoteDesktopActive || externalDisplayId <= 0 || layout == null || layout.size() < 2) {
            autoEdgeMonitor.stop();
            if (cursorWarper != null) cursorWarper.releaseAndClose();
            if (activeExternalDisplayId > 0 && !synthesizer.isDisplayLiveAndValid(activeExternalDisplayId)) {
                releaseToLocal();
            }
            return false;
        }
        int currentSide = (activeExternalDisplayId > 0)
                ? activeExternalDisplayId
                : android.view.Display.DEFAULT_DISPLAY;
        if (cursorWarper != null) {
            // Pre-warm UhidWarpMouse on the OPPOSITE (next-target) display so its
            // MousePointerController stays alive and ready for instant <0.5ms pre-warp!
            int oppositeSide = (currentSide == android.view.Display.DEFAULT_DISPLAY)
                    ? externalDisplayId
                    : android.view.Display.DEFAULT_DISPLAY;
            String oppUid = synthesizer.getDisplayUniqueId(oppositeSide);
            int oppPort = synthesizer.getDisplayPhysicalPort(oppositeSide);
            cursorWarper.prewarmAsync(oppUid, oppPort);
        }
        return autoEdgeMonitor.configure(
                true, externalDisplayId, layout, currentSide, hasSeed, seedDisplayId, seedX, seedY);
    }

    private void handleDaemonAutoEdgeSwitch(DaemonMouseEdgePolicy.SwitchDecision decision) {
        if (decision == null || remoteDesktopActive || temporaryMouseTargetMode >= 0) return;
        boolean toExternal = decision.toDisplayId > android.view.Display.DEFAULT_DISPLAY;
        int mode = toExternal ? BridgeProtocol.MOUSE_TARGET_EXTERNAL : BridgeProtocol.MOUSE_TARGET_LOCAL;
        int extDisplayId = toExternal ? decision.toDisplayId : decision.fromDisplayId;
        if (extDisplayId <= android.view.Display.DEFAULT_DISPLAY) return;
        Runnable listener = autoEdgeRouteChangeListener;
        if (getEffectiveMouseTargetMode() != mode && listener != null) listener.run();
        setMouseTarget(
                mode,
                extDisplayId,
                true,
                decision.targetEntryEdge,
                decision.targetX,
                decision.targetY,
                decision.targetLogicalWidth,
                decision.targetLogicalHeight);
    }

    private int[] resolveWarpTargetExtent(int targetDisplayId, int targetWidthPx, int targetHeightPx) {
        int effW = targetWidthPx;
        int effH = targetHeightPx;
        if ((effW <= 0 || effH <= 0) && services != null) {
            int[] extent = services.getDisplayLogicalExtent(targetDisplayId);
            if (extent != null && extent[0] > 0 && extent[1] > 0) {
                effW = extent[0];
                effH = extent[1];
            }
        }
        return (effW > 0 && effH > 0) ? new int[]{effW, effH} : null;
    }

    private void cancelTemporaryMouseTarget() {
        mouseTargetGeneration++;
        temporaryMouseTargetMode = -1;
        if (pendingMouseTargetRestore != null && delayScheduler != null) {
            delayScheduler.removeCallbacks(pendingMouseTargetRestore);
        }
        pendingMouseTargetRestore = null;
    }

    public synchronized void releaseToLocal() {
        cancelTemporaryMouseTarget();
        routingEpoch.incrementAndGet();
        if (autoEdgeMonitor != null) autoEdgeMonitor.stop();
        if (cursorWarper != null) cursorWarper.releaseAndClose();
        boolean prevPhysicalExt = hasPhysicalExternalDisplay();
        localDesktopPinned = false;
        synchronized (lock) {
            activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
            activeExternalDisplayId = -1;
            activeDisplayUniqueId = null;
            activeDisplayPort = -1;
            observedExternalDisplayId = -1;
            observedExternalDisplayUniqueId = null;
            restoreExternalDisplayImePolicyLocked();
        }
        resyncBindings();
        synthesizer.sweepClearConnectedDeviceAssociations();
        if (prevPhysicalExt != hasPhysicalExternalDisplay()) notifyExternalImeContextChanged();
        if (services != null && !remoteDesktopActive) services.restoreDefaultDisplayTopFocus();
    }

    public void setRemoteDesktopActive(boolean active) {
        boolean changed;
        synchronized (lock) {
            changed = (remoteDesktopActive != active);
            remoteDesktopActive = active;
            if (active) routingEpoch.incrementAndGet();
        }
        if (active) {
            if (autoEdgeMonitor != null) autoEdgeMonitor.stop();
            if (cursorWarper != null) cursorWarper.releaseAndClose();
        }
        if (changed) resyncBindings();
    }

    public boolean isLocalDesktopPinned() { return localDesktopPinned; }

    public int getObservedExternalDisplayId() { return observedExternalDisplayId; }

    public int getBoundMouseCount() {
        synchronized (lock) {
            int extCount = 0;
            for (ExternalMouseEventSynthesizer.BoundMouse bm : boundByKey.values()) {
                if (bm.isMouse && bm.targetDisplayId > 0) extCount++;
            }
            return extCount;
        }
    }

    public int getBoundDisplayId() {
        synchronized (lock) {
            for (ExternalMouseEventSynthesizer.BoundMouse bm : boundByKey.values()) {
                if (bm.isMouse && bm.targetDisplayId > 0) return bm.targetDisplayId;
            }
            return -1;
        }
    }

    public boolean isHostMouseDisplayAnchored() {
        synchronized (lock) {
            if (localDesktopPinned || activeExternalDisplayId > 0) return true;
            for (ExternalMouseEventSynthesizer.BoundMouse bm : boundByKey.values()) {
                if (bm.isMouse && bm.targetDisplayId >= 0) return true;
            }
            return false;
        }
    }

    public int getConnectedMouseCount() { return synthesizer.getConnectedMouseCount(); }

    public boolean applyHardwarePointerSpeed(float sensitivity) {
        if (services == null) return false;
        return services.setHardwarePointerSpeed(mapSensitivityToAndroidPointerSpeed(sensitivity));
    }

    public static boolean shouldRouteDevice(String name, int sources, boolean isVirtual, boolean isExternal) {
        return MouseRoutingPolicy.shouldRouteDevice(name, sources, isVirtual, isExternal);
    }

    public static boolean shouldRouteDevice(
            String name, int sources, int keyboardType, boolean isVirtual, boolean isExternal) {
        return MouseRoutingPolicy.shouldRouteDevice(name, sources, keyboardType, isVirtual, isExternal);
    }

    public static int mapSensitivityToAndroidPointerSpeed(float sensitivity) {
        return MouseRoutingPolicy.mapSensitivityToAndroidPointerSpeed(sensitivity);
    }

    private int resyncBindings() {
        return resyncBindings(false);
    }

    /** Retain the existing mouse router as the sole owner of mouse-capable composites. */
    public void setAbsolutePeripheralRouting(boolean compatibility, boolean penExternal, boolean touchExternal) {
        synchronized (lock) {
            if (absoluteCompatibility == compatibility && absolutePenExternal == penExternal
                    && absoluteTouchExternal == touchExternal) return;
            absoluteCompatibility = compatibility;
            absolutePenExternal = penExternal;
            absoluteTouchExternal = touchExternal;
        }
        resyncBindings();
    }

    private int resyncBindings(boolean forceRebind) {
        if (!synthesizer.isReady()) return 0;
        int boundMouseCount;
        boolean prevComboOuter, nextComboOuter;
        boolean rescuedStaleDisplay = false;
        synchronized (lock) {
            prevComboOuter = comboKeyboardBoundToOuter;
            int outerDisplayId = -1;
            String outerUniqueId = null;
            int outerPort = -1;

            boolean routeExternal = MouseRoutingPolicy.shouldRoutePhysicalPeripheralsToDisplay(
                    activeTargetMode, activeExternalDisplayId, activeDisplayUniqueId, activeDisplayPort);
            if (routeExternal && !synthesizer.isDisplayLiveAndValid(activeExternalDisplayId)) {
                int staleId = activeExternalDisplayId;
                System.out.println("OPALDESK_MOUSE_RESCUE_STALE_DISPLAY id=" + staleId
                        + " -> releasing physical mouse back to Display 0");
                activeTargetMode = BridgeProtocol.MOUSE_TARGET_LOCAL;
                activeExternalDisplayId = -1;
                activeDisplayUniqueId = null;
                activeDisplayPort = -1;
                if (observedExternalDisplayId == staleId
                        || (observedExternalDisplayId > 0 && !synthesizer.isDisplayLiveAndValid(observedExternalDisplayId))) {
                    observedExternalDisplayId = -1;
                    observedExternalDisplayUniqueId = null;
                }
                unbindLocked();
                synthesizer.sweepClearConnectedDeviceAssociations();
                routeExternal = false;
                rescuedStaleDisplay = true;
            }
            boolean pinDisplay0 = !routeExternal && MouseRoutingPolicy.shouldPinPhysicalMiceToDisplay0(
                    localDesktopPinned, remoteDesktopActive, observedExternalDisplayId > 0, activeTargetMode);
            if (routeExternal) {
                outerDisplayId = activeExternalDisplayId;
                outerUniqueId = activeDisplayUniqueId;
                outerPort = activeDisplayPort;
            } else if (pinDisplay0) {
                String d0Uid = synthesizer.getDisplayUniqueId(android.view.Display.DEFAULT_DISPLAY);
                int d0Port = synthesizer.getDisplayPhysicalPort(android.view.Display.DEFAULT_DISPLAY);
                if ((d0Uid != null && !d0Uid.isEmpty()) || d0Port >= 0) {
                    outerDisplayId = android.view.Display.DEFAULT_DISPLAY;
                    outerUniqueId = d0Uid;
                    outerPort = d0Port;
                }
            }

            boolean nativeActive = absoluteCompatibility && nativeRoutingActive.getAsBoolean();
            int absolutePhysical = nativeActive && !isNativeRoutingSuspended()
                    && hasPhysicalExternalDisplay() ? observedExternalDisplayId : -1;
            if (outerDisplayId < 0 && absolutePhysical <= 0) {
                unbindLocked();
                nextComboOuter = comboKeyboardBoundToOuter;
                boundMouseCount = 0;
            } else {
                ExternalMouseEventSynthesizer.CandidateScanResult scan;
                try {
                    scan = synthesizer.scanCandidateDevices();
                } catch (RuntimeException e) {
                    return getBoundMouseCount();
                }
                Set<String> stillPresentKeys = new HashSet<>();
                boolean sawComboKbdOnOuter = false;
                for (Map.Entry<String, ExternalMouseEventSynthesizer.CandidateDevice> entry : scan.candidatesByKey.entrySet()) {
                    String key = entry.getKey();
                    ExternalMouseEventSynthesizer.CandidateDevice cand = entry.getValue();
                    if (!MouseRoutingPolicy.shouldAssociateDeviceToOuterDisplay(cand.isMouse, cand.isWindowKbd)) {
                        continue;
                    }

                    int targetId = NativePeripheralCapabilities.compositeTarget(nativeActive,
                            cand.absolutePen, cand.absoluteTouch,
                            cand.keyboardType == MouseRoutingPolicy.KEYBOARD_TYPE_ALPHABETIC,
                            absolutePenExternal, absoluteTouchExternal, absolutePhysical, outerDisplayId);
                    if (targetId < 0) continue;
                    String targetUid = targetId == outerDisplayId ? outerUniqueId : synthesizer.getDisplayUniqueId(targetId);
                    int targetPort = targetId == outerDisplayId ? outerPort : synthesizer.getDisplayPhysicalPort(targetId);
                    if ((targetUid == null || targetUid.isEmpty()) && targetPort < 0) continue;
                    stillPresentKeys.add(key);
                    ExternalMouseEventSynthesizer.BoundMouse existing = boundByKey.get(key);
                    boolean sameTarget = existing != null
                            && existing.isMouse == cand.isMouse
                            && existing.targetDisplayId == targetId
                            && ((targetUid == null && existing.displayUniqueId == null)
                                    || (targetUid != null && targetUid.equals(existing.displayUniqueId)));
                    if (sameTarget && !forceRebind) {
                        if (cand.isMouse && cand.keyboardType == MouseRoutingPolicy.KEYBOARD_TYPE_ALPHABETIC) {
                            sawComboKbdOnOuter = true;
                        }
                        continue;
                    }
                    if (existing != null) {
                        synthesizer.unbindSingle(existing);
                        boundByKey.remove(key);
                    }
                    int kind = synthesizer.bindSingle(cand.descriptor, cand.location, targetUid, targetPort);
                    if (kind > 0) {
                        if (cand.isMouse && cand.keyboardType == MouseRoutingPolicy.KEYBOARD_TYPE_ALPHABETIC) {
                            sawComboKbdOnOuter = true;
                        }
                        boundByKey.put(key, new ExternalMouseEventSynthesizer.BoundMouse(
                                cand.descriptor, cand.location, kind, targetId,
                                targetUid, cand.isMouse));
                        System.out.println("OPALDESK_MOUSE_ROUTED name=" + cand.name
                                + " displayId=" + targetId + " uniqueId=" + targetUid
                                + " kind=" + kind + " src=0x" + Integer.toHexString(cand.sources)
                                + " kbdType=" + cand.keyboardType + " dedMouse=" + scan.hasDedicatedMouse);
                    }
                }

                ArrayList<String> staleKeys = new ArrayList<>();
                for (String k : boundByKey.keySet()) {
                    if (!stillPresentKeys.contains(k)) staleKeys.add(k);
                }
                for (String stale : staleKeys) {
                    ExternalMouseEventSynthesizer.BoundMouse bm = boundByKey.remove(stale);
                    if (bm != null) synthesizer.unbindSingle(bm);
                }

                comboKeyboardBoundToOuter = sawComboKbdOnOuter;
                nextComboOuter = sawComboKbdOnOuter;
                boundMouseCount = getBoundMouseCount();
            }
        }
        if (rescuedStaleDisplay) {
            if (autoEdgeMonitor != null) autoEdgeMonitor.stop();
            if (cursorWarper != null) cursorWarper.releaseAndClose();
        }
        if (prevComboOuter != nextComboOuter) {
            Runnable listener = this.comboKeyboardStateListener;
            if (listener != null) {
                try { listener.run(); } catch (RuntimeException ignored) {}
            }
        }
        Runnable peripheralListener = peripheralRoutingListener;
        if (peripheralListener != null) peripheralListener.run();
        return boundMouseCount;
    }

    void refreshPhysicalKeyboardState(boolean notifyListener) {
        int mask = synthesizer.detectHardwareInputFlags();
        boolean kbdDetected = (mask & 1) != 0;
        boolean touchDetected = (mask & 2) != 0;
        boolean kbdChanged = false;
        boolean touchChanged;
        Runnable taskToSchedule = null;
        Runnable taskToCancel = null;
        synchronized (lock) {
            touchChanged = (touchDetected != externalTouchscreenConnected);
            externalTouchscreenConnected = touchDetected;
            if (kbdDetected) {
                taskToCancel = clearPendingKbdDisconnectLocked();
                if (!physicalKeyboardConnected) {
                    physicalKeyboardConnected = true;
                    kbdChanged = true;
                }
            } else if (physicalKeyboardConnected) {
                if (delayScheduler != null && notifyListener) {
                    if (pendingKbdDisconnectRunnable == null) {
                        final Runnable disconnectTask = new Runnable() {
                            @Override
                            public void run() {
                                commitDebouncedKbdDisconnect(this);
                            }
                        };
                        pendingKbdDisconnectRunnable = disconnectTask;
                        taskToSchedule = disconnectTask;
                    }
                } else {
                    taskToCancel = clearPendingKbdDisconnectLocked();
                    physicalKeyboardConnected = false;
                    kbdChanged = true;
                }
            }
            syncExternalDisplayImePolicyLocked();
        }
        if (taskToCancel != null && delayScheduler != null) {
            delayScheduler.removeCallbacks(taskToCancel);
        }
        if (taskToSchedule != null) {
            delayScheduler.postDelayed(taskToSchedule, PHYSICAL_KBD_DISCONNECT_DEBOUNCE_MS);
        }
        if (kbdChanged) {
            emitPhysicalKeyboardStateChanged(kbdDetected, notifyListener);
        }
        if (touchChanged) {
            System.out.println("OPALDESK_EXTERNAL_TOUCH_STATE connected=" + touchDetected);
            if (notifyListener) notifyExternalImeContextChanged();
        }
    }

    private Runnable clearPendingKbdDisconnectLocked() {
        Runnable pending = pendingKbdDisconnectRunnable;
        pendingKbdDisconnectRunnable = null;
        return pending;
    }

    private void commitDebouncedKbdDisconnect(Runnable task) {
        int mask = synthesizer.detectHardwareInputFlags();
        boolean kbdDetected = (mask & 1) != 0;
        boolean touchDetected = (mask & 2) != 0;
        boolean kbdChanged = false;
        boolean touchChanged;
        synchronized (lock) {
            if (pendingKbdDisconnectRunnable != task) {
                return;
            }
            pendingKbdDisconnectRunnable = null;
            touchChanged = (touchDetected != externalTouchscreenConnected);
            externalTouchscreenConnected = touchDetected;
            if (kbdDetected) {
                syncExternalDisplayImePolicyLocked();
            } else if (physicalKeyboardConnected) {
                physicalKeyboardConnected = false;
                kbdChanged = true;
                syncExternalDisplayImePolicyLocked();
            }
        }
        if (kbdChanged) {
            emitPhysicalKeyboardStateChanged(false, true);
        }
        if (touchChanged) {
            System.out.println("OPALDESK_EXTERNAL_TOUCH_STATE connected=" + touchDetected);
            notifyExternalImeContextChanged();
        }
    }

    private void emitPhysicalKeyboardStateChanged(boolean connected, boolean notifyListener) {
        System.out.println("OPALDESK_PHYSICAL_KBD_STATE connected=" + connected);
        if (notifyListener) {
            PhysicalKeyboardListener listener = physicalKeyboardListener;
            if (listener != null) {
                try { listener.onPhysicalKeyboardPresenceChanged(connected); } catch (RuntimeException ignored) {}
            }
        }
    }

    private void notifyExternalImeContextChanged() {
        Runnable listener = externalImeContextListener;
        if (listener != null) {
            try { listener.run(); } catch (RuntimeException ignored) {}
        }
    }

    public void resyncExternalDisplayImePolicy() {
        synchronized (lock) {
            syncExternalDisplayImePolicyLocked();
        }
        resyncBindings();
    }

    private void syncExternalDisplayImePolicyLocked() {
        int extId = observedExternalDisplayId;
        String extUid = observedExternalDisplayUniqueId;
        boolean isPhysicalExternal = extId > 0 && (extUid == null || !extUid.startsWith("virtual:"));
        int dexImeMode = (config != null) ? config.getDexImeDisplayMode() : BridgeProtocol.DEX_IME_DISPLAY_AUTO;
        boolean wantLocal = MouseRoutingPolicy.shouldForcePhysicalExternalDisplayLocalIme(
                isPhysicalExternal, physicalKeyboardConnected, externalTouchscreenConnected, dexImeMode);
        int desiredTarget = wantLocal ? extId : -1;
        if (desiredTarget == imePolicyOverriddenDisplayId) return;
        restoreExternalDisplayImePolicyLocked();
        if (desiredTarget > 0) {
            int prior = synthesizer.getDisplayImePolicy(desiredTarget);
            if (prior == BridgeProtocol.DISPLAY_IME_POLICY_LOCAL) return;
            int restoreValue = (prior >= 0) ? prior : BridgeProtocol.DISPLAY_IME_POLICY_FALLBACK_DISPLAY;
            writeExtImePolicyBackupLocked(desiredTarget, restoreValue);
            if (synthesizer.setDisplayImePolicy(desiredTarget, BridgeProtocol.DISPLAY_IME_POLICY_LOCAL)) {
                imePolicyOverriddenDisplayId = desiredTarget;
                imePolicyOriginalValue = restoreValue;
                System.out.println("OPALDESK_EXT_DISPLAY_IME_POLICY displayId=" + desiredTarget
                        + " policy=LOCAL mode=" + dexImeMode
                        + " extTouch=" + externalTouchscreenConnected
                        + " prior=" + imePolicyOriginalValue);
            } else {
                deleteExtImePolicyBackupQuietlyLocked();
            }
        }
    }

    private void restoreExternalDisplayImePolicyLocked() {
        int dispId = imePolicyOverriddenDisplayId;
        int orig = imePolicyOriginalValue;
        imePolicyOverriddenDisplayId = -1;
        imePolicyOriginalValue = -1;
        if (dispId > 0 && orig >= 0) {
            boolean ok = synthesizer.setDisplayImePolicy(dispId, orig);
            System.out.println("OPALDESK_EXT_DISPLAY_IME_POLICY_RESTORED displayId=" + dispId
                    + " policy=" + orig + " ok=" + ok);
        }
        deleteExtImePolicyBackupQuietlyLocked();
    }

    private boolean recoverExternalDisplayImePolicyFromPreviousCrashLocked() {
        File file = getExtImePolicyBackupFile();
        if (file == null || !file.isFile()) return false;
        int savedDisplayId = -1;
        int savedPolicy = -1;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String ln;
            while ((ln = br.readLine()) != null) {
                int eq = ln.indexOf('=');
                if (eq <= 0) continue;
                String k = ln.substring(0, eq).trim();
                String v = ln.substring(eq + 1).trim();
                try {
                    if ("displayId".equals(k)) savedDisplayId = Integer.parseInt(v);
                    else if ("originalPolicy".equals(k)) savedPolicy = Integer.parseInt(v);
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException e) {
            System.err.println("OPALDESK_EXT_IME_POLICY_BACKUP_LOAD_WARN: " + e.getMessage());
        }
        deleteExtImePolicyBackupQuietlyLocked();
        if (savedDisplayId <= 0 || savedPolicy < 0) return false;
        boolean ok = synthesizer.setDisplayImePolicy(savedDisplayId, savedPolicy);
        System.out.println("OPALDESK_EXT_DISPLAY_IME_POLICY_RECOVERED displayId=" + savedDisplayId
                + " policy=" + savedPolicy + " ok=" + ok);
        return true;
    }

    private File getExtImePolicyBackupFile() {
        return (config != null) ? config.getExtImePolicyBackupFile() : null;
    }

    private void writeExtImePolicyBackupLocked(int displayId, int originalPolicy) {
        File file = getExtImePolicyBackupFile();
        if (file == null || displayId <= 0 || originalPolicy < 0) return;
        String content = "displayId=" + displayId + "\noriginalPolicy=" + originalPolicy + "\n";
        try {
            AtomicFiles.writeAtomicUtf8(file, content, AtomicFiles.MODE_OWNER_RW);
        } catch (IOException e) {
            System.err.println("OPALDESK_EXT_IME_POLICY_BACKUP_SAVE_WARN: " + e.getMessage());
        }
    }

    private void deleteExtImePolicyBackupQuietlyLocked() {
        File file = getExtImePolicyBackupFile();
        if (file != null && file.exists() && !file.delete()) {
            System.err.println("OPALDESK_EXT_IME_POLICY_BACKUP_DELETE_WARN path=" + file.getAbsolutePath());
        }
    }

    private void unbindAllInternal(boolean clearDisplay, boolean sweepSystemDevices) {
        synchronized (lock) {
            unbindLocked();
            if (sweepSystemDevices) synthesizer.sweepClearConnectedDeviceAssociations();
            if (clearDisplay) {
                activeExternalDisplayId = -1;
                activeDisplayUniqueId = null;
                activeDisplayPort = -1;
                observedExternalDisplayId = -1;
                observedExternalDisplayUniqueId = null;
                restoreExternalDisplayImePolicyLocked();
            }
        }
    }

    private void unbindLocked() {
        comboKeyboardBoundToOuter = false;
        if (boundByKey.isEmpty()) return;
        for (ExternalMouseEventSynthesizer.BoundMouse bm : boundByKey.values()) {
            synthesizer.unbindSingle(bm);
        }
        boundByKey.clear();
        System.out.println("OPALDESK_MOUSE_RETURNED_LOCAL");
    }
}
