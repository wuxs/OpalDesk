package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-JVM relative HID delta planner for pre-positioning the real system mouse cursor on a target
 * display before physical mouse rebinding.
 *
 * <p>Kept free of {@code android.*} imports so deterministic JUnit 4 tests execute on standard JVM.
 */
public final class CursorWarpPlanner {
    public static final float TOLERANCE_PX = 8.0f;
    public static final float DEFAULT_GAIN = 1.0f;
    public static final float MIN_GAIN = 0.25f;
    public static final float MAX_GAIN = 8.0f;
    public static final int MAX_HID_DELTA = 127;
    /** Smaller per-packet step keeps Android VelocityControl near its linear regime. */
    public static final int LINEAR_CHUNK_COUNTS = 24;
    /** Up to 3840 counts/step x 6 steps covers 4K displays even at minimum gain (0.25 px/count). */
    public static final int MAX_PACKETS_PER_ITERATION = 160;
    public static final int MAX_CLOSED_LOOP_ITERATIONS = 6;

    public static final class DeltaPacket {
        public final int dx;
        public final int dy;

        public DeltaPacket(int dx, int dy) {
            this.dx = Math.max(-MAX_HID_DELTA, Math.min(MAX_HID_DELTA, dx));
            this.dy = Math.max(-MAX_HID_DELTA, Math.min(MAX_HID_DELTA, dy));
        }
    }

    public static final class StepPlan {
        public final int totalCountsX;
        public final int totalCountsY;
        public final List<DeltaPacket> packets;

        public StepPlan(int totalCountsX, int totalCountsY, List<DeltaPacket> packets) {
            this.totalCountsX = totalCountsX;
            this.totalCountsY = totalCountsY;
            this.packets = packets;
        }
    }

    private CursorWarpPlanner() {}

    public static boolean isWithinTolerance(float curX, float curY, float targetX, float targetY) {
        if (!Float.isFinite(curX) || !Float.isFinite(curY)
                || !Float.isFinite(targetX) || !Float.isFinite(targetY)) {
            return false;
        }
        return Math.abs(targetX - curX) <= TOLERANCE_PX && Math.abs(targetY - curY) <= TOLERANCE_PX;
    }

    /**
     * Plans one closed-loop corrective move from {@code (curX, curY)} toward
     * {@code (targetX, targetY)} using the current {@code gainEstimate} (pixels per HID count).
     */
    public static StepPlan planClosedLoopStep(
            float curX,
            float curY,
            float targetX,
            float targetY,
            float gainEstimate) {
        float safeGain = clampGain(gainEstimate);
        float errX = targetX - curX;
        float errY = targetY - curY;
        if (!Float.isFinite(errX) || !Float.isFinite(errY)) {
            return new StepPlan(0, 0, new ArrayList<>());
        }
        float damp = (Math.max(Math.abs(errX), Math.abs(errY)) > 48f) ? 0.92f : 1.0f;
        int countsX = Math.round((errX * damp) / safeGain);
        int countsY = Math.round((errY * damp) / safeGain);
        if (countsX == 0 && Math.abs(errX) > TOLERANCE_PX) countsX = (errX > 0f) ? 1 : -1;
        if (countsY == 0 && Math.abs(errY) > TOLERANCE_PX) countsY = (errY > 0f) ? 1 : -1;

        int maxTotal = LINEAR_CHUNK_COUNTS * MAX_PACKETS_PER_ITERATION;
        countsX = clampInt(countsX, -maxTotal, maxTotal);
        countsY = clampInt(countsY, -maxTotal, maxTotal);
        return new StepPlan(countsX, countsY, splitIntoPackets(countsX, countsY, LINEAR_CHUNK_COUNTS));
    }

    /**
     * Updates the estimated pixels-per-count gain using measured cursor displacement. Ignores any
     * axis that hit a display boundary (where clamping distorts the ratio).
     */
    public static float updateGainEstimate(
            float prevGain,
            int sentCountsX,
            int sentCountsY,
            float beforeX,
            float beforeY,
            float afterX,
            float afterY,
            int displayWidth,
            int displayHeight) {
        float safePrev = clampGain(prevGain);
        float sumRatio = 0f;
        int samples = 0;

        float actualDx = afterX - beforeX;
        boolean xClamped = (displayWidth > 1)
                && (afterX <= 1.5f || afterX >= displayWidth - 2.5f);
        if (!xClamped && Math.abs(sentCountsX) >= 4 && Math.abs(actualDx) >= 2f
                && ((sentCountsX > 0) == (actualDx > 0f))) {
            sumRatio += Math.abs(actualDx) / Math.abs(sentCountsX);
            samples++;
        }

        float actualDy = afterY - beforeY;
        boolean yClamped = (displayHeight > 1)
                && (afterY <= 1.5f || afterY >= displayHeight - 2.5f);
        if (!yClamped && Math.abs(sentCountsY) >= 4 && Math.abs(actualDy) >= 2f
                && ((sentCountsY > 0) == (actualDy > 0f))) {
            sumRatio += Math.abs(actualDy) / Math.abs(sentCountsY);
            samples++;
        }

        if (samples == 0) return safePrev;
        return clampGain(sumRatio / samples);
    }

