package io.github.lengsukq.opaldesk.daemon.input;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static io.github.lengsukq.opaldesk.daemon.input.DaemonMouseEdgePolicy.*;

/** 从现有触控板 evdev 流识别恰好三指的同向滑动；不接管设备。 */
public final class ThreeFingerSwipeRecognizer {
    public enum Action { LEFT, RIGHT, HOME, RECENTS, SCREENSHOT }

    private static final int SLOTS = 32;
    private static final float MIN_TRAVEL = 42f;
    private static final float MIN_FINGER_TRAVEL = 20f;
    private static final float DIRECTION_RATIO = 1.5f;
    private static final float STILL_SLOP = 4f;
    private static final long HOLD_MS = 350L;
    private static final long MAX_GESTURE_MS = 2500L;

    private final int divX, divY;
    private final int[] ids = new int[SLOTS];
    private final float[] x = new float[SLOTS], y = new float[SLOTS];
    private final float[] startX = new float[SLOTS], startY = new float[SLOTS];
    private int slot;
    private int mask, knownX, knownY, trackingMask;
    private boolean blocked, lifting, awaitingCleanRelease = true, requireExplicitRelease;
    private long startedAt, lastMovedAt;
    private float lastDx, lastDy;
    private Action pending;

    public ThreeFingerSwipeRecognizer(int divX, int divY) {
        this.divX = Math.max(1, divX);
        this.divY = Math.max(1, divY);
        Arrays.fill(ids, -1);
    }

    public boolean isTracking() { return trackingMask != 0; }

    public Action feedRaw64(byte[] bytes, int offset, long now) {
        if (offset < 0 || offset + INPUT_EVENT_SIZE_64 > bytes.length) return null;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        return feed(b.getShort(offset + 16) & 0xffff, b.getShort(offset + 18) & 0xffff,
                b.getInt(offset + 20), now);
    }

    public Action feed(int type, int code, int value, long now) {
        if (type == EV_SYN && code == SYN_DROPPED) {
            // 丢帧后等待明确的全部抬指，不把未知的槽位状态当成新手势。
            reset(); mask = knownX = knownY = 0; awaitingCleanRelease = requireExplicitRelease = true;
            Arrays.fill(ids, -1);
            return null;
        }
        if (type == EV_KEY) {
            if (code == BTN_TOUCH && value == 0) {
                mask = knownX = knownY = 0;
                Arrays.fill(ids, -1);
                awaitingCleanRelease = requireExplicitRelease = false;
            } else if (code == BTN_TOUCH && value == 1 && !requireExplicitRelease) {
                // 明确的新接触序列允许识别连接后的首次手势。
                awaitingCleanRelease = false;
            } else if (value != 0 && ((code >= BTN_MOUSE_FIRST && code <= BTN_MOUSE_LAST)
                    || code == BTN_TOOL_QUADTAP || code == BTN_TOOL_QUINTTAP)) {
                blocked = true;
            }
        } else if (type == EV_ABS) {
            if (code == ABS_MT_SLOT) { slot = value; return null; }
            if (slot < 0 || slot >= SLOTS) { blocked = true; return null; }
            int bit = 1 << slot;
            if (code == ABS_MT_TRACKING_ID) {
                if (value >= 0 && ids[slot] != value) {
                    if (trackingMask != 0) blocked = true;
                    ids[slot] = value; mask |= bit; knownX &= ~bit; knownY &= ~bit;
                } else if (value < 0) {
                    ids[slot] = -1; mask &= ~bit; knownX &= ~bit; knownY &= ~bit;
                }
            } else if (code == ABS_MT_POSITION_X) {
                x[slot] = value / (float) divX; knownX |= bit;
            } else if (code == ABS_MT_POSITION_Y) {
                y[slot] = value / (float) divY; knownY |= bit;
            }
        } else if (type == EV_SYN && code == SYN_REPORT) {
            return frame(now);
        }
        return null;
    }

    private Action frame(long now) {
        int count = Integer.bitCount(mask);
        if (awaitingCleanRelease) {
            if (count == 0 && !requireExplicitRelease) { awaitingCleanRelease = false; reset(); }
            return null;
        }
        if (count > 3) blocked = true;
        if (trackingMask != 0 && now - startedAt > MAX_GESTURE_MS) blocked = true;
        if (trackingMask != 0 && !lifting && mask != trackingMask) {
            if ((mask & ~trackingMask) != 0) blocked = true;
            pending = blocked ? null : classify(now);
            lifting = true;
        }
        if (count == 0) {
            Action result = blocked ? null : pending;
            reset();
            return result;
        }
        if (blocked || lifting) return null;
        if (trackingMask == 0 && count == 3 && (knownX & mask) == mask && (knownY & mask) == mask) {
            trackingMask = mask;
            System.arraycopy(x, 0, startX, 0, SLOTS);
            System.arraycopy(y, 0, startY, 0, SLOTS);
            startedAt = lastMovedAt = now;
        } else if (trackingMask != 0) {
            float dx = centroidDelta(x, startX), dy = centroidDelta(y, startY);
            if (Math.hypot(dx - lastDx, dy - lastDy) >= STILL_SLOP) {
                lastDx = dx; lastDy = dy; lastMovedAt = now;
            }
        }
        return null;
    }

    private float centroidDelta(float[] current, float[] start) {
        float sum = 0;
        for (int i = 0; i < SLOTS; i++) if ((trackingMask & (1 << i)) != 0) sum += current[i] - start[i];
        return sum / 3f;
    }

    private Action classify(long now) {
        float dx = centroidDelta(x, startX), dy = centroidDelta(y, startY);
        boolean horizontal = Math.abs(dx) >= Math.abs(dy) * DIRECTION_RATIO;
        boolean vertical = Math.abs(dy) >= Math.abs(dx) * DIRECTION_RATIO;
        if (!horizontal && !vertical) return null;
        float distance = horizontal ? dx : dy;
        if (Math.abs(distance) < MIN_TRAVEL) return null;
        float sign = Math.signum(distance);
        for (int i = 0; i < SLOTS; i++) {
            if ((trackingMask & (1 << i)) == 0) continue;
            float main = horizontal ? x[i] - startX[i] : y[i] - startY[i];
            float cross = horizontal ? y[i] - startY[i] : x[i] - startX[i];
            if (main * sign < MIN_FINGER_TRAVEL || Math.abs(cross) > Math.abs(main)) return null;
        }
        if (horizontal) return dx < 0 ? Action.LEFT : Action.RIGHT;
        if (dy > 0) return Action.SCREENSHOT;
        return now - lastMovedAt >= HOLD_MS ? Action.RECENTS : Action.HOME;
    }

    private void reset() {
        trackingMask = 0; blocked = lifting = false; pending = null;
        lastDx = lastDy = 0;
    }
}
