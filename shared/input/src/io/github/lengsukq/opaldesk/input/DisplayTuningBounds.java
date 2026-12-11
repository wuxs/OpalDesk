package io.github.lengsukq.opaldesk.input;

/** Shared limits for saved display preferences and daemon geometry. */
public final class DisplayTuningBounds {
    private DisplayTuningBounds() {}
    public static final int MIN_DPI_SCALE_PERCENT = 50;
    public static final int MAX_DPI_SCALE_PERCENT = 200;
    // Tagged per-app preference: legacy absolute DPI values are 120..560.
    // Keep the existing integer IPC and profile format without conflating DPI with percent.
    private static final int APP_SCALE_TAG = 1000;

    public static int encodeAppScalePercent(int percent) {
        return APP_SCALE_TAG + clampDpiScalePercent(percent);
    }

    public static boolean isAppScalePercent(int value) {
        return value >= APP_SCALE_TAG + MIN_DPI_SCALE_PERCENT
                && value <= APP_SCALE_TAG + MAX_DPI_SCALE_PERCENT;
    }

    public static int decodeAppScalePercent(int value) {
        return isAppScalePercent(value) ? value - APP_SCALE_TAG : 100;
    }

    public static int normalizeAppDisplayPreference(int value) {
        if (isAppScalePercent(value)) return value;
        return value >= 120 && value <= 560 ? value : 0;
    }

    public static int resolveResponsiveDpi(int canvasDpi, int scalePercent) {
        int base = Math.max(120, Math.min(560, canvasDpi));
        return Math.max(120, Math.min(560, Math.round(base * clampDpiScalePercent(scalePercent) / 100f)));
    }

    public static int clampDpiScalePercent(int value) {
        return Math.max(MIN_DPI_SCALE_PERCENT, Math.min(MAX_DPI_SCALE_PERCENT, value <= 0 ? 100 : value));
    }
}
