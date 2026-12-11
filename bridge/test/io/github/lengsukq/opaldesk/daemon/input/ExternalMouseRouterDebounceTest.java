package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.daemon.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ExternalMouseRouterDebounceTest {

    @Test
    public void temporaryMouseTargetRestoresSavedPreferenceAndIgnoresStaleTimeout() throws Exception {
        File tmpDir = Files.createTempDirectory("opal_input_rescue_test").toFile();
        DaemonConfig cfg = new DaemonConfig(new File(tmpDir, "v2.conf"));
        List<Runnable> tasks = new ArrayList<>();
        ExternalMouseRouter.DelayScheduler scheduler = new ExternalMouseRouter.DelayScheduler() {
            @Override public void postDelayed(Runnable task, long delayMs) { tasks.add(task); }
            @Override public void removeCallbacks(Runnable task) { tasks.remove(task); }
        };
        ExternalMouseEventSynthesizer synth = new ExternalMouseEventSynthesizer(null) {
            @Override boolean isReady() { return true; }
            @Override String getDisplayUniqueId(int displayId) { return "local:" + displayId; }
            @Override int getDisplayPhysicalPort(int displayId) { return displayId; }
            @Override int detectHardwareInputFlags() { return 0; }
            @Override CandidateScanResult scanCandidateDevices() {
                return new CandidateScanResult(new LinkedHashMap<>(), false);
            }
            @Override int getDisplayImePolicy(int displayId) { return BridgeProtocol.DISPLAY_IME_POLICY_FALLBACK_DISPLAY; }
            @Override boolean setDisplayImePolicy(int displayId, int policy) { return true; }
        };
        ExternalMouseRouter router = new ExternalMouseRouter(null, cfg, null, synth, scheduler);
        router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_EXTERNAL, 5);
        router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_LOCAL, 5, false);
        assertEquals(BridgeProtocol.MOUSE_TARGET_EXTERNAL, cfg.getMouseTargetMode());
        assertEquals(BridgeProtocol.MOUSE_TARGET_LOCAL, router.getEffectiveMouseTargetMode());
        Runnable stale = tasks.get(0);
        router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_LOCAL, 5, false);
        stale.run();
        assertEquals(BridgeProtocol.MOUSE_TARGET_LOCAL, router.getEffectiveMouseTargetMode());
        tasks.get(0).run();
        assertEquals(BridgeProtocol.MOUSE_TARGET_EXTERNAL, router.getEffectiveMouseTargetMode());
        assertEquals(BridgeProtocol.MOUSE_TARGET_EXTERNAL, cfg.getMouseTargetMode());
    }

    @Test
    public void debouncedPhysicalKeyboardDisconnectSuppressesTransientBlipAndHonorsSustainedDisconnect() throws Exception {
        File tmpDir = Files.createTempDirectory("opal_kbd_debounce_test").toFile();
        DaemonConfig cfg = new DaemonConfig(new File(tmpDir, "v2.conf"));
        AtomicInteger hwFlags = new AtomicInteger(1);
        List<String> policyCalls = new ArrayList<>();
        List<Boolean> kbdEvents = new ArrayList<>();
        List<Runnable> scheduledTasks = new ArrayList<>();
        List<Long> scheduledDelays = new ArrayList<>();

        ExternalMouseRouter.DelayScheduler fakeScheduler = new ExternalMouseRouter.DelayScheduler() {
            @Override
            public void postDelayed(Runnable task, long delayMs) {
                scheduledTasks.add(task);
                scheduledDelays.add(delayMs);
            }

            @Override
            public void removeCallbacks(Runnable task) {
                scheduledTasks.remove(task);
            }
        };

        ExternalMouseEventSynthesizer fakeSynth = new ExternalMouseEventSynthesizer(null) {
            @Override boolean isReady() { return true; }
            @Override String getDisplayUniqueId(int displayId) { return displayId == 5 ? "local:hdmi-5" : null; }
            @Override int getDisplayPhysicalPort(int displayId) { return displayId == 5 ? 1 : -1; }
            @Override int detectHardwareInputFlags() { return hwFlags.get(); }
            @Override CandidateScanResult scanCandidateDevices() {
                return new CandidateScanResult(new LinkedHashMap<>(), false);
            }
            @Override int getDisplayImePolicy(int displayId) { return BridgeProtocol.DISPLAY_IME_POLICY_FALLBACK_DISPLAY; }
            @Override boolean setDisplayImePolicy(int displayId, int policy) {
                policyCalls.add(displayId + ":" + policy);
                return true;
            }
        };

        ExternalMouseRouter router = new ExternalMouseRouter(null, cfg, null, fakeSynth, fakeScheduler);
        router.setPhysicalKeyboardListener(kbdEvents::add);
        router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_EXTERNAL, 5);

        assertTrue(router.hasPhysicalKeyboard());
        assertEquals(Collections.singletonList(true), kbdEvents);
        assertEquals(Collections.singletonList("5:" + BridgeProtocol.DISPLAY_IME_POLICY_LOCAL), policyCalls);

        // Brief disconnect (< 3s): schedules debounced task without flipping state or DisplayImePolicy
        hwFlags.set(0);
        router.refreshPhysicalKeyboardState(true);
        assertEquals(1, scheduledTasks.size());
        assertEquals(Long.valueOf(ExternalMouseRouter.PHYSICAL_KBD_DISCONNECT_DEBOUNCE_MS), scheduledDelays.get(0));
        assertTrue(router.hasPhysicalKeyboard());
        assertEquals(Collections.singletonList(true), kbdEvents);
        assertEquals(Collections.singletonList("5:" + BridgeProtocol.DISPLAY_IME_POLICY_LOCAL), policyCalls);

        // Reconnect before 3s elapses: cancels pending disconnect and avoids any IME flip churn
        Runnable staleTask = scheduledTasks.get(0);
        hwFlags.set(1);
        router.refreshPhysicalKeyboardState(true);
        assertTrue(scheduledTasks.isEmpty());
        staleTask.run();
        assertTrue(router.hasPhysicalKeyboard());
        assertEquals(Collections.singletonList(true), kbdEvents);
        assertEquals(1, policyCalls.size());

        // Sustained disconnect: state stays true until debounce fires, then flips once and restores policy
        hwFlags.set(0);
        router.refreshPhysicalKeyboardState(true);
        assertEquals(1, scheduledTasks.size());
        assertTrue(router.hasPhysicalKeyboard());

        scheduledTasks.get(0).run();
        assertFalse(router.hasPhysicalKeyboard());
        assertEquals(Arrays.asList(true, false), kbdEvents);
        assertEquals(Collections.singletonList("5:" + BridgeProtocol.DISPLAY_IME_POLICY_LOCAL), policyCalls);
    }

    @Test
    public void staleExternalDisplayRescuesPhysicalMouseAndSweepsAssociations() throws Exception {
        File tmpDir = Files.createTempDirectory("opal_mouse_rescue_test").toFile();
        DaemonConfig cfg = new DaemonConfig(new File(tmpDir, "v2.conf"));
        java.util.concurrent.atomic.AtomicBoolean displayLive = new java.util.concurrent.atomic.AtomicBoolean(true);
        AtomicInteger unbindCalls = new AtomicInteger(0);
        AtomicInteger sweepCalls = new AtomicInteger(0);

        ExternalMouseEventSynthesizer fakeSynth = new ExternalMouseEventSynthesizer(null) {
            @Override boolean isReady() { return true; }
            @Override boolean isDisplayLiveAndValid(int displayId) {
                return displayId != 5 || displayLive.get();
            }
            @Override String getDisplayUniqueId(int displayId) {
                return displayId == 5 ? "local:hdmi-5" : (displayId == 0 ? "local:panel-0" : null);
            }
            @Override int getDisplayPhysicalPort(int displayId) { return displayId == 5 ? 1 : 0; }
            @Override int detectHardwareInputFlags() { return 0; }
            @Override CandidateScanResult scanCandidateDevices() {
                LinkedHashMap<String, CandidateDevice> map = new LinkedHashMap<>();
                map.put("mouse-desc-1", new CandidateDevice(
                        "USB Optical Mouse", "mouse-desc-1", "usb-1",
                        MouseRoutingPolicy.SOURCE_MOUSE, 0, true, true, false));
                return new CandidateScanResult(map, true);
            }
            @Override int bindSingle(String descriptor, String location, String displayUniqueId, int displayPort) {
                return 1;
            }
            @Override void unbindSingle(BoundMouse bm) { unbindCalls.incrementAndGet(); }
            @Override void sweepClearConnectedDeviceAssociations() { sweepCalls.incrementAndGet(); }
        };

        ExternalMouseRouter router = new ExternalMouseRouter(null, cfg, null, fakeSynth, null);
        assertEquals(1, router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_EXTERNAL, 5));
        assertEquals(1, router.getBoundMouseCount());
        assertTrue(router.hasPhysicalExternalDisplay());

        // External display powers off / becomes invalid while mouse was routed to it
        displayLive.set(false);
        router.resyncExternalDisplayImePolicy();

        assertEquals(0, router.getBoundMouseCount());
        assertFalse(router.hasPhysicalExternalDisplay());
        assertTrue(unbindCalls.get() >= 1);
        assertTrue(sweepCalls.get() >= 1);

        // Manual switch to Display 0 with no external display always sweeps stale associations
        int sweepsBefore = sweepCalls.get();
        assertEquals(0, router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_LOCAL, -1));
        assertEquals(sweepsBefore + 1, sweepCalls.get());
    }

    @Test
    public void automaticEdgeCrossingDoesNotPersistManualConfigPreference() throws Exception {
        File tmpDir = Files.createTempDirectory("opal_mouse_auto_nopersist_test").toFile();
        File mainConf = new File(tmpDir, "v2.conf");
        DaemonConfig cfg = new DaemonConfig(mainConf);
        cfg.setMouseTargetMode(BridgeProtocol.MOUSE_TARGET_LOCAL);

        ExternalMouseEventSynthesizer fakeSynth = new ExternalMouseEventSynthesizer(null) {
            @Override boolean isReady() { return true; }
            @Override boolean isDisplayLiveAndValid(int displayId) { return displayId == 0 || displayId == 5; }
            @Override String getDisplayUniqueId(int displayId) {
                return displayId == 5 ? "local:hdmi-5" : (displayId == 0 ? "local:panel-0" : null);
            }
            @Override int getDisplayPhysicalPort(int displayId) { return displayId == 5 ? 1 : 0; }
            @Override int detectHardwareInputFlags() { return 0; }
            @Override CandidateScanResult scanCandidateDevices() {
                LinkedHashMap<String, CandidateDevice> map = new LinkedHashMap<>();
                map.put("mouse-desc-1", new CandidateDevice(
                        "USB Optical Mouse", "mouse-desc-1", "usb-1",
                        MouseRoutingPolicy.SOURCE_MOUSE, 0, true, true, false));
                return new CandidateScanResult(map, true);
            }
            @Override int bindSingle(String descriptor, String location, String displayUniqueId, int displayPort) {
                return 1;
            }
        };

        ExternalMouseRouter router = new ExternalMouseRouter(null, cfg, null, fakeSynth, null);
        // Automatic crossing (with entry target) routes to Display 5 without mutating persisted manual preference
        int bound = router.setMouseTarget(
                BridgeProtocol.MOUSE_TARGET_EXTERNAL, 5,
                true, BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT, 10f, 540f, 1920, 1080);
        assertEquals(1, bound);
        assertEquals(BridgeProtocol.MOUSE_TARGET_LOCAL, cfg.getMouseTargetMode());

        // Manual switch DOES persist the manual target mode
        assertEquals(1, router.setMouseTarget(BridgeProtocol.MOUSE_TARGET_EXTERNAL, 5));
        assertEquals(BridgeProtocol.MOUSE_TARGET_EXTERNAL, cfg.getMouseTargetMode());
    }
}
