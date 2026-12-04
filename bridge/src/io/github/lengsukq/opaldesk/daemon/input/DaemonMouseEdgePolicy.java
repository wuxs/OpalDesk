package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-JVM physical mouse evdev discovery, Linux 64-bit {@code input_event} packet parsing, and
 * global multi-display edge-crossing state machine for {@link DaemonMouseEdgeMonitor}.
 *
 * <p>Zero {@code android.*} dependencies so every invariant runs deterministically in JVM unit tests.
 */
public final class DaemonMouseEdgePolicy {
    public static final int INPUT_EVENT_SIZE_64 = DoubleTapWakeDetector.INPUT_EVENT_SIZE_64;
    public static final int EV_SYN = 0x00;
    public static final int EV_KEY = 0x01;
    public static final int EV_REL = 0x02;
    public static final int EV_ABS = 0x03;
    public static final int SYN_REPORT = 0x00;
    public static final int SYN_DROPPED = 0x03;
    public static final int REL_X = 0x00;
    public static final int REL_Y = 0x01;
    public static final int ABS_X = 0x00;
    public static final int ABS_Y = 0x01;
    public static final int ABS_MT_SLOT = 0x2f;
    public static final int ABS_MT_POSITION_X = 0x35;
    public static final int ABS_MT_POSITION_Y = 0x36;
    public static final int ABS_MT_TRACKING_ID = 0x39;
    public static final int BTN_MOUSE_FIRST = 0x110; // BTN_LEFT
    public static final int BTN_MOUSE_LAST = 0x117;  // BTN_TASK
    public static final int BTN_TOOL_FINGER = 0x145;
    public static final int BTN_TOOL_QUINTTAP = 0x148;
    public static final int BTN_TOUCH = 0x14a;
    public static final int BTN_TOOL_DOUBLETAP = 0x14d;
    public static final int BTN_TOOL_TRIPLETAP = 0x14e;
    public static final int BTN_TOOL_QUADTAP = 0x14f;

    public static final int DEFAULT_TRIGGER_BAND_PX = 1;
    public static final int DEFAULT_REARM_INWARD_PX = 28;
    public static final int DEFAULT_ENTRY_INSET_PX = 10;
    public static final int DEFAULT_EDGE_PUSH_COUNTS = 8;
    public static final long DEFAULT_SWITCH_COOLDOWN_MS = 300L;
    public static final long EDGE_PUSH_WINDOW_MS = 140L;

    private static final String BUS_BLUETOOTH = "0005";
    private static final String BUS_VIRTUAL = "0006";

    public interface SysfsProbe {
        SysfsInfo probe(String devPath);
    }

    public static final class SysfsInfo {
        public static final SysfsInfo EMPTY = new SysfsInfo("", "", "");
        public final String busType;
        public final String phys;
        public final String canonicalPath;

        public SysfsInfo(String busType, String phys, String canonicalPath) {
            this.busType = (busType != null) ? busType.trim() : "";
            this.phys = (phys != null) ? phys.trim() : "";
            this.canonicalPath = (canonicalPath != null) ? canonicalPath.trim() : "";
        }
    }

    public static final class EvdevMouseSpec {
        public final String path;
        public final String name;
        public final boolean isTouchpad;
        public final int absDivX;
        public final int absDivY;

        public EvdevMouseSpec(String path, String name) {
            this(path, name, false, 1, 1);
        }

        public EvdevMouseSpec(String path, String name, boolean isTouchpad, int absDivX, int absDivY) {
            this.path = path;
            this.name = name;
            this.isTouchpad = isTouchpad;
            this.absDivX = Math.max(1, absDivX);
            this.absDivY = Math.max(1, absDivY);
        }
    }

    public static final class ArrangedDisplayRect {
        public final int displayId;
        public final int x;
        public final int y;
        public final int widthPx;
        public final int heightPx;

        public ArrangedDisplayRect(int displayId, int x, int y, int widthPx, int heightPx) {
            this.displayId = displayId;
            this.x = x;
            this.y = y;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
        }

        public int right() { return x + widthPx; }
        public int bottom() { return y + heightPx; }
    }

    public static final class SwitchDecision {
        public final int fromDisplayId;
        public final int toDisplayId;
        public final int targetEntryEdge;
        public final float entryFraction;
        public final float targetX;
        public final float targetY;
        public final int targetLogicalWidth;
        public final int targetLogicalHeight;

        public SwitchDecision(
                int fromDisplayId,
                int toDisplayId,
                int targetEntryEdge,
                float entryFraction,
                float targetX,
                float targetY,
                int targetLogicalWidth,
                int targetLogicalHeight) {
            this.fromDisplayId = fromDisplayId;
            this.toDisplayId = toDisplayId;
            this.targetEntryEdge = targetEntryEdge;
            this.entryFraction = entryFraction;
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetLogicalWidth = targetLogicalWidth;
            this.targetLogicalHeight = targetLogicalHeight;
        }
    }

    public static final class EvdevFrame {
        public final int dx;
        public final int dy;
        public final int pressedButtonMask;

        public EvdevFrame(int dx, int dy, int pressedButtonMask) {
            this.dx = dx;
            this.dy = dy;
            this.pressedButtonMask = pressedButtonMask;
        }
    }

