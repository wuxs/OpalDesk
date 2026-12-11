package io.github.lengsukq.opaldesk.daemon.input;

import android.view.MotionEvent;

/** Finite bounds for optional stylus axis data from the helper. */
final class PenAxes {
    private PenAxes() {}
    static float sanitize(float value, float min, float max) {
        return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : 0f;
    }
    static boolean validHistory(long[] times, float[] samples, int count, long down, long event) {
        if (times == null || samples == null || times.length < 1 || times.length > 16
                || count < 1 || count > 10 || samples.length != times.length * count * 6) return false;
        long previous = down - 1;
        for (long time : times) {
            if (time <= previous || time >= event) return false;
            previous = time;
        }
        return true;
    }
    static MotionEvent.PointerCoords[] historyFrame(MotionEvent.PointerCoords[] current,
            MotionEvent.PointerProperties[] props, float[] data, int frame, int width, int height) {
        MotionEvent.PointerCoords[] result = new MotionEvent.PointerCoords[current.length];
        for (int i = 0; i < current.length; i++) {
            int base = (frame * current.length + i) * 6;
            MotionEvent.PointerCoords c = new MotionEvent.PointerCoords(current[i]);
            c.x = sanitize(data[base], 0f, Math.max(0, width - 1));
            c.y = sanitize(data[base + 1], 0f, Math.max(0, height - 1));
            c.pressure = sanitize(data[base + 2], 0f, Float.MAX_VALUE);
            if (props[i].toolType == MotionEvent.TOOL_TYPE_STYLUS || props[i].toolType == MotionEvent.TOOL_TYPE_ERASER) {
                c.orientation = sanitize(data[base + 3], -(float)Math.PI, (float)Math.PI);
                c.setAxisValue(MotionEvent.AXIS_TILT, sanitize(data[base + 4], 0f, (float)Math.PI / 2));
                c.setAxisValue(MotionEvent.AXIS_DISTANCE, sanitize(data[base + 5], 0f, Float.MAX_VALUE));
            }
            result[i] = c;
        }
        return result;
    }
}
