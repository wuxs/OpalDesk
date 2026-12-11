package io.github.lengsukq.opaldesk.daemon.input;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM streaming parser for {@code dumpsys input} mouse cursor coordinates across Android
 * 11–17 ({@code PointerChoreographer} / {@code MousePointerControllers} and legacy
 * {@code PointerController}).
 *
 * <p>Kept strictly free of {@code android.*} imports so deterministic unit tests run on standard JVM.
 */
public final class InputDumpInspector {

    public static final class PointerPosition {
        public final int displayId;
        public final float x;
        public final float y;
        public final int displayWidth;
        public final int displayHeight;

        public PointerPosition(int displayId, float x, float y, int displayWidth, int displayHeight) {
            this.displayId = displayId;
            this.x = x;
            this.y = y;
            this.displayWidth = displayWidth;
            this.displayHeight = displayHeight;
        }
    }

    public static final class Snapshot {
        public final int defaultMouseDisplayId;
        public final Map<Integer, PointerPosition> mouseByDisplay;

        public Snapshot(int defaultMouseDisplayId, Map<Integer, PointerPosition> mouseByDisplay) {
            this.defaultMouseDisplayId = defaultMouseDisplayId;
            this.mouseByDisplay = (mouseByDisplay != null)
                    ? Collections.unmodifiableMap(new LinkedHashMap<>(mouseByDisplay))
                    : Collections.emptyMap();
        }

        public PointerPosition getForDisplay(int displayId) {
            return mouseByDisplay.get(displayId);
        }

        public boolean isEmpty() {
            return mouseByDisplay.isEmpty();
        }
    }

    private enum Section {
        NONE,
        CHOREOGRAPHER,
        CHOREOGRAPHER_MOUSE_LIST,
        CHOREOGRAPHER_NON_MOUSE,
        LEGACY_POINTER_CONTROLLER
    }

    private InputDumpInspector() {}

    public static Snapshot parseDump(String dumpText) {
        if (dumpText == null || dumpText.isEmpty()) {
            return new Snapshot(-1, Collections.emptyMap());
        }
        try {
            return parseReader(new BufferedReader(new StringReader(dumpText)));
        } catch (IOException e) {
            return new Snapshot(-1, Collections.emptyMap());
        }
    }