    /**
     * Stateful parser accumulating Linux 64-bit {@code struct input_event}s until {@code SYN_REPORT}.
     * Supports both relative mice ({@code EV_REL}) and multi-touch/single-touch hardware touchpads
     * ({@code EV_ABS} with {@code INPUT_PROP_POINTER}), suppressing edge deltas during multi-finger
     * gestures and resetting cleanly on finger lift so touch-down never jumps.
     */
    public static final class EvdevMousePacketParser {
        private final boolean isTouchpad;
        private final int absDivX;
        private final int absDivY;

        private int pendingDx = 0;
        private int pendingDy = 0;
        private int buttonMask = 0;
        private boolean buttonChanged = false;

        // Touchpad EV_ABS single-finger tracking state
        private int currentMtSlot = 0;
        private int activeMtSlotMask = 0;
        private int multiFingerToolMask = 0;
        private boolean sawMtCoords = false;
        private boolean hasFrameMt = false;
        private boolean hasFrameLegacyAbs = false;
        private boolean mtXUpdated = false;
        private boolean mtYUpdated = false;
        private boolean legacyXUpdated = false;
        private boolean legacyYUpdated = false;
        private int mtX = 0;
        private int mtY = 0;
        private int legacyAbsX = 0;
        private int legacyAbsY = 0;
        private boolean hasPrevAbs = false;
        private int prevAbsX = 0;
        private int prevAbsY = 0;
        private int remX = 0;
        private int remY = 0;
        private boolean absLiftPending = false;

        public EvdevMousePacketParser() {
            this(false, 1, 1);
        }

        public EvdevMousePacketParser(boolean isTouchpad, int absDivX, int absDivY) {
            this.isTouchpad = isTouchpad;
            this.absDivX = Math.max(1, absDivX);
            this.absDivY = Math.max(1, absDivY);
        }

        public int getPressedButtonMask() {
            return buttonMask;
        }

        public EvdevFrame feedRaw64(byte[] buf, int offset) {
            if (buf == null || offset < 0 || offset + INPUT_EVENT_SIZE_64 > buf.length) return null;
            ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
            int type = bb.getShort(offset + 16) & 0xFFFF;
            int code = bb.getShort(offset + 18) & 0xFFFF;
            int value = bb.getInt(offset + 20);
            return feedEvent(type, code, value);
        }

        public EvdevFrame feedEvent(int type, int code, int value) {
            if (type == EV_REL) {
                if (code == REL_X) pendingDx += value;
                else if (code == REL_Y) pendingDy += value;
                return null;
            }
            if (type == EV_ABS && isTouchpad) {
                if (code == ABS_MT_SLOT) {
                    currentMtSlot = value;
                } else if (code == ABS_MT_TRACKING_ID) {
                    if (currentMtSlot >= 0 && currentMtSlot < 16) {
                        int bit = 1 << currentMtSlot;
                        if (value >= 0) {
                            activeMtSlotMask |= bit;
                        } else {
                            activeMtSlotMask &= ~bit;
                        }
                    }
                    if (currentMtSlot == 0 && value < 0) {
                        absLiftPending = true;
                    }
                } else if (code == ABS_MT_POSITION_X) {
                    if (currentMtSlot == 0) {
                        sawMtCoords = true;
                        mtX = value;
                        mtXUpdated = true;
                        hasFrameMt = true;
                    }
                } else if (code == ABS_MT_POSITION_Y) {
                    if (currentMtSlot == 0) {
                        sawMtCoords = true;
                        mtY = value;
                        mtYUpdated = true;
                        hasFrameMt = true;
                    }
                } else if (code == ABS_X) {
                    legacyAbsX = value;
                    legacyXUpdated = true;
                    hasFrameLegacyAbs = true;
                } else if (code == ABS_Y) {
                    legacyAbsY = value;
                    legacyYUpdated = true;
                    hasFrameLegacyAbs = true;
                }
                return null;
            }
            if (type == EV_KEY) {
                if (code >= BTN_MOUSE_FIRST && code <= BTN_MOUSE_LAST) {
                    int bit = 1 << (code - BTN_MOUSE_FIRST);
                    int nextMask = (value != 0) ? (buttonMask | bit) : (buttonMask & ~bit);
                    if (nextMask != buttonMask) {
                        buttonMask = nextMask;
                        buttonChanged = true;
                    }
                    return null;
                }
                if (isTouchpad) {
                    if (code == BTN_TOUCH || code == BTN_TOOL_FINGER) {
                        if (value == 0) {
                            absLiftPending = true;
                        }
                    } else if (code == BTN_TOOL_DOUBLETAP || code == BTN_TOOL_TRIPLETAP
                            || code == BTN_TOOL_QUADTAP || code == BTN_TOOL_QUINTTAP) {
                        int bit = (code == BTN_TOOL_DOUBLETAP) ? 1
                                : (code == BTN_TOOL_TRIPLETAP) ? 2
                                : (code == BTN_TOOL_QUADTAP) ? 4 : 8;
                        if (value != 0) multiFingerToolMask |= bit;
                        else multiFingerToolMask &= ~bit;
                    }
                }
                return null;
            }
            if (type == EV_SYN && code == SYN_DROPPED) {
                pendingDx = 0;
                pendingDy = 0;
                resetTouchpadTracking();
                activeMtSlotMask = 0;
                multiFingerToolMask = 0;
                boolean hadButtons = buttonMask != 0;
                buttonMask = 0;
                buttonChanged = false;
                return hadButtons ? new EvdevFrame(0, 0, 0) : null;
            }
            if (type == EV_SYN && code == SYN_REPORT) {
                if (isTouchpad) {
                    flushTouchpadFrame();
                }
                int dx = pendingDx;
                int dy = pendingDy;
                boolean btnChanged = buttonChanged;
                pendingDx = 0;
                pendingDy = 0;
                buttonChanged = false;
                if (dx != 0 || dy != 0 || btnChanged) {
                    return new EvdevFrame(dx, dy, buttonMask);
                }
            }
            return null;
        }

