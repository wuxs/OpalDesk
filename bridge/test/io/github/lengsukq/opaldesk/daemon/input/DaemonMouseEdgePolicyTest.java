package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DaemonMouseEdgePolicyTest {

    private static List<DaemonMouseEdgePolicy.ArrangedDisplayRect> sideBySideLayout() {
        // Tablet Display 0 (2560x1600) on the left, External Display 2 (1920x1080) on the right, centered vertically
        return Arrays.asList(
                new DaemonMouseEdgePolicy.ArrangedDisplayRect(0, 0, 0, 2560, 1600),
                new DaemonMouseEdgePolicy.ArrangedDisplayRect(2, 2560, 260, 1920, 1080));
    }

    @Test
    public void discoversPhysicalUsbAndBtMiceAndExcludesVirtualWarpAndStylus() {
        String dump = ""
                + "add device 1: /dev/input/event4\n"
                + "  bus:      0003\n"
                + "  name:     \"Logitech MX Master 3\"\n"
                + "  location: \"usb-0000:00:14.0-1/input0\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111  0112\n"
                + "    REL (0002): 0000  0001  0008\n"
                + "add device 2: /dev/input/event5\n"
                + "  bus:      0006\n"
                + "  name:     \"OpalDesk Virtual Cursor Warp\"\n"
                + "  location: \"opaldesk-uhid-warp\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111  0112\n"
                + "    REL (0002): 0000  0001\n"
                + "add device 3: /dev/input/event6\n"
                + "  bus:      0005\n"
                + "  name:     \"Xiaomi Focus Pen Pro Mouse\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110\n"
                + "    REL (0002): 0000  0001\n"
                + "add device 4: /dev/input/event7\n"
                + "  bus:      0005\n"
                + "  name:     \"Bluetooth Travel Mouse\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111\n"
                + "    REL (0002): 0000  0001\n";

        List<DaemonMouseEdgePolicy.EvdevMouseSpec> mice = DaemonMouseEdgePolicy.parsePhysicalMouseDevicesFromDump(
                dump, path -> DaemonMouseEdgePolicy.SysfsInfo.EMPTY);
        assertEquals(2, mice.size());
        assertEquals("/dev/input/event4", mice.get(0).path);
        assertEquals("/dev/input/event7", mice.get(1).path);
    }

    @Test
    public void discoversBluetoothHidMouseWithVirtualUhidSysfsPathAndExcludesVirtualBus() {
        String dump = ""
                + "add device 1: /dev/input/event8\n"
                + "  bus:      0005\n"
                + "  name:     \"MX Anywhere 3S Mouse\"\n"
                + "  location: \"11:22:33:44:55:66\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111  0112\n"
                + "    REL (0002): 0000  0001\n"
                + "add device 2: /dev/input/event9\n"
                + "  bus:      0006\n"
                + "  name:     \"Virtual Mouse\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111\n"
                + "    REL (0002): 0000  0001\n"
                + "add device 3: /dev/input/event10\n"
                + "  bus:      0003\n"
                + "  name:     \"Injected UHID Pointer\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0111\n"
                + "    REL (0002): 0000  0001\n";

        List<DaemonMouseEdgePolicy.EvdevMouseSpec> mice = DaemonMouseEdgePolicy.parsePhysicalMouseDevicesFromDump(
                dump, path -> {
                    if ("/dev/input/event8".equals(path)) {
                        // Real Android Bluetooth HID mouse lives under /devices/virtual/misc/uhid/
                        return new DaemonMouseEdgePolicy.SysfsInfo(
                                "MX Anywhere 3S Mouse",
                                "11:22:33:44:55:66",
                                "/sys/devices/virtual/misc/uhid/0005:046D:B037.0001/input/input18/event8");
                    }
                    if ("/dev/input/event10".equals(path)) {
                        return new DaemonMouseEdgePolicy.SysfsInfo(
                                "Injected UHID Pointer",
                                "",
                                "/sys/devices/virtual/misc/uhid/0003:0000:0000.0002/input/input19/event10");
                    }
                    return DaemonMouseEdgePolicy.SysfsInfo.EMPTY;
                });
        assertEquals(1, mice.size());
        assertEquals("/dev/input/event8", mice.get(0).path);
    }

    @Test
    public void emitsFrameOnPureButtonTransitionsAndResetsOnSynDropped() {
        DaemonMouseEdgePolicy.EvdevMousePacketParser parser = new DaemonMouseEdgePolicy.EvdevMousePacketParser();
        // Pure button press without dx/dy must still emit a frame so drag state is updated immediately
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_MOUSE_FIRST, 1);
        DaemonMouseEdgePolicy.EvdevFrame pressFrame = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);
        assertNotNull(pressFrame);
        assertEquals(0, pressFrame.dx);
        assertEquals(0, pressFrame.dy);
        assertEquals(1, pressFrame.pressedButtonMask);

        // SYN_DROPPED resets accumulated motion and emits a button-clear frame if buttons were held
        parser.feedEvent(DaemonMouseEdgePolicy.EV_REL, DaemonMouseEdgePolicy.REL_X, 25);
        DaemonMouseEdgePolicy.EvdevFrame dropFrame = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_DROPPED, 0);
        assertNotNull(dropFrame);
        assertEquals(0, dropFrame.dx);
        assertEquals(0, dropFrame.dy);
        assertEquals(0, dropFrame.pressedButtonMask);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_REL, DaemonMouseEdgePolicy.REL_X, 2);
        DaemonMouseEdgePolicy.EvdevFrame afterDrop = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);
        assertNotNull(afterDrop);
        assertEquals(2, afterDrop.dx);
        assertEquals(0, afterDrop.pressedButtonMask);
    }

    @Test
    public void discoversHardwareTouchpadsAndExcludesDirectTouchscreens() {
        String dump = ""
                + "add device 1: /dev/input/event9\n"
                + "  name:     \"Xiaomi Touch\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0145  0148  014a  014d  014e  014f\n"
                + "    ABS (0003): 0000  : value 2552, min 0, max 3199, fuzz 0, flat 0, resolution 34\n"
                + "                0001  : value 1282, min 0, max 2135, fuzz 0, flat 0, resolution 51\n"
                + "                0035  : value 0, min 0, max 3199, fuzz 0, flat 0, resolution 34\n"
                + "                0036  : value 0, min 0, max 2135, fuzz 0, flat 0, resolution 51\n"
                + "                0039  : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0\n"
                + "  input props:\n"
                + "    INPUT_PROP_POINTER\n"
                + "add device 2: /dev/input/event11\n"
                + "  name:     \"NVTCapacitiveTouchScreen\"\n"
                + "  events:\n"
                + "    KEY (0001): 0145  014a\n"
                + "    ABS (0003): 0035  : value 0, min 0, max 213599, fuzz 0, flat 0, resolution 0\n"
                + "                0036  : value 0, min 0, max 319999, fuzz 0, flat 0, resolution 0\n"
                + "  input props:\n"
                + "    INPUT_PROP_DIRECT\n"
                + "add device 3: /dev/input/event18\n"
                + "  bus:      0005\n"
                + "  name:     \"Apple Magic Trackpad\"\n"
                + "  events:\n"
                + "    KEY (0001): 0110  0145  014a\n"
                + "    ABS (0003): 0035  : value 0, min -2000, max 2000, fuzz 0, flat 0, resolution 40\n"
                + "                0036  : value 0, min -1500, max 1500, fuzz 0, flat 0, resolution 40\n"
                + "  input props:\n"
                + "    INPUT_PROP_POINTER\n";

        List<DaemonMouseEdgePolicy.EvdevMouseSpec> devs = DaemonMouseEdgePolicy.parsePhysicalMouseDevicesFromDump(
                dump, path -> {
                    if ("/dev/input/event9".equals(path)) {
                        return new DaemonMouseEdgePolicy.SysfsInfo(
                                "0006", "", "/sys/devices/0006:15D9:00A1.0003/input/input9");
                    }
                    if ("/dev/input/event18".equals(path)) {
                        return new DaemonMouseEdgePolicy.SysfsInfo(
                                "0005", "aa:bb:cc:dd:ee:ff",
                                "/sys/devices/virtual/misc/uhid/0005:05AC:0265.0001/input/input20/event18");
                    }
                    return DaemonMouseEdgePolicy.SysfsInfo.EMPTY;
                });
        assertEquals(2, devs.size());
        assertEquals("/dev/input/event9", devs.get(0).path);
        assertTrue(devs.get(0).isTouchpad);
        assertEquals(8, devs.get(0).absDivX);
        assertEquals(7, devs.get(0).absDivY);
        assertEquals("/dev/input/event18", devs.get(1).path);
        assertTrue(devs.get(1).isTouchpad);
    }

    @Test
    public void touchpadPacketParserEmitsRelativeDeltasResetsOnLiftAndSuppressesMultiFinger() {
        DaemonMouseEdgePolicy.EvdevMousePacketParser parser =
                new DaemonMouseEdgePolicy.EvdevMousePacketParser(true, 8, 8);

        // 1. Initial finger touch-down establishes baseline without emitting a bogus jump
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_SLOT, 0);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_TRACKING_ID, 42);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_X, 1000);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_Y, 500);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_TOUCH, 1);
        assertNull(parser.feedEvent(DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0));

        // 2. Single-finger slide right by +80 units (+10 counts) and down by +16 (+2 counts)
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_X, 1080);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_Y, 516);
        DaemonMouseEdgePolicy.EvdevFrame moveFrame = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);
        assertNotNull(moveFrame);
        assertEquals(10, moveFrame.dx);
        assertEquals(2, moveFrame.dy);
        assertEquals(0, moveFrame.pressedButtonMask);

        // 3. Two-finger gesture (scroll) must suppress edge-crossing deltas
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_TOOL_DOUBLETAP, 1);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_X, 1300);
        assertNull(parser.feedEvent(DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0));
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_TOOL_DOUBLETAP, 0);

        // 4. Finger lift and re-touch far away must NOT emit a huge jump
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_TRACKING_ID, -1);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_TOUCH, 0);
        assertNull(parser.feedEvent(DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0));

        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_TRACKING_ID, 43);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_X, 200);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_Y, 200);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_TOUCH, 1);
        assertNull(parser.feedEvent(DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0));

        // 5. Clickpad drag sets pressedButtonMask != 0
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_MOUSE_FIRST, 1);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_ABS, DaemonMouseEdgePolicy.ABS_MT_POSITION_X, 240);
        DaemonMouseEdgePolicy.EvdevFrame dragFrame = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);
        assertNotNull(dragFrame);
        assertEquals(5, dragFrame.dx);
        assertEquals(1, dragFrame.pressedButtonMask);
    }

    @Test
    public void parses64BitEvdevMouseEventsAndTracksButtonState() {
        DaemonMouseEdgePolicy.EvdevMousePacketParser parser = new DaemonMouseEdgePolicy.EvdevMousePacketParser();
        byte[] pkt = new byte[DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64 * 4];
        writeInputEvent(pkt, 0, DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_MOUSE_FIRST, 1);
        writeInputEvent(pkt, 1, DaemonMouseEdgePolicy.EV_REL, DaemonMouseEdgePolicy.REL_X, 12);
        writeInputEvent(pkt, 2, DaemonMouseEdgePolicy.EV_REL, DaemonMouseEdgePolicy.REL_Y, -5);
        writeInputEvent(pkt, 3, DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);

        assertNull(parser.feedRaw64(pkt, 0));
        assertNull(parser.feedRaw64(pkt, 24));
        assertNull(parser.feedRaw64(pkt, 48));
        DaemonMouseEdgePolicy.EvdevFrame frame = parser.feedRaw64(pkt, 72);
        assertNotNull(frame);
        assertEquals(12, frame.dx);
        assertEquals(-5, frame.dy);
        assertEquals(1, frame.pressedButtonMask);

        // Release button and emit next motion
        parser.feedEvent(DaemonMouseEdgePolicy.EV_KEY, DaemonMouseEdgePolicy.BTN_MOUSE_FIRST, 0);
        parser.feedEvent(DaemonMouseEdgePolicy.EV_REL, DaemonMouseEdgePolicy.REL_X, 4);
        DaemonMouseEdgePolicy.EvdevFrame frame2 = parser.feedEvent(
                DaemonMouseEdgePolicy.EV_SYN, DaemonMouseEdgePolicy.SYN_REPORT, 0);
        assertNotNull(frame2);
        assertEquals(4, frame2.dx);
        assertEquals(0, frame2.pressedButtonMask);
    }

    @Test
    public void crossesFromTabletLauncherToExternalAndBackWithExactEntryEdge() {
        DaemonMouseEdgePolicy.EdgeStateMachine sm = new DaemonMouseEdgePolicy.EdgeStateMachine();
        sm.configure(sideBySideLayout(), 0);

        // 1. Interior movement on Display 0 (e.g. Tablet Home Screen / Launcher) arms state machine
        assertNull(sm.onSample(0, 1200f, 800f, 10, 0, 2560, 1600, 1920, 1080, false, 100L));
        assertTrue(sm.isArmed());

        // 2. Hit right edge of Display 0 while pushing right (relDx > 0) at y=800 (mid of external display: 260..1340)
        //    even if cursor is already clamped at x=2559!
        DaemonMouseEdgePolicy.SwitchDecision toExt = sm.onSample(
                0, 2559f, 800f, 8, 0, 2560, 1600, 1920, 1080, false, 150L);
        assertNotNull(toExt);
        assertEquals(0, toExt.fromDisplayId);
        assertEquals(2, toExt.toDisplayId);
        assertEquals(BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT, toExt.targetEntryEdge);
        assertEquals(0.5f, toExt.entryFraction, 0.02f);
        assertEquals(DaemonMouseEdgePolicy.DEFAULT_ENTRY_INSET_PX, toExt.targetX, 0.5f);
        assertEquals(539.5f, toExt.targetY, 5.0f);

        // 3. Warp settles on Display 2 left edge -> must be disarmed (no immediate bounce-back!)
        sm.onWarpSettled(2, toExt.targetX, toExt.targetY, 1920, 1080, 200L);
        assertFalse(sm.isArmed());
        assertNull(sm.onSample(2, 0f, 540f, -5, 0, 1920, 1080, 2560, 1600, false, 600L));

        // 4. Move inward on Display 2 -> re-arms, then push left back to Display 0
        assertNull(sm.onSample(2, 200f, 540f, 15, 0, 1920, 1080, 2560, 1600, false, 650L));
        assertTrue(sm.isArmed());
        DaemonMouseEdgePolicy.SwitchDecision toLocal = sm.onSample(
                2, 0f, 540f, -10, 0, 1920, 1080, 2560, 1600, false, 700L);
        assertNotNull(toLocal);
        assertEquals(2, toLocal.fromDisplayId);
        assertEquals(0, toLocal.toDisplayId);
        assertEquals(BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT, toLocal.targetEntryEdge);
        assertEquals(2559f - DaemonMouseEdgePolicy.DEFAULT_ENTRY_INSET_PX, toLocal.targetX, 0.5f);
        assertEquals(800f, toLocal.targetY, 5.0f);
    }

    @Test
    public void suppressesCrossingWhileMouseButtonIsHeld() {
        DaemonMouseEdgePolicy.EdgeStateMachine sm = new DaemonMouseEdgePolicy.EdgeStateMachine();
        sm.configure(sideBySideLayout(), 0);
        assertNull(sm.onSample(0, 1200f, 800f, 10, 0, 2560, 1600, 1920, 1080, false, 100L));
        assertTrue(sm.isArmed());

        // Dragging window to edge with button held must NOT switch screens
        assertNull(sm.onSample(0, 2559f, 800f, 15, 0, 2560, 1600, 1920, 1080, true, 150L));
        assertEquals(0, sm.getTrackedSideDisplayId());
    }

    @Test
    public void fullEdgeProportionalCrossingWorksAcrossEntireTallTabletEdge() {
        // Real device geometry: 3200x2136 Xiaomi tablet next to 1920x1080 external monitor (top-aligned)
        List<DaemonMouseEdgePolicy.ArrangedDisplayRect> layout = Arrays.asList(
                new DaemonMouseEdgePolicy.ArrangedDisplayRect(0, 0, 0, 3200, 2136),
                new DaemonMouseEdgePolicy.ArrangedDisplayRect(8, 3200, 0, 1920, 1080));

        // Cross near the bottom of the tablet (y=1922, ~90% down, well outside y=0..1080!)
        DaemonMouseEdgePolicy.EdgeStateMachine sm = new DaemonMouseEdgePolicy.EdgeStateMachine();
        sm.configure(layout, 0);
        assertNull(sm.onSample(0, 1600f, 1922f, 10, 0, 3200, 2136, 1920, 1080, false, 100L));
        assertTrue(sm.isArmed());

        DaemonMouseEdgePolicy.SwitchDecision toExt = sm.onSample(
                0, 3199f, 1922f, 8, 0, 3200, 2136, 1920, 1080, false, 150L);
        assertNotNull(toExt);
        assertEquals(8, toExt.toDisplayId);
        assertEquals(BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT, toExt.targetEntryEdge);
        assertEquals(0.90f, toExt.entryFraction, 0.02f);
        assertEquals(0.90f * 1079f, toExt.targetY, 15.0f);
    }

    @Test
    public void configurePreservesArmedStateWhenSameSideRemainsInLayout() {
        DaemonMouseEdgePolicy.EdgeStateMachine sm = new DaemonMouseEdgePolicy.EdgeStateMachine();
        sm.configure(sideBySideLayout(), 0);
        assertNull(sm.onSample(0, 1200f, 800f, 10, 0, 2560, 1600, 1920, 1080, false, 100L));
        assertTrue(sm.isArmed());

        // Re-syncing the layout with the same tracked side must NOT silently disarm
        sm.configure(sideBySideLayout(), 0);
        assertTrue(sm.isArmed());

        DaemonMouseEdgePolicy.SwitchDecision toExt = sm.onSample(
                0, 2559f, 800f, 8, 0, 2560, 1600, 1920, 1080, false, 150L);
        assertNotNull(toExt);
        assertEquals(2, toExt.toDisplayId);
    }

    @Test
    public void gentleEdgeGrazeDoesNotJumpPrematurelyUntilDeliberateOutwardPush() {
        DaemonMouseEdgePolicy.EdgeStateMachine sm = new DaemonMouseEdgePolicy.EdgeStateMachine();
        sm.configure(sideBySideLayout(), 0);
        // Arm from interior
        assertNull(sm.onSample(0, 1200f, 800f, 10, 0, 2560, 1600, 1920, 1080, false, 100L));
        assertTrue(sm.isArmed());

        // Still 5px away from the edge -> never triggers even with large outward dx
        assertNull(sm.onSample(0, 2554f, 800f, 20, 0, 2560, 1600, 1920, 1080, false, 110L));

        // Gently grazing pixel 2559 with only +3 counts -> below push threshold (8), must NOT jump
        assertNull(sm.onSample(0, 2559f, 800f, 3, 0, 2560, 1600, 1920, 1080, false, 120L));
        // Sliding vertically along the edge with minor horizontal jitter (+3, +12) resets push
        assertNull(sm.onSample(0, 2559f, 812f, 3, 12, 2560, 1600, 1920, 1080, false, 130L));
        // Stale graze (>140ms later) starts fresh instead of accumulating across pauses
        assertNull(sm.onSample(0, 2559f, 812f, 5, 0, 2560, 1600, 1920, 1080, false, 300L));
        assertNull(sm.onSample(0, 2559f, 812f, 4, 0, 2560, 1600, 1920, 1080, false, 500L));
        // Continuing deliberate outward push (+4 more within window -> 8 counts) crosses cleanly!
        DaemonMouseEdgePolicy.SwitchDecision toExt = sm.onSample(
                0, 2559f, 812f, 4, 0, 2560, 1600, 1920, 1080, false, 520L);
        assertNotNull(toExt);
        assertEquals(2, toExt.toDisplayId);
    }

    private static void writeInputEvent(byte[] buf, int index, int type, int code, int value) {
        int off = index * DaemonMouseEdgePolicy.INPUT_EVENT_SIZE_64;
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        bb.putLong(off, 1L);
        bb.putLong(off + 8, 0L);
        bb.putShort(off + 16, (short) type);
        bb.putShort(off + 18, (short) code);
        bb.putInt(off + 20, value);
    }
}