    /**
     * Single-shot pre-rebind fallback when live target cursor coordinates are unavailable on older
     * Android releases: slams purely in 1D against {@code entryEdge} (avoiding perpendicular
     * acceleration coupling) and then steps linearly to {@code (targetX, targetY)}.
     */
    public static List<DeltaPacket> planInstantEdgeEntryBurst(
            int entryEdge,
            float curX,
            float curY,
            float targetX,
            float targetY,
            int displayWidth,
            int displayHeight,
            float gainEstimate) {
        int safeW = Math.max(1, displayWidth);
        int safeH = Math.max(1, displayHeight);
        float safeGain = clampGain(gainEstimate);
        float tx = clampCoord(targetX, safeW);
        float ty = clampCoord(targetY, safeH);
        boolean hasKnownCur = Float.isFinite(curX) && Float.isFinite(curY);
        float startX = hasKnownCur ? clampCoord(curX, safeW) : (safeW * 0.5f);
        float startY = hasKnownCur ? clampCoord(curY, safeH) : (safeH * 0.5f);

        List<DeltaPacket> packets = new ArrayList<>();
        int maxBurstCounts = MAX_HID_DELTA * 20;
        int maxPerpCounts = LINEAR_CHUNK_COUNTS * MAX_PACKETS_PER_ITERATION;
        switch (entryEdge) {
            case BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT: {
                int slamDistPx = hasKnownCur ? Math.round(startX + 128f) : (safeW + 256);
                int slamCountsX = -Math.min(maxBurstCounts, Math.max(16, Math.round(slamDistPx / safeGain)));
                packets.addAll(splitIntoPackets(slamCountsX, 0, MAX_HID_DELTA));
                int insetCountsX = Math.max(0, Math.round(tx / safeGain));
                int perpCountsY = clampInt(Math.round((ty - startY) / safeGain), -maxPerpCounts, maxPerpCounts);
                if (insetCountsX != 0 || perpCountsY != 0) {
                    packets.addAll(splitIntoPackets(insetCountsX, perpCountsY, LINEAR_CHUNK_COUNTS));
                }
                return packets;
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT: {
                int slamDistPx = hasKnownCur ? Math.round((safeW - 1f - startX) + 128f) : (safeW + 256);
                int slamCountsX = Math.min(maxBurstCounts, Math.max(16, Math.round(slamDistPx / safeGain)));
                packets.addAll(splitIntoPackets(slamCountsX, 0, MAX_HID_DELTA));
                int insetCountsX = Math.max(0, Math.round((safeW - 1f - tx) / safeGain));
                int perpCountsY = clampInt(Math.round((ty - startY) / safeGain), -maxPerpCounts, maxPerpCounts);
                if (insetCountsX != 0 || perpCountsY != 0) {
                    packets.addAll(splitIntoPackets(-insetCountsX, perpCountsY, LINEAR_CHUNK_COUNTS));
                }
                return packets;
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_TOP: {
                int slamDistPx = hasKnownCur ? Math.round(startY + 128f) : (safeH + 256);
                int slamCountsY = -Math.min(maxBurstCounts, Math.max(16, Math.round(slamDistPx / safeGain)));
                packets.addAll(splitIntoPackets(0, slamCountsY, MAX_HID_DELTA));
                int insetCountsY = Math.max(0, Math.round(ty / safeGain));
                int perpCountsX = clampInt(Math.round((tx - startX) / safeGain), -maxPerpCounts, maxPerpCounts);
                if (perpCountsX != 0 || insetCountsY != 0) {
                    packets.addAll(splitIntoPackets(perpCountsX, insetCountsY, LINEAR_CHUNK_COUNTS));
                }
                return packets;
            }
            case BridgeProtocol.MOUSE_ENTRY_EDGE_BOTTOM: {
                int slamDistPx = hasKnownCur ? Math.round((safeH - 1f - startY) + 128f) : (safeH + 256);
                int slamCountsY = Math.min(maxBurstCounts, Math.max(16, Math.round(slamDistPx / safeGain)));
                packets.addAll(splitIntoPackets(0, slamCountsY, MAX_HID_DELTA));
                int insetCountsY = Math.max(0, Math.round((safeH - 1f - ty) / safeGain));
                int perpCountsX = clampInt(Math.round((tx - startX) / safeGain), -maxPerpCounts, maxPerpCounts);
                if (perpCountsX != 0 || insetCountsY != 0) {
                    packets.addAll(splitIntoPackets(perpCountsX, -insetCountsY, LINEAR_CHUNK_COUNTS));
                }
                return packets;
            }
            default:
                return packets;
        }
    }

    public static List<DeltaPacket> splitIntoPackets(int totalDx, int totalDy, int maxChunk) {
        int chunk = Math.max(1, Math.min(MAX_HID_DELTA, maxChunk));
        List<DeltaPacket> out = new ArrayList<>();
        int remX = totalDx;
        int remY = totalDy;
        while (remX != 0 || remY != 0) {
            int stepX = clampStep(remX, chunk);
            int stepY = clampStep(remY, chunk);
            out.add(new DeltaPacket(stepX, stepY));
            remX -= stepX;
            remY -= stepY;
        }
        return out;
    }

    private static int clampStep(int rem, int maxChunk) {
        if (rem > maxChunk) return maxChunk;
        if (rem < -maxChunk) return -maxChunk;
        return rem;
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float clampGain(float g) {
        if (!Float.isFinite(g) || g <= 0f) return DEFAULT_GAIN;
        return Math.max(MIN_GAIN, Math.min(MAX_GAIN, g));
    }

    private static float clampCoord(float c, int dim) {
        if (!Float.isFinite(c)) return dim * 0.5f;
        return Math.max(0f, Math.min(dim - 1f, c));
    }
}
