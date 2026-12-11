package io.github.lengsukq.opaldesk.daemon.input;

import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;

import io.github.lengsukq.opaldesk.daemon.compositor.WindowSession;
import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.util.AtomicFiles;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static io.github.lengsukq.opaldesk.daemon.input.BetaPeripheralBinding.Observation;
import static io.github.lengsukq.opaldesk.daemon.input.BetaPeripheralBinding.Phase;

/** Native association only. No event capture or synthetic keyboard/gamepad injection. */
public final class BetaPeripheralRouter {
    private static final long RESYNC_MS = 150L;
    private static final long RECONNECT_MS = 600L;
    private static final int MAX_BIND_ATTEMPTS = 2;
    private static final int MAX_RELEASE_ATTEMPTS = 3;

    private static final class Worker {
        final HandlerThread thread = new HandlerThread("OpalBetaPeripheral");
        final Handler handler;
        final AtomicBoolean scheduled = new AtomicBoolean();
        Worker() {
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        void stop() {
            handler.removeCallbacksAndMessages(null);
            thread.quitSafely();
        }
    }

    private static final class Failure {
        final String uid;
        final int attempts;
        final long retryAt;
        long absentSince = -1L;
        Failure(String uid, int attempts, long now) {
            this.uid = uid;
            this.attempts = attempts;
            this.retryAt = now + BetaPeripheralBinding.RETRY_MS;
        }
    }

    private static final class Devices {
        final Map<String, InputDevice> all = new HashMap<>();
        final Set<String> conflicts = new HashSet<>();
        InputDevice get(String descriptor) {
            return conflicts.contains(descriptor) ? null : all.get(descriptor);
        }
    }

    private final AndroidServices services;
    private final ExternalMouseEventSynthesizer association;
    private final File journal;
    private final Supplier<WindowSession> focusedWindow;
    private final IntSupplier outerDisplay;
    private volatile java.util.function.BooleanSupplier nativeRoutingSuspended = () -> false;
    private final Map<String, BetaPeripheralBinding> bindings = new HashMap<>();
    private final Map<String, Failure> failures = new HashMap<>();
    private final Map<String, Integer> releaseAttempts = new HashMap<>();
    private final Set<String> blockedRelease = new HashSet<>();
    private volatile boolean enabled;
    private volatile boolean sessionActive;
    private volatile boolean penExternal = true;
    private volatile boolean touchExternal = true;
    private volatile Worker worker;
    private volatile String runtimeStatus = "0,0,0,0,0";
    private boolean inputListening;
    private boolean displayListening;
    private boolean journalBlocked;
    private long lastGeneration = -1L;
    private String lastDiagnostic = "";