        private void flushTouchpadFrame() {
            boolean multiFinger = (multiFingerToolMask != 0) || (Integer.bitCount(activeMtSlotMask) > 1);
            if (multiFinger || absLiftPending) {
                resetTouchpadTracking();
                return;
            }
            boolean useMt = sawMtCoords && hasFrameMt;
            boolean useLegacy = !sawMtCoords && hasFrameLegacyAbs;
            if (useMt || useLegacy) {
                int curX = useMt ? (mtXUpdated ? mtX : prevAbsX) : (legacyXUpdated ? legacyAbsX : prevAbsX);
                int curY = useMt ? (mtYUpdated ? mtY : prevAbsY) : (legacyYUpdated ? legacyAbsY : prevAbsY);
                if (!hasPrevAbs) {
                    prevAbsX = curX;
                    prevAbsY = curY;
                    hasPrevAbs = true;
                } else {
                    int accX = remX + (curX - prevAbsX);
                    int accY = remY + (curY - prevAbsY);
                    prevAbsX = curX;
                    prevAbsY = curY;
                    pendingDx += accX / absDivX;
                    pendingDy += accY / absDivY;
                    remX = accX % absDivX;
                    remY = accY % absDivY;
                }
            }
            hasFrameMt = false;
            hasFrameLegacyAbs = false;
            mtXUpdated = false;
            mtYUpdated = false;
            legacyXUpdated = false;
            legacyYUpdated = false;
        }

        private void resetTouchpadTracking() {
            hasPrevAbs = false;
            remX = 0;
            remY = 0;
            absLiftPending = false;
            hasFrameMt = false;
            hasFrameLegacyAbs = false;
            mtXUpdated = false;
            mtYUpdated = false;
            legacyXUpdated = false;
            legacyYUpdated = false;
        }
    }

    private DaemonMouseEdgePolicy() {}