    /**
     * Single-pass streaming parser over {@code dumpsys input} output. Always drains to EOF so the
     * binder dump writer thread never blocks on a full pipe.
     */
    public static Snapshot parseReader(BufferedReader br) throws IOException {
        Map<Integer, PointerPosition> mouseMap = new LinkedHashMap<>();
        int defaultMouseDisplayId = -1;

        Section section = Section.NONE;
        boolean inSpotControllers = false;
        boolean sawChoreographer = false;

        int curDisplayId = -1;
        float curX = Float.NaN;
        float curY = Float.NaN;
        int curW = 0;
        int curH = 0;
        boolean curExplicitSpotOnly = false;

        String line;
        while ((line = br.readLine()) != null) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;

            // Top-level section transitions (unindented headings).
            if (!line.startsWith(" ") && !line.startsWith("\t")) {
                if (trimmed.startsWith("PointerChoreographer:")) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, sawChoreographer);
                    curDisplayId = -1;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    section = Section.CHOREOGRAPHER;
                    inSpotControllers = false;
                    sawChoreographer = true;
                    continue;
                }
                if (trimmed.startsWith("PointerController:") && !sawChoreographer) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, false);
                    curDisplayId = -1;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    section = Section.LEGACY_POINTER_CONTROLLER;
                    inSpotControllers = false;
                    continue;
                }
                if (section != Section.NONE) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, sawChoreographer);
                    curDisplayId = -1;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    section = Section.NONE;
                    inSpotControllers = false;
                }
                continue;
            }

            // Legacy PointerController may appear indented inside InputReader / Policy state.
            if (section == Section.NONE && !sawChoreographer && trimmed.equals("PointerController:")) {
                section = Section.LEGACY_POINTER_CONTROLLER;
                inSpotControllers = false;
                curDisplayId = -1;
                curX = Float.NaN;
                curY = Float.NaN;
                curW = 0;
                curH = 0;
                curExplicitSpotOnly = false;
                continue;
            }

            if (section == Section.NONE) continue;

            if (section == Section.CHOREOGRAPHER
                    || section == Section.CHOREOGRAPHER_MOUSE_LIST
                    || section == Section.CHOREOGRAPHER_NON_MOUSE) {
                if (trimmed.startsWith("Default Mouse Display Id:")
                        || trimmed.startsWith("Default mouse display id:")) {
                    int parsed = parseTrailingInt(trimmed);
                    if (parsed >= 0) defaultMouseDisplayId = parsed;
                    continue;
                }
                if (trimmed.equals("MousePointerControllers:")
                        || trimmed.equals("Mouse Pointers by Display:")
                        || trimmed.equals("Mouse pointers:")) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, true);
                    curDisplayId = -1;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    section = Section.CHOREOGRAPHER_MOUSE_LIST;
                    inSpotControllers = false;
                    continue;
                }
                if (trimmed.startsWith("TouchPointerControllers:")
                        || trimmed.startsWith("StylusPointerControllers:")
                        || trimmed.startsWith("DrawingTabletPointerControllers:")
                        || trimmed.startsWith("Touch pointers:")
                        || trimmed.startsWith("Stylus pointers:")) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, true);
                    curDisplayId = -1;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    section = Section.CHOREOGRAPHER_NON_MOUSE;
                    inSpotControllers = false;
                    continue;
                }
                if (section != Section.CHOREOGRAPHER_MOUSE_LIST) {
                    continue;
                }
            }

            // Inside CHOREOGRAPHER_MOUSE_LIST or LEGACY_POINTER_CONTROLLER
            if (trimmed.startsWith("Spot Controllers:") || trimmed.startsWith("SpotControllers:")) {
                inSpotControllers = true;
                continue;
            }
            if (trimmed.startsWith("Cursor Controller:")
                    || trimmed.startsWith("Mouse Cursor Controller:")
                    || trimmed.startsWith("MouseCursorController:")) {
                inSpotControllers = false;
                continue;
            }

            // Detect new per-display entry inside MousePointerControllers: e.g. "0 : PointerController:" or "DisplayId: 2 : PointerController:"
            if (section == Section.CHOREOGRAPHER_MOUSE_LIST) {
                int entryDisp = parseChoreographerEntryDisplayId(trimmed);
                if (entryDisp >= 0) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, true);
                    curDisplayId = entryDisp;
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                    curExplicitSpotOnly = false;
                    inSpotControllers = false;
                    continue;
                }
            }

            if (inSpotControllers) continue;

            if (trimmed.startsWith("Presentation:")) {
                String val = trimmed.substring("Presentation:".length()).trim().toUpperCase(Locale.ROOT);
                curExplicitSpotOnly = "SPOT".equals(val);
                continue;
            }

            int dispFromLine = parseDisplayIdLine(trimmed);
            if (dispFromLine >= 0) {
                if (curDisplayId >= 0 && curDisplayId != dispFromLine && Float.isFinite(curX) && Float.isFinite(curY)) {
                    flushEntry(mouseMap, curDisplayId, curX, curY, curW, curH, curExplicitSpotOnly, sawChoreographer);
                    curX = Float.NaN;
                    curY = Float.NaN;
                    curW = 0;
                    curH = 0;
                }
                curDisplayId = dispFromLine;
                continue;
            }

            // Display dimensions if present
            if (trimmed.contains("displayWidth=") && trimmed.contains("displayHeight=")) {
                int w = parseIntAfter(trimmed, "displayWidth=");
                int h = parseIntAfter(trimmed, "displayHeight=");
                if (w > 0 && h > 0) {
                    curW = w;
                    curH = h;
                }
            } else if (trimmed.contains("Width=") && trimmed.contains("Height=")
                    && (curDisplayId < 0 || trimmed.contains("id=" + curDisplayId))) {
                int w = parseIntAfter(trimmed, "Width=");
                int h = parseIntAfter(trimmed, "Height=");
                if (w > 0 && h > 0) {
                    curW = w;
                    curH = h;
                }
            }

            // Coordinate extraction (supports all AOSP 11–17 formats)
            float[] xy = parseCoordinatePair(trimmed);
            if (xy != null) {
                curX = xy[0];
                curY = xy[1];
                continue;
            }
            float singleX = parseSingleAxis(trimmed, "pointerX", "PointerX", "mPointerX");
            if (Float.isFinite(singleX)) curX = singleX;
            float singleY = parseSingleAxis(trimmed, "pointerY", "PointerY", "mPointerY");
            if (Float.isFinite(singleY)) curY = singleY;
        }

        // Flush any trailing entry (falling back to defaultMouseDisplayId if displayId was omitted).
        int finalDisp = (curDisplayId >= 0) ? curDisplayId : defaultMouseDisplayId;
        flushEntry(mouseMap, finalDisp, curX, curY, curW, curH, curExplicitSpotOnly, sawChoreographer);
        return new Snapshot(defaultMouseDisplayId, mouseMap);
    }

    private static void flushEntry(
            Map<Integer, PointerPosition> mouseMap,
            int displayId,
            float x,
            float y,
            int w,
            int h,
            boolean explicitSpotOnly,
            boolean fromChoreographer) {
        if (displayId < 0 || !Float.isFinite(x) || !Float.isFinite(y)) return;
        if (!fromChoreographer && explicitSpotOnly) return;
        mouseMap.put(displayId, new PointerPosition(displayId, x, y, w, h));
    }

    private static int parseChoreographerEntryDisplayId(String trimmed) {
        // Formats:
        // "0 : PointerController:"
        // "2 : ..."
        // "DisplayId: 0 : PointerController:"
        // "display 2 : ..."
        int colon = trimmed.indexOf(" : ");
        if (colon > 0) {
            String left = trimmed.substring(0, colon).trim();
            if (left.startsWith("DisplayId:")) {
                return parseTrailingInt(left);
            }
            if (left.startsWith("display ") || left.startsWith("Display ")) {
                return parseTrailingInt(left);
            }
            return parsePureNonNegativeInt(left);
        }
        return -1;
    }

    private static int parseDisplayIdLine(String trimmed) {
        if (trimmed.startsWith("Pointer Display ID:")) {
            return parseTrailingInt(trimmed);
        }
        if (trimmed.startsWith("DisplayId:") && !trimmed.contains(" : ")) {
            return parseTrailingInt(trimmed);
        }
        if (trimmed.startsWith("Display ID:")) {
            return parseTrailingInt(trimmed);
        }
        if (trimmed.startsWith("displayId=")) {
            return parseIntAfter(trimmed, "displayId=");
        }
        return -1;
    }

    static float[] parseCoordinatePair(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        // Format 1: "Position: [110.0, 220.0]" or "Position: (110.0, 220.0)" or "position=(110.0, 220.0)"
        if (lower.startsWith("position:")
                || lower.startsWith("position=")
                || lower.startsWith("mposition=")
                || lower.startsWith("cursorposition:")
                || lower.startsWith("cursorposition=")
                || lower.startsWith("pointerposition:")
                || lower.startsWith("pointerposition=")) {
            float[] bracket = parseBracketOrParenPair(trimmed);
            if (bracket != null) return bracket;
            // Format 2: "Position: x=512.00, y=384.00"
            float x = parseFloatAfterKey(trimmed, "x=");
            float y = parseFloatAfterKey(trimmed, "y=");
            if (Float.isFinite(x) && Float.isFinite(y)) return new float[]{x, y};
        }
        // Format 3: "mLocked.pointerX=110.0, mLocked.pointerY=220.0" or "pointerX=110.0, pointerY=220.0"
        if (lower.contains("pointerx=") && lower.contains("pointery=")) {
            float x = parseFloatAfterKeyIgnoreCase(trimmed, "pointerx=");
            float y = parseFloatAfterKeyIgnoreCase(trimmed, "pointery=");
            if (Float.isFinite(x) && Float.isFinite(y)) return new float[]{x, y};
        }
        return null;
    }

    private static float[] parseBracketOrParenPair(String s) {
        int open = s.indexOf('[');
        int close = (open >= 0) ? s.indexOf(']', open + 1) : -1;
        if (open < 0 || close < 0) {
            open = s.indexOf('(');
            close = (open >= 0) ? s.indexOf(')', open + 1) : -1;
        }
        if (open < 0 || close <= open + 1) return null;
        String inside = s.substring(open + 1, close);
        int comma = inside.indexOf(',');
        if (comma <= 0 || comma + 1 >= inside.length()) return null;
        float x = parseLeadingFloat(inside.substring(0, comma).trim());
        float y = parseLeadingFloat(inside.substring(comma + 1).trim());
        if (!Float.isFinite(x) || !Float.isFinite(y)) return null;
        return new float[]{x, y};
    }

    private static float parseSingleAxis(String trimmed, String... keys) {
        for (String key : keys) {
            if (trimmed.startsWith(key + ":") || trimmed.startsWith(key + "=")) {
                return parseLeadingFloat(trimmed.substring(key.length() + 1).trim());
            }
        }
        return Float.NaN;
    }

    private static float parseFloatAfterKey(String s, String key) {
        int idx = s.indexOf(key);
        if (idx < 0) return Float.NaN;
        return parseLeadingFloat(s.substring(idx + key.length()).trim());
    }

    private static float parseFloatAfterKeyIgnoreCase(String s, String lowerKey) {
        int idx = s.toLowerCase(Locale.ROOT).indexOf(lowerKey);
        if (idx < 0) return Float.NaN;
        return parseLeadingFloat(s.substring(idx + lowerKey.length()).trim());
    }

    private static float parseLeadingFloat(String s) {
        if (s == null || s.isEmpty()) return Float.NaN;
        int end = 0;
        if (s.charAt(0) == '-' || s.charAt(0) == '+') end++;
        boolean sawDigit = false;
        boolean sawDot = false;
        while (end < s.length()) {
            char c = s.charAt(end);
            if (c >= '0' && c <= '9') {
                sawDigit = true;
                end++;
            } else if (c == '.' && !sawDot) {
                sawDot = true;
                end++;
            } else {
                break;
            }
        }
        if (!sawDigit) return Float.NaN;
        try {
            return Float.parseFloat(s.substring(0, end));
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private static int parseIntAfter(String s, String key) {
        int idx = s.indexOf(key);
        if (idx < 0) return -1;
        return parseLeadingInt(s.substring(idx + key.length()).trim());
    }

    private static int parseTrailingInt(String s) {
        int idx = s.lastIndexOf(':');
        String tail = (idx >= 0) ? s.substring(idx + 1).trim() : s.trim();
        int sp = tail.lastIndexOf(' ');
        if (sp >= 0) tail = tail.substring(sp + 1).trim();
        return parseLeadingInt(tail);
    }

    private static int parseLeadingInt(String s) {
        if (s == null || s.isEmpty()) return -1;
        int end = 0;
        if (s.charAt(0) == '-') end++;
        int startDigits = end;
        while (end < s.length() && s.charAt(end) >= '0' && s.charAt(end) <= '9') end++;
        if (end == startDigits) return -1;
        try {
            return Integer.parseInt(s.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int parsePureNonNegativeInt(String s) {
        if (s == null || s.isEmpty()) return -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