    private final InputManager.InputDeviceListener inputListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { requestRefresh(); }
        @Override public void onInputDeviceRemoved(int id) { requestRefresh(); }
        @Override public void onInputDeviceChanged(int id) { requestRefresh(); }
    };
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { requestRefresh(); }
        @Override public void onDisplayRemoved(int id) { requestRefresh(); }
        @Override public void onDisplayChanged(int id) { requestRefresh(); }
    };

    public BetaPeripheralRouter(AndroidServices services, File journal,
            Supplier<WindowSession> focusedWindow, IntSupplier outerDisplay) {
        this.services = services;
        this.journal = journal;
        this.focusedWindow = focusedWindow;
        this.outerDisplay = outerDisplay;
        this.association = new ExternalMouseEventSynthesizer(services);
    }

    public synchronized void recover() {
        if (journal == null || !journal.isFile() || !bindings.isEmpty()) return;
        Map<String, BetaPeripheralBinding> recovered = new HashMap<>();
        try {
            if (journal.length() > 256 * 1024L) throw new IOException("journal too large");
            for (String line : Files.readAllLines(journal.toPath(), StandardCharsets.UTF_8)) {
                BetaPeripheralBinding item = BetaPeripheralBinding.parse(line, SystemClock.uptimeMillis());
                if (item == null || recovered.put(item.descriptor, item) != null)
                    throw new IOException("unverified ownership record");
            }
            if (recovered.isEmpty()) throw new IOException("empty ownership journal");
            bindings.putAll(recovered);
            journalBlocked = false;
            beginReleaseAll();
            ensureWorker();
            refresh();
        } catch (IOException | RuntimeException e) {
            journalBlocked = true;
            System.err.println("OPALDESK_BETA_PERIPHERAL_RECOVERY_BLOCKED " + e);
        }
        publishStatus();
    }

    /** Only the independent, ordered Beta IPC can change this state. */
    public synchronized boolean applySnapshot(long generation, boolean requested, boolean active,
            boolean penTarget, boolean touchTarget) {
        if (!BetaPeripheralPolicy.acceptsSnapshot(lastGeneration, generation)) return false;
        lastGeneration = generation;
        sessionActive = active;
        if (penExternal != penTarget || touchExternal != touchTarget) {
            failures.clear();
        }
        penExternal = penTarget;
        touchExternal = touchTarget;
        if (!requested) {
            enabled = false;
            lastDiagnostic = "";
            failures.clear();
            beginReleaseAll();
            retryCleanup();
            return !journalBlocked;
        }
        if (!enabled) {
            if (journal != null && journal.isFile() && bindings.isEmpty()) recover();
            if (!bindings.isEmpty()) retryCleanup();
            if (journalBlocked || !bindings.isEmpty() || !association.isReady()
                    || journal == null || !hasVerificationApi() || !association.supportsDescriptorAssociation()) {
                System.out.println("OPALDESK_BETA_PERIPHERAL_UNAVAILABLE journalBlocked=" + journalBlocked
                        + " pending=" + bindings.size() + " nativeReady=" + association.isReady()
                        + " verification=" + hasVerificationApi() + " descriptorApi=" + association.supportsDescriptorAssociation());
                publishStatus();
                return false;
            }
            enabled = true;
        }
        if (!active) {
            failures.clear();
            beginReleaseAll();
            retryCleanup();
        } else {
            if (!startListening()) {
                enabled = false;
                beginReleaseAll();
                retryCleanup();
                return false;
            }
            requestRefresh();
        }
        publishStatus();
        return true;
    }

    public boolean isEnabled() { return enabled; }
    public void setNativeRoutingSuspendedSupplier(java.util.function.BooleanSupplier supplier) {
        nativeRoutingSuspended = supplier;
    }
    public boolean isNativeCompatibilityActive() { return enabled && sessionActive; }
    public boolean isPenExternal() { return penExternal; }
    public boolean isTouchExternal() { return touchExternal; }
    public String status() { return runtimeStatus; }

    /** Read only; called by the settings page, not by the input hot path. */
    public synchronized String diagnostics(ExternalMouseRouter mouseRouter) {
        if (services == null || services.inputManager == null) return "";
        StringBuilder result = new StringBuilder();
        try {
            int count = 0;
            for (int id : services.inputManager.getInputDeviceIds()) {
                InputDevice d = services.inputManager.getInputDevice(id);
                if (d == null || !d.isExternal() || d.isVirtual() || count++ >= 64) continue;
                Integer actual = associatedDisplay(d);
                BetaPeripheralBinding owned = bindings.get(d.getDescriptor());
                String owner = owned == null ? (mouseRouter == null ? "system" :
                        mouseRouter.describeBinding(d.getDescriptor(), actual)) : owned.phase.name();
                if (owned != null && blockedRelease.contains(d.getDescriptor())) owner = "RECOVERY";
                String name = d.getName();
                result.append(name == null ? "Input device" : name.replace('\n', ' ').replace('\r', ' '))
                        .append(" · #").append(id)
                        .append(" · ").append(NativePeripheralCapabilities.describeSources(d.getSources()))
                        .append(" (0x").append(Integer.toHexString(d.getSources())).append(")")
                        .append(" · ").append(actual == null ? "?" : actual)
                        .append(" · ").append(owner)
                        .append(owned != null ? " / descriptor" : "").append('\n');
            }
        } catch (RuntimeException ignored) {}
        return result.toString();
    }

    public synchronized void shutdown() {
        enabled = false;
        sessionActive = false;
        // Reject snapshots queued by a helper that died before the cleanup completed.
        lastGeneration = Math.max(lastGeneration, SystemClock.elapsedRealtimeNanos());
        failures.clear();
        beginReleaseAll();
        // Send native removals before display teardown. Keep the journal until verification.
        retryCleanup();
        publishStatus();
    }

    private void beginReleaseAll() {
        long now = SystemClock.uptimeMillis();
        for (BetaPeripheralBinding binding : bindings.values()) binding.beginRelease(now);
    }

    private void retryCleanup() {
        stopListeners();
        blockedRelease.clear();
        releaseAttempts.clear();
        if (bindings.isEmpty()) {
            stopWorker();
            publishStatus();
            return;
        }
        try {
            ensureWorker();
            refresh();
        } catch (RuntimeException e) {
            blockedRelease.addAll(bindings.keySet());
            stopWorker();
            publishStatus();
        }
    }

    public void requestRefresh() {
        Worker target = worker;
        if (target == null || !target.scheduled.compareAndSet(false, true)) return;
        if (!target.handler.postDelayed(() -> {
            synchronized (this) {
                target.scheduled.set(false);
                if (worker == target) refresh();
            }
        }, RESYNC_MS)) target.scheduled.set(false);
    }

    private void ensureWorker() {
        if (worker == null) worker = new Worker();
    }

    private boolean startListening() {
        if (inputListening && displayListening) return true;
        if (services == null || services.inputManager == null || services.displayManager == null) return false;
        try {
            ensureWorker();
            services.inputManager.registerInputDeviceListener(inputListener, worker.handler);
            inputListening = true;
            services.displayManager.registerDisplayListener(displayListener, worker.handler);
            displayListening = true;
            return true;
        } catch (RuntimeException e) {
            stopListeners();
            System.err.println("OPALDESK_BETA_PERIPHERAL_LISTENER_FAILED " + e);
            return false;
        }
    }

    private void stopListeners() {
        if (inputListening) {
            try { services.inputManager.unregisterInputDeviceListener(inputListener); }
            catch (RuntimeException ignored) {}
            inputListening = false;
        }
        if (displayListening) {
            try { services.displayManager.unregisterDisplayListener(displayListener); }
            catch (RuntimeException ignored) {}
            displayListening = false;
        }
    }

    private void stopWorker() {
        Worker previous = worker;
        worker = null;
        if (previous != null) previous.stop();
    }

    private void refresh() {
        try {
            refreshInternal();
        } catch (RuntimeException e) {
            System.err.println("OPALDESK_BETA_PERIPHERAL_REFRESH_FAILED " + e);
            enabled = false;
            stopListeners();
            beginReleaseAll();
            blockedRelease.addAll(bindings.keySet());
        } finally {
            publishStatus();
            if (!BetaPeripheralPolicy.shouldListen(enabled, sessionActive)
                    && bindings.keySet().stream().allMatch(blockedRelease::contains)) {
                stopListeners();
                stopWorker();
            }
        }
    }

    private Devices scanDevices() {
        Devices result = new Devices();
        for (int id : services.inputManager.getInputDeviceIds()) {
            InputDevice device = services.inputManager.getInputDevice(id);
            if (device == null || !BetaPeripheralPolicy.validDescriptor(device.getDescriptor())) continue;
            String descriptor = device.getDescriptor();
            if (result.all.putIfAbsent(descriptor, device) != null) result.conflicts.add(descriptor);
        }
        return result;
    }

    private Map<String, Integer> desiredTargets(Devices devices) {
        Map<String, Integer> targets = new HashMap<>();
        if (!BetaPeripheralPolicy.shouldListen(enabled, sessionActive) || !inputListening) return targets;
        if (nativeRoutingSuspended.getAsBoolean()) return targets;
        WindowSession window = focusedWindow.get();
        int focusedId = window != null && window.isLive() ? window.displayId : -1;
        String focusUid = association.getDisplayUniqueId(focusedId);
        if (window == null || focusUid == null || !focusUid.equals(window.vdUniqueId)) focusedId = -1;
        int outerId = outerDisplay.getAsInt();
        String outerUid = association.getDisplayUniqueId(outerId);
        if (outerUid == null || outerUid.startsWith("virtual:")) outerId = -1;
        for (Map.Entry<String, InputDevice> entry : devices.all.entrySet()) {
            if (devices.conflicts.contains(entry.getKey())) continue;
            int target = BetaPeripheralPolicy.desiredTarget(kind(entry.getValue()),
                    true, outerId, focusedId, penExternal, touchExternal);
            if (target > 0) targets.put(entry.getKey(), target);
        }
        // Log only changed observations while opted in; no raw coordinates, serials or descriptors.
        StringBuilder diagnostic = new StringBuilder("outer=").append(outerId).append(" focus=").append(focusedId);
        devices.all.values().stream().filter(d -> d.isExternal() && !d.isVirtual())
                .sorted(java.util.Comparator.comparingInt(InputDevice::getId)).forEach(d -> {
                    diagnostic.append(" [id=").append(d.getId()).append(" src=0x")
                            .append(Integer.toHexString(d.getSources())).append(" type=").append(kind(d))
                            .append(" associated=").append(associatedDisplay(d)).append(" desired=")
                            .append(targets.get(d.getDescriptor())).append(" duplicate=")
                            .append(devices.conflicts.contains(d.getDescriptor())).append("]");
                });
        String snapshot = diagnostic.toString();
        if (!snapshot.equals(lastDiagnostic)) {
            lastDiagnostic = snapshot;
            System.out.println("OPALDESK_BETA_PERIPHERAL_SCAN " + snapshot);
        }
        return targets;
    }

    private void refreshInternal() {
        Devices devices = scanDevices();
        long now = SystemClock.uptimeMillis();
        Map<String, Integer> targets = desiredTargets(devices);
        updateFailures(devices, now);
        Set<String> releasedThisScan = new HashSet<>();
        for (BetaPeripheralBinding binding : new ArrayList<>(bindings.values())) {
            String descriptor = binding.descriptor;
            InputDevice device = devices.get(descriptor);
            boolean conflict = devices.conflicts.contains(descriptor);
            Integer target = targets.get(descriptor);
            String uid = target == null ? null : association.getDisplayUniqueId(target);
            Integer actual = associatedDisplay(device);
            Observation observation = binding.observe(actual, actual == null ? null : association.getDisplayUniqueId(actual));
            if (conflict || (device != null && kind(device) == BetaPeripheralPolicy.Kind.NONE)) {
                // A composite or reclassified device may now belong to the original mouse router.
                // Retain the journal, and do not remove an association whose ownership is ambiguous.
                binding.beginRelease(now);
                blockedRelease.add(descriptor);
                releasedThisScan.add(descriptor);
                continue;
            }
            if (blockedRelease.contains(descriptor)
                    && releaseAttempts.getOrDefault(descriptor, 0) < MAX_RELEASE_ATTEMPTS) {
                blockedRelease.remove(descriptor);
            }
            if (observation == Observation.OTHER) {
                // Another display owner: never remove its association.
                forget(binding);
                releasedThisScan.add(descriptor);
                continue;
            }
            if (target == null || !binding.matches(target, uid) || binding.phase == Phase.RELEASING) {
                binding.beginRelease(now);
                advanceRelease(binding, observation, !devices.all.containsKey(descriptor), now);
                releasedThisScan.add(descriptor);
                continue;
            }
            if (observation == Observation.TARGET) {
                if (binding.phase != Phase.BOUND) {
                    binding.phase = Phase.BOUND;
                    failures.remove(descriptor);
                    System.out.println("OPALDESK_BETA_PERIPHERAL_BOUND display=" + binding.displayId);
                }
            } else if (now >= binding.deadline || binding.phase == Phase.BOUND) {
                recordFailure(descriptor, binding.uniqueId, now);
                binding.beginRelease(now);
                advanceRelease(binding, observation, false, now);
                releasedThisScan.add(descriptor);
            } else {
                requestRefresh();
            }
        }

        for (Map.Entry<String, Integer> entry : targets.entrySet()) {
            String descriptor = entry.getKey();
            if (journalBlocked || bindings.containsKey(descriptor) || releasedThisScan.contains(descriptor)) continue;
            int id = entry.getValue();
            String uid = association.getDisplayUniqueId(id);
            if (uid == null || uid.isEmpty()) continue;
            Failure failure = failures.get(descriptor);
            if (failure != null && uid.equals(failure.uid)) {
                if (failure.attempts >= MAX_BIND_ATTEMPTS) continue;
                if (now < failure.retryAt) {
                    requestRefresh();
                    continue;
                }
            }
            Integer actual = associatedDisplay(devices.get(descriptor));
            if (!BetaPeripheralPolicy.canBind(actual)) continue;
            BetaPeripheralBinding binding = new BetaPeripheralBinding(descriptor, id, uid, actual, now);
            bindings.put(descriptor, binding);
            if (!saveJournal()) {
                bindings.remove(descriptor);
                journalBlocked = true;
                continue;
            }
            if (association.bindSingle(descriptor, null, uid, -1) == 1) {
                requestRefresh();
            } else {
                recordFailure(descriptor, uid, now);
                // A failing reflection call might have partially applied the association.
                binding.beginRelease(now);
                requestRefresh();
            }
        }
    }

    private void advanceRelease(BetaPeripheralBinding binding, Observation observation, boolean disconnected, long now) {
        String descriptor = binding.descriptor;
        if (blockedRelease.contains(descriptor)) return;
        if (binding.releaseSettled(observation, disconnected, now)) {
            forget(binding);
            requestRefresh();
            return;
        }
        if (!binding.removalSent || now >= binding.deadline) {
            int attempts = releaseAttempts.getOrDefault(descriptor, 0);
            if (attempts >= MAX_RELEASE_ATTEMPTS) {
                blockedRelease.add(descriptor);
                System.err.println("OPALDESK_BETA_PERIPHERAL_RELEASE_UNVERIFIED; journal retained");
                return;
            }
            releaseAttempts.put(descriptor, attempts + 1);
            binding.deadline = now + BetaPeripheralBinding.VERIFY_MS;
            // When still connected but unreadable, do not issue an unverifiable removal.
            binding.removalSent = (observation != Observation.UNKNOWN || disconnected)
                    && association.unbindDescriptor(descriptor);
        }
        requestRefresh();
    }

    private void updateFailures(Devices devices, long now) {
        failures.entrySet().removeIf(entry -> {
            Failure failure = entry.getValue();
            if (devices.all.containsKey(entry.getKey())) {
                failure.absentSince = -1L;
                return false;
            }
            if (failure.absentSince < 0) failure.absentSince = now;
            if (now - failure.absentSince >= RECONNECT_MS) return true;
            requestRefresh();
            return false;
        });
    }

    private void recordFailure(String descriptor, String uid, long now) {
        Failure old = failures.get(descriptor);
        failures.put(descriptor, new Failure(uid, old != null && uid.equals(old.uid) ? old.attempts + 1 : 1, now));
    }

    private void forget(BetaPeripheralBinding binding) {
        bindings.remove(binding.descriptor);
        releaseAttempts.remove(binding.descriptor);
        blockedRelease.remove(binding.descriptor);
        if (!saveJournal()) journalBlocked = true;
    }

    private static BetaPeripheralPolicy.Kind kind(InputDevice device) {
        return BetaPeripheralPolicy.classify(device.getName(), device.getSources(), device.getKeyboardType(),
                device.isVirtual(), device.isExternal());
    }

    private static boolean hasVerificationApi() {
        try { return InputDevice.class.getMethod("getAssociatedDisplayId") != null; }
        catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    private static Integer associatedDisplay(InputDevice device) {
        if (device == null) return null;
        try {
            Method method = device.getClass().getMethod("getAssociatedDisplayId");
            Object result = method.invoke(device);
            return result instanceof Integer ? (Integer) result : null;
        } catch (ReflectiveOperationException | RuntimeException e) { return null; }
    }

    private boolean saveJournal() {
        try {
            if (bindings.isEmpty()) Files.deleteIfExists(journal.toPath());
            else {
                StringBuilder content = new StringBuilder();
                for (BetaPeripheralBinding binding : bindings.values()) content.append(binding.journalLine()).append('\n');
                AtomicFiles.writeAtomicUtf8(journal, content.toString(), AtomicFiles.MODE_OWNER_RW);
            }
            journalBlocked = false;
            return true;
        } catch (IOException | RuntimeException e) {
            System.err.println("OPALDESK_BETA_PERIPHERAL_JOURNAL_FAILED " + e);
            return false;
        }
    }

    private void publishStatus() {
        int bound = 0, transitioning = 0;
        for (BetaPeripheralBinding binding : bindings.values()) {
            if (blockedRelease.contains(binding.descriptor)) continue;
            if (binding.phase == Phase.BOUND) bound++;
            else transitioning++;
        }
        runtimeStatus = (enabled ? 1 : 0) + "," + bound + "," + transitioning + ","
                + failures.size() + "," + (blockedRelease.size() + (journalBlocked ? 1 : 0));
    }
}