    /**
     * Parses {@code getevent -p} output to discover real physical pointer evdev nodes:
     * <ul>
     *   <li>USB / Bluetooth / HID relative mice ({@code REL_X}, {@code REL_Y}, {@code BTN_LEFT})</li>
     *   <li>Built-in / Pogo-Pin / USB / Bluetooth hardware touchpads ({@code INPUT_PROP_POINTER}
     *       without {@code INPUT_PROP_DIRECT}, {@code ABS_X/Y} or {@code ABS_MT_POSITION_X/Y})</li>
     * </ul>
     * Strictly excludes touchscreens, styluses, virtual / UHID / OpalDesk, and media sub-devices.
     */
    public static List<EvdevMouseSpec> parsePhysicalMouseDevicesFromDump(String dump, SysfsProbe sysfsProbe) {
        List<EvdevMouseSpec> out = new ArrayList<>();
        if (dump == null || dump.isEmpty()) return out;
        SysfsProbe probe = (sysfsProbe != null) ? sysfsProbe : (p -> SysfsInfo.EMPTY);

        String curPath = null;
        String curName = "";
        String curBus = "";
        String curLoc = "";
        boolean hasRelX = false;
        boolean hasRelY = false;
        boolean hasBtnMouse = false;
        boolean hasBtnTouchOrFinger = false;
        boolean hasAbsX = false;
        boolean hasAbsY = false;
        int absSpanX = 0;
        int absSpanY = 0;
        boolean hasPointerProp = false;
        boolean hasDirectProp = false;
        int section = 0; // 1=KEY, 2=REL, 3=ABS, 4=input props

        for (String raw : dump.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("add device ")) {
                maybeAddPointerDevice(out, curPath, curName, curBus, curLoc,
                        hasRelX, hasRelY, hasBtnMouse, hasBtnTouchOrFinger,
                        hasAbsX, hasAbsY, absSpanX, absSpanY, hasPointerProp, hasDirectProp, probe);
                int colon = line.indexOf(':');
                curPath = (colon > 0) ? line.substring(colon + 1).trim() : null;
                curName = "";
                curBus = "";
                curLoc = "";
                hasRelX = false;
                hasRelY = false;
                hasBtnMouse = false;
                hasBtnTouchOrFinger = false;
                hasAbsX = false;
                hasAbsY = false;
                absSpanX = 0;
                absSpanY = 0;
                hasPointerProp = false;
                hasDirectProp = false;
                section = 0;
            } else if (line.startsWith("name:")) {
                curName = line.substring(5).trim().replace("\"", "");
                section = 0;
            } else if (line.startsWith("bus:")) {
                curBus = line.substring(4).trim();
                section = 0;
            } else if (line.startsWith("location:")) {
                curLoc = line.substring(9).trim().replace("\"", "");
                section = 0;
            } else if (line.startsWith("KEY (0001):")) {
                section = 1;
                String rest = line.substring("KEY (0001):".length());
                if (containsHexToken(rest, "0110")) hasBtnMouse = true;
                if (containsHexToken(rest, "0145") || containsHexToken(rest, "014a")) hasBtnTouchOrFinger = true;
            } else if (line.startsWith("REL (0002):")) {
                section = 2;
                String rest = line.substring("REL (0002):".length());
                if (containsHexToken(rest, "0000")) hasRelX = true;
                if (containsHexToken(rest, "0001")) hasRelY = true;
            } else if (line.startsWith("ABS (0003):")) {
                section = 3;
                String rest = line.substring("ABS (0003):".length()).trim();
                int[] parsed = parseAbsAxisLine(rest);
                if (parsed != null) {
                    if (parsed[0] == ABS_X || parsed[0] == ABS_MT_POSITION_X) {
                        hasAbsX = true;
                        if (parsed[1] > absSpanX) absSpanX = parsed[1];
                    } else if (parsed[0] == ABS_Y || parsed[0] == ABS_MT_POSITION_Y) {
                        hasAbsY = true;
                        if (parsed[1] > absSpanY) absSpanY = parsed[1];
                    }
                }
            } else if (line.startsWith("input props:")) {
                section = 4;
            } else if (line.endsWith(":") || line.contains(" (00")) {
                section = 0;
            } else if (section == 1) {
                if (containsHexToken(line, "0110")) hasBtnMouse = true;
                if (containsHexToken(line, "0145") || containsHexToken(line, "014a")) hasBtnTouchOrFinger = true;
            } else if (section == 2) {
                if (containsHexToken(line, "0000")) hasRelX = true;
                if (containsHexToken(line, "0001")) hasRelY = true;
            } else if (section == 3) {
                int[] parsed = parseAbsAxisLine(line);
                if (parsed != null) {
                    if (parsed[0] == ABS_X || parsed[0] == ABS_MT_POSITION_X) {
                        hasAbsX = true;
                        if (parsed[1] > absSpanX) absSpanX = parsed[1];
                    } else if (parsed[0] == ABS_Y || parsed[0] == ABS_MT_POSITION_Y) {
                        hasAbsY = true;
                        if (parsed[1] > absSpanY) absSpanY = parsed[1];
                    }
                }
            } else if (section == 4) {
                if (line.contains("INPUT_PROP_POINTER")) hasPointerProp = true;
                if (line.contains("INPUT_PROP_DIRECT")) hasDirectProp = true;
            }
        }
        maybeAddPointerDevice(out, curPath, curName, curBus, curLoc,
                hasRelX, hasRelY, hasBtnMouse, hasBtnTouchOrFinger,
                hasAbsX, hasAbsY, absSpanX, absSpanY, hasPointerProp, hasDirectProp, probe);
        return out;
    }

    /** Parses one {@code ABS (0003)} axis line like {@code 0035 : value 0, min 0, max 3199, ...} -> {@code [code, span]}. */
    private static int[] parseAbsAxisLine(String line) {
        if (line == null || line.isEmpty()) return null;
        int colon = line.indexOf(':');
        String codeTok = ((colon >= 0) ? line.substring(0, colon) : line).trim();
        int code;
        if ("0000".equalsIgnoreCase(codeTok) || "ABS_X".equals(codeTok)) {
            code = ABS_X;
        } else if ("0001".equalsIgnoreCase(codeTok) || "ABS_Y".equals(codeTok)) {
            code = ABS_Y;
        } else if ("0035".equalsIgnoreCase(codeTok) || "ABS_MT_POSITION_X".equals(codeTok)) {
            code = ABS_MT_POSITION_X;
        } else if ("0036".equalsIgnoreCase(codeTok) || "ABS_MT_POSITION_Y".equals(codeTok)) {
            code = ABS_MT_POSITION_Y;
        } else {
            return null;
        }
        int min = extractIntField(line, "min ");
        int max = extractIntField(line, "max ");
        int span = (max > min) ? (max - min) : 0;
        return new int[]{code, span};
    }

    private static int extractIntField(String line, String prefix) {
        int idx = line.indexOf(prefix);
        if (idx < 0) return 0;
        int start = idx + prefix.length();
        int end = start;
        if (end < line.length() && (line.charAt(end) == '-' || line.charAt(end) == '+')) end++;
        while (end < line.length() && Character.isDigit(line.charAt(end))) end++;
        if (end <= start) return 0;
        try {
            return Integer.parseInt(line.substring(start, end));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static void maybeAddPointerDevice(
            List<EvdevMouseSpec> out,
            String path,
            String name,
            String bus,
            String loc,
            boolean hasRelX,
            boolean hasRelY,
            boolean hasBtnMouse,
            boolean hasBtnTouchOrFinger,
            boolean hasAbsX,
            boolean hasAbsY,
            int absSpanX,
            int absSpanY,
            boolean hasPointerProp,
            boolean hasDirectProp,
            SysfsProbe probe) {
        if (path == null || !path.startsWith("/dev/input/event")) return;
        boolean isRelativeMouse = hasRelX && hasRelY && hasBtnMouse;
        boolean isTouchpad = !isRelativeMouse
                && hasPointerProp && !hasDirectProp
                && hasAbsX && hasAbsY
                && (hasBtnTouchOrFinger || hasBtnMouse);
        if (!isRelativeMouse && !isTouchpad) return;

        String safeName = (name != null) ? name : "";
        String lowerName = safeName.toLowerCase(Locale.ROOT);
        if (lowerName.contains("opaldesk")
                || lowerName.contains("virtual")
                || lowerName.contains("uinput")
                || lowerName.contains("uhid")) {
            return;
        }
        if (MouseRoutingPolicy.isAuxiliaryKeyboardMediaSubDevice(safeName)) return;
        if (MouseRoutingPolicy.isStylusCompanionMouseDevice(safeName)) return;

        SysfsInfo sysfs = probe.probe(path);
        if (sysfs == null) sysfs = SysfsInfo.EMPTY;
        String normSysBus = normalizeBus(sysfs.busType);
        String normDumpBus = normalizeBus(bus);
        // Relative mice with BUS_VIRTUAL (0006) are virtual/UHID pointers; hardware Pogo-Pin
        // touchpads (e.g. Xiaomi Touch) may report bus=0006 with a non-virtual sysfs path.
        if (isRelativeMouse && (BUS_VIRTUAL.equals(normSysBus) || BUS_VIRTUAL.equals(normDumpBus))) return;

        // Real Android Bluetooth HID mice/touchpads use the kernel UHID backend
        // (/devices/virtual/misc/uhid/...) with bus type 0005 (BUS_BLUETOOTH). Allow Bluetooth HID
        // devices while still rejecting virtual/uinput/OpalDesk devices.
        boolean isBluetoothBus = BUS_BLUETOOTH.equals(normSysBus) || BUS_BLUETOOTH.equals(normDumpBus);
        String lowerCanon = sysfs.canonicalPath.toLowerCase(Locale.ROOT);
        String lowerPhys = sysfs.phys.toLowerCase(Locale.ROOT);
        String lowerLoc = (loc != null) ? loc.toLowerCase(Locale.ROOT) : "";
        if (lowerPhys.contains("opaldesk")
                || lowerPhys.contains("uhid")
                || lowerLoc.contains("opaldesk")
                || lowerLoc.contains("uhid")) {
            return;
        }
        if (!isBluetoothBus && (lowerCanon.contains("/virtual/") || lowerCanon.contains("uhid"))) {
            return;
        }
        if (isTouchpad) {
            int divX = (absSpanX > 0) ? Math.max(1, Math.round(absSpanX / 400f)) : 4;
            int divY = (absSpanY > 0) ? Math.max(1, Math.round(absSpanY / 300f)) : 4;
            out.add(new EvdevMouseSpec(path, safeName, true, divX, divY));
        } else {
            out.add(new EvdevMouseSpec(path, safeName));
        }
    }

    private static boolean containsHexToken(String line, String hex) {
        if (line == null || line.isEmpty()) return false;
        String[] tokens = line.trim().split("\\s+");
        for (String raw : tokens) {
            String tok = raw.replace("*", "").replace(",", "");
            if (hex.equalsIgnoreCase(tok)) return true;
        }
        return false;
    }

    private static String normalizeBus(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return "";
        if (s.startsWith("0x")) s = s.substring(2);
        try {
            int val = Integer.parseInt(s, 16);
            return String.format(Locale.US, "%04x", val & 0xffff);
        } catch (NumberFormatException ignored) {
            return s;
        }
    }

    /** Computes the destination entry coordinates `(x, y)` inset inward from `targetEntryEdge`. */
    public static float[] computeTargetEntryPoint(
            int targetEntryEdge,
            float entryFraction,
            int targetWidthPx,
            int targetHeightPx,
            int insetPx) {
        if (targetWidthPx <= 0 || targetHeightPx <= 0) return null;
        float frac = Float.isFinite(entryFraction) ? Math.max(0f, Math.min(1f, entryFraction)) : 0.5f;
        int maxX = Math.max(0, targetWidthPx - 1);
        int maxY = Math.max(0, targetHeightPx - 1);
        int insetX = Math.max(0, Math.min(maxX / 2, insetPx));
        int insetY = Math.max(0, Math.min(maxY / 2, insetPx));
        switch (targetEntryEdge) {
            case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: {
                float y = clampFloat(frac * maxY, insetY, maxY - insetY);
                return new float[]{insetX, y};
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: {
                float y = clampFloat(frac * maxY, insetY, maxY - insetY);
                return new float[]{maxX - insetX, y};
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: {
                float x = clampFloat(frac * maxX, insetX, maxX - insetX);
                return new float[]{x, insetY};
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: {
                float x = clampFloat(frac * maxX, insetX, maxX - insetX);
                return new float[]{x, maxY - insetY};
            }
            default:
                return null;
        }
    }

    /**
     * Global edge-crossing state machine executed inside the daemon regardless of which app
     * (Launcher, Chrome, OpalDesk, etc.) is currently focused on Display 0 or the external screen.
     */
    public static final class EdgeStateMachine {
        private final int triggerBandLogicalPx;
        private final int rearmInwardLogicalPx;
        private final int entryInsetPx;
        private final int edgePushCountsThreshold;
        private final long switchCooldownMs;

        private List<ArrangedDisplayRect> layout = Collections.emptyList();
        private int trackedSideDisplayId = -1;
        private boolean armed = false;
        private int prevDisplayId = -1;
        private int prevDesktopX = Integer.MIN_VALUE;
        private int prevDesktopY = Integer.MIN_VALUE;
        private int edgePushEdge = BridgeProtocol.MOUSE_ENTRY_EDGE_NONE;
        private int edgePushAccum = 0;
        private long lastEdgePushUptimeMs = 0L;
        private long cooldownUntilMs = 0L;

        public EdgeStateMachine() {
            this.triggerBandLogicalPx = DEFAULT_TRIGGER_BAND_PX;
            this.rearmInwardLogicalPx = DEFAULT_REARM_INWARD_PX;
            this.entryInsetPx = DEFAULT_ENTRY_INSET_PX;
            this.edgePushCountsThreshold = DEFAULT_EDGE_PUSH_COUNTS;
            this.switchCooldownMs = DEFAULT_SWITCH_COOLDOWN_MS;
        }

        public synchronized void configure(List<ArrangedDisplayRect> newLayout, int initialSideDisplayId) {
            List<ArrangedDisplayRect> nextLayout = (newLayout != null)
                    ? Collections.unmodifiableList(new ArrayList<>(newLayout))
                    : Collections.emptyList();
            boolean keepState = this.trackedSideDisplayId >= 0
                    && (initialSideDisplayId < 0 || initialSideDisplayId == this.trackedSideDisplayId)
                    && containsDisplay(nextLayout, this.trackedSideDisplayId);
            this.layout = nextLayout;
            if (keepState) {
                return;
            }
            if (initialSideDisplayId >= 0) {
                this.trackedSideDisplayId = initialSideDisplayId;
            } else {
                this.trackedSideDisplayId = -1;
            }
            this.armed = false;
            this.prevDisplayId = -1;
            this.prevDesktopX = Integer.MIN_VALUE;
            this.prevDesktopY = Integer.MIN_VALUE;
            resetEdgePush();
            this.cooldownUntilMs = 0L;
        }

        private static boolean containsDisplay(List<ArrangedDisplayRect> list, int displayId) {
            for (ArrangedDisplayRect r : list) {
                if (r.displayId == displayId) return true;
            }
            return false;
        }

        public synchronized void onExternalSideChanged(int newSideDisplayId) {
            this.trackedSideDisplayId = newSideDisplayId;
            this.armed = false;
            this.prevDisplayId = -1;
            this.prevDesktopX = Integer.MIN_VALUE;
            this.prevDesktopY = Integer.MIN_VALUE;
            resetEdgePush();
        }

        public synchronized void onWarpSettled(
                int displayId,
                float logicalX,
                float logicalY,
                int logicalW,
                int logicalH,
                long nowMs) {
            this.trackedSideDisplayId = displayId;
            this.armed = false;
            resetEdgePush();
            this.cooldownUntilMs = nowMs + switchCooldownMs;
            ArrangedDisplayRect active = findDisplay(displayId);
            int[] desk = (active != null) ? rawToDesktop(active, logicalX, logicalY, logicalW, logicalH) : null;
            if (desk != null) {
                this.prevDisplayId = displayId;
                this.prevDesktopX = desk[0];
                this.prevDesktopY = desk[1];
            } else {
                this.prevDisplayId = -1;
                this.prevDesktopX = Integer.MIN_VALUE;
                this.prevDesktopY = Integer.MIN_VALUE;
            }
        }

        public synchronized int getTrackedSideDisplayId() {
            return trackedSideDisplayId;
        }

        public synchronized boolean isArmed() {
            return armed;
        }

        public synchronized boolean isNearJoinedEdge(
                int displayId,
                float rawX,
                float rawY,
                int logicalW,
                int logicalH,
                int marginLogicalPx) {
            ArrangedDisplayRect active = findDisplay(displayId);
            if (active == null) return false;
            int[] desk = rawToDesktop(active, rawX, rawY, logicalW, logicalH);
            if (desk == null) return false;
            int bandX = logicalBandToDesktop(marginLogicalPx, logicalW, active.widthPx);
            int bandY = logicalBandToDesktop(marginLogicalPx, logicalH, active.heightPx);
            return findJoinedTarget(active, desk[0], desk[1], bandX, bandY) != null;
        }

        public synchronized SwitchDecision onSample(
                int displayId,
                float rawX,
                float rawY,
                int relDx,
                int relDy,
                int logicalW,
                int logicalH,
                int targetLogicalW,
                int targetLogicalH,
                boolean buttonsHeld,
                long nowMs) {
            if (buttonsHeld) return null;
            if (nowMs < cooldownUntilMs) return null;
            if (layout.size() < 2) return null;

            ArrangedDisplayRect active = findDisplay(displayId);
            if (active == null || active.widthPx <= 0 || active.heightPx <= 0) return null;
            int[] desk = rawToDesktop(active, rawX, rawY, logicalW, logicalH);
            if (desk == null) return null;
            int px = desk[0];
            int py = desk[1];

            int bandX = logicalBandToDesktop(triggerBandLogicalPx, logicalW, active.widthPx);
            int bandY = logicalBandToDesktop(triggerBandLogicalPx, logicalH, active.heightPx);
            int rearmX = logicalBandToDesktop(rearmInwardLogicalPx, logicalW, active.widthPx);
            int rearmY = logicalBandToDesktop(rearmInwardLogicalPx, logicalH, active.heightPx);
            int rearmPx = Math.max(1, Math.min(rearmX, rearmY));

            if (trackedSideDisplayId < 0) {
                trackedSideDisplayId = displayId;
                prevDisplayId = displayId;
                prevDesktopX = px;
                prevDesktopY = py;
                armed = distanceToNearestEdge(active, px, py) >= rearmPx;
                return null;
            }
            if (displayId != trackedSideDisplayId) {
                return null;
            }

            JoinedMatch target = findJoinedTarget(active, px, py, Math.max(1, bandX), Math.max(1, bandY));
            int oldDisplayId = prevDisplayId;
            int oldX = prevDesktopX;
            int oldY = prevDesktopY;
            prevDisplayId = displayId;
            prevDesktopX = px;
            prevDesktopY = py;

            if (target == null) {
                resetEdgePush();
                if (distanceToNearestEdge(active, px, py) >= rearmPx) {
                    armed = true;
                }
                return null;
            }

            if (!armed) {
                resetEdgePush();
                return null;
            }

            int outwardCounts = relOutwardMagnitude(target.edge, relDx, relDy);
            int parallelCounts = relParallelMagnitude(target.edge, relDx, relDy);
            if (outwardCounts > 0 && outwardCounts >= parallelCounts) {
                boolean staleWindow = lastEdgePushUptimeMs > 0L
                        && (nowMs - lastEdgePushUptimeMs) > EDGE_PUSH_WINDOW_MS;
                if (edgePushEdge == target.edge && !staleWindow) {
                    edgePushAccum += outwardCounts;
                } else {
                    edgePushEdge = target.edge;
                    edgePushAccum = outwardCounts;
                }
                lastEdgePushUptimeMs = nowMs;
            } else if (isRelInward(target.edge, relDx, relDy) || parallelCounts > outwardCounts) {
                resetEdgePush();
                return null;
            }

            boolean outwardByRel = outwardCounts > 0 && edgePushAccum >= edgePushCountsThreshold;
            boolean outwardByPos = false;
            if (relDx == 0 && relDy == 0 && oldDisplayId == displayId && oldX != Integer.MIN_VALUE) {
                int prevDist = edgeDistance(target.edge, active, oldX, oldY);
                int nowDist = edgeDistance(target.edge, active, px, py);
                outwardByPos = nowDist < prevDist;
            }
            if (!outwardByRel && !outwardByPos) {
                return null;
            }

            int dstW = (targetLogicalW > 0) ? targetLogicalW : target.neighbor.widthPx;
            int dstH = (targetLogicalH > 0) ? targetLogicalH : target.neighbor.heightPx;
            float[] entryPt = computeTargetEntryPoint(
                    target.targetEntryEdge, target.entryFraction, dstW, dstH, entryInsetPx);
            if (entryPt == null) return null;

            trackedSideDisplayId = target.neighbor.displayId;
            armed = false;
            prevDisplayId = -1;
            prevDesktopX = Integer.MIN_VALUE;
            prevDesktopY = Integer.MIN_VALUE;
            resetEdgePush();
            cooldownUntilMs = nowMs + switchCooldownMs;

            return new SwitchDecision(
                    displayId,
                    target.neighbor.displayId,
                    target.targetEntryEdge,
                    target.entryFraction,
                    entryPt[0],
                    entryPt[1],
                    dstW,
                    dstH);
        }

        private void resetEdgePush() {
            edgePushEdge = BridgeProtocol.MOUSE_ENTRY_EDGE_NONE;
            edgePushAccum = 0;
            lastEdgePushUptimeMs = 0L;
        }

        private ArrangedDisplayRect findDisplay(int displayId) {
            for (ArrangedDisplayRect r : layout) {
                if (r.displayId == displayId) return r;
            }
            return null;
        }

        private static final class JoinedMatch {
            final int edge;
            final int targetEntryEdge;
            final ArrangedDisplayRect neighbor;
            final float entryFraction;

            JoinedMatch(int edge, int targetEntryEdge, ArrangedDisplayRect neighbor, float entryFraction) {
                this.edge = edge;
                this.targetEntryEdge = targetEntryEdge;
                this.neighbor = neighbor;
                this.entryFraction = entryFraction;
            }
        }

        private JoinedMatch findJoinedTarget(
                ArrangedDisplayRect active, int px, int py, int bandX, int bandY) {
            int[] edges = {
                    BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT,
                    BridgeProtocol.MOUSE_ENTRY_EDGE_TOP,
                    BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT,
                    BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM
            };
            int bestDist = Integer.MAX_VALUE;
            JoinedMatch best = null;
            for (int edge : edges) {
                int band = (edge == BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT
                        || edge == BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT) ? bandX : bandY;
                if (band < 1) continue;
                int dist = edgeDistance(edge, active, px, py);
                if (dist > band) continue;
                List<ArrangedDisplayRect> flushNeighbors = findAllFlushNeighbors(active, edge);
                if (flushNeighbors.isEmpty()) continue;

                ArrangedDisplayRect neighbor;
                float frac;
                if (flushNeighbors.size() == 1) {
                    neighbor = flushNeighbors.get(0);
                    if (activeWithinTargetPerpendicularSpan(active, neighbor, edge)) {
                        frac = entryFraction(edge, neighbor, px, py);
                    } else {
                        frac = proportionalActiveEdgeFraction(edge, active, px, py);
                    }
                } else {
                    neighbor = pickBestMultiNeighbor(flushNeighbors, edge, px, py);
                    if (neighbor == null) continue;
                    frac = entryFraction(edge, neighbor, px, py);
                }
                if (dist < bestDist) {
                    bestDist = dist;
                    best = new JoinedMatch(edge, oppositeEdge(edge), neighbor, frac);
                }
            }
            return best;
        }

        private List<ArrangedDisplayRect> findAllFlushNeighbors(ArrangedDisplayRect active, int edge) {
            List<ArrangedDisplayRect> out = new ArrayList<>();
            for (ArrangedDisplayRect cand : layout) {
                if (cand.displayId == active.displayId) continue;
                if (cand.widthPx <= 0 || cand.heightPx <= 0) continue;
                if (!isJoined(cand, active, edge)) continue;
                out.add(cand);
            }
            return out;
        }

        private static ArrangedDisplayRect pickBestMultiNeighbor(
                List<ArrangedDisplayRect> flushNeighbors, int edge, int px, int py) {
            ArrangedDisplayRect strict = null;
            for (ArrangedDisplayRect cand : flushNeighbors) {
                if (ownsPerpendicular(cand, edge, px, py)) {
                    if (strict == null || cand.displayId < strict.displayId) {
                        strict = cand;
                    }
                }
            }
            if (strict != null) return strict;

            ArrangedDisplayRect nearest = null;
            int nearestDist = Integer.MAX_VALUE;
            for (ArrangedDisplayRect cand : flushNeighbors) {
                int d = perpendicularDistanceToSpan(cand, edge, px, py);
                if (nearest == null || d < nearestDist || (d == nearestDist && cand.displayId < nearest.displayId)) {
                    nearest = cand;
                    nearestDist = d;
                }
            }
            return nearest;
        }

        private static boolean activeWithinTargetPerpendicularSpan(
                ArrangedDisplayRect active, ArrangedDisplayRect target, int edge) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    return active.y >= target.y && active.bottom() <= target.bottom();
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    return active.x >= target.x && active.right() <= target.right();
                default:
                    return false;
            }
        }

        private static float proportionalActiveEdgeFraction(
                int edge, ArrangedDisplayRect active, int px, int py) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    return clampFloat((float) (py - active.y) / (float) active.heightPx, 0f, 1f);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    return clampFloat((float) (px - active.x) / (float) active.widthPx, 0f, 1f);
                default:
                    return 0.5f;
            }
        }

        private static int perpendicularDistanceToSpan(
                ArrangedDisplayRect cand, int edge, int px, int py) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    if (py < cand.y) return cand.y - py;
                    if (py >= cand.bottom()) return py - (cand.bottom() - 1);
                    return 0;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    if (px < cand.x) return cand.x - px;
                    if (px >= cand.right()) return px - (cand.right() - 1);
                    return 0;
                default:
                    return Integer.MAX_VALUE;
            }
        }

        private static boolean isJoined(ArrangedDisplayRect cand, ArrangedDisplayRect active, int edge) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: return cand.right() == active.x;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: return cand.x == active.right();
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: return cand.bottom() == active.y;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: return cand.y == active.bottom();
                default: return false;
            }
        }

        private static boolean ownsPerpendicular(ArrangedDisplayRect cand, int edge, int px, int py) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    return py >= cand.y && py < cand.bottom();
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    return px >= cand.x && px < cand.right();
                default:
                    return false;
            }
        }

        private static float entryFraction(int edge, ArrangedDisplayRect target, int px, int py) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    return clampFloat((float) (py - target.y) / (float) target.heightPx, 0f, 1f);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    return clampFloat((float) (px - target.x) / (float) target.widthPx, 0f, 1f);
                default:
                    return 0.5f;
            }
        }

        private static int oppositeEdge(int edge) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: return BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: return BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: return BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: return BridgeProtocol.MOUSE_ENTRY_EDGE_TOP;
                default: return BridgeProtocol.MOUSE_ENTRY_EDGE_NONE;
            }
        }

        private static int relOutwardMagnitude(int edge, int relDx, int relDy) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: return Math.max(0, -relDx);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: return Math.max(0, relDx);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: return Math.max(0, -relDy);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: return Math.max(0, relDy);
                default: return 0;
            }
        }

        private static int relParallelMagnitude(int edge, int relDx, int relDy) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT:
                    return Math.abs(relDy);
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP:
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM:
                    return Math.abs(relDx);
                default:
                    return 0;
            }
        }

        private static boolean isRelInward(int edge, int relDx, int relDy) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: return relDx > 0;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: return relDx < 0;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: return relDy > 0;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: return relDy < 0;
                default: return false;
            }
        }

        private static int distanceToNearestEdge(ArrangedDisplayRect active, int px, int py) {
            int left = px - active.x;
            int top = py - active.y;
            int right = active.right() - 1 - px;
            int bottom = active.bottom() - 1 - py;
            return Math.min(Math.min(left, top), Math.min(right, bottom));
        }

        private static int edgeDistance(int edge, ArrangedDisplayRect active, int px, int py) {
            switch (edge) {
                case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: return px - active.x;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: return active.right() - 1 - px;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: return py - active.y;
                case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: return active.bottom() - 1 - py;
                default: return Integer.MAX_VALUE;
            }
        }

        static int[] rawToDesktop(
                ArrangedDisplayRect active, float rawX, float rawY, int logicalW, int logicalH) {
            if (!Float.isFinite(rawX) || !Float.isFinite(rawY)) return null;
            if (logicalW <= 0 || logicalH <= 0 || active.widthPx <= 0 || active.heightPx <= 0) return null;
            float cx = clampFloat(rawX, 0f, logicalW - 1f);
            float cy = clampFloat(rawY, 0f, logicalH - 1f);
            float xf = (logicalW == 1) ? 0f : cx / (logicalW - 1f);
            float yf = (logicalH == 1) ? 0f : cy / (logicalH - 1f);
            int dx = active.x + Math.round(xf * (active.widthPx - 1));
            int dy = active.y + Math.round(yf * (active.heightPx - 1));
            if (dx < active.x || dx >= active.right() || dy < active.y || dy >= active.bottom()) return null;
            return new int[]{dx, dy};
        }

        static int logicalBandToDesktop(int logicalBandPx, int logicalExtentPx, int desktopExtentPx) {
            if (logicalBandPx <= 0 || logicalExtentPx <= 0 || desktopExtentPx <= 0) return 0;
            long scaled = ((long) logicalBandPx * desktopExtentPx + logicalExtentPx - 1L) / logicalExtentPx;
            return (int) Math.max(0L, Math.min(desktopExtentPx, scaled));
        }
    }

    private static float clampFloat(float v, float lo, float hi) {
        if (!Float.isFinite(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
