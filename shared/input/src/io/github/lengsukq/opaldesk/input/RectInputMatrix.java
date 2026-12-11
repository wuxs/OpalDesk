package io.github.lengsukq.opaldesk.input;

/**
 * Platform-independent rectangular input transform. Touch, stylus and mouse use
 * the same source viewport -> target pixel mapping; keyboard uses the selected
 * target's identity rather than coordinates. No platform event classes here.
 */
public final class RectInputMatrix {
    private RectInputMatrix() {}

    /** Clamp the pointer hotspot to the actual half-open pixel bounds. */
    public static float clampCursorAxis(float value, int size) {
        if (!Float.isFinite(value)) return 0f;
        return Math.min(Math.max(0f, size - 1f), Math.max(0f, value));
    }

    /** A half-open source rectangle avoids two adjacent targets owning one edge. */
    public static boolean contains(float x, float y, float left, float top, float right, float bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    /** Inverse affine transform of a stretched or cropped rendered viewport. */
    public static float mapAxis(float value, float sourceStart, float sourceSize,
                                float targetStart, float targetSize) {
        if (!Float.isFinite(value) || !Float.isFinite(sourceStart) || !Float.isFinite(sourceSize)
                || !Float.isFinite(targetStart) || !Float.isFinite(targetSize)
                || sourceSize <= 0f || targetSize <= 1f) return targetStart;
        float mapped = targetStart + (value - sourceStart) * (targetSize / sourceSize);
        return Math.max(targetStart, Math.min(targetStart + targetSize - 1f, mapped));
    }

    public static float mapAxis(float value, int sourceSize, int targetSize) {
        if (sourceSize <= 1 || targetSize <= 1) return 0f;
        return mapAxis(value, 0f, sourceSize, 0f, targetSize);
    }

    public static int validTopCrop(int crop, int targetHeight) {
        return crop > 0 && crop < targetHeight - 2 ? crop : 0;
    }

    public static float mapCroppedY(float y, int viewHeight, int targetHeight, int cropTop) {
        int crop = validTopCrop(cropTop, targetHeight);
        if (crop == 0) return mapAxis(y, viewHeight, targetHeight);
        return mapAxis(y, 0f, Math.max(1, viewHeight), crop, targetHeight - crop);
    }

    /** Absolute and relative coordinates use different transforms: no offset for deltas. */
    public static float mapDelta(float delta, float sourceSize, float targetSize) {
        if (!Float.isFinite(delta) || !Float.isFinite(sourceSize) || !Float.isFinite(targetSize)
                || sourceSize <= 0f || targetSize <= 0f) return 0f;
        return delta * (targetSize / sourceSize);
    }
}
