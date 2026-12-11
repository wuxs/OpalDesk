package io.github.lengsukq.opaldesk.daemon.compositor;

/** Conservative, hysteretic soft budget; never overrides the platform hard display limit. */
public final class ResourcePressurePolicy {
    private int level;
    private int mode;
    public void setMode(int value) { if (value >= 0 && value <= 2) mode = value; }
    public int getMode() { return mode; }
    public int getLevel() { return level; }
    public int update(long availableKb, long totalKb) {
        if (availableKb < 0 || totalKb <= 0) return level;
        // Scale thresholds to the device; bound them to avoid overreacting on large RAM devices.
        long critical = Math.max(192 * 1024L, Math.min(1024 * 1024L, totalKb * 7 / 100));
        long elevated = Math.max(384 * 1024L, Math.min(2048 * 1024L, totalKb * 12 / 100));
        long recovery = Math.max(elevated + 128 * 1024L, Math.min(3072 * 1024L, totalKb * 20 / 100));
        if (availableKb < critical) level = 2;
        else if (availableKb > recovery) level = 0;
        else if (level == 2 && availableKb > critical + critical / 3) level = 1;
        else if (availableKb < elevated) level = Math.max(level, 1);
        return level;
    }
    public int softBudget(int hard) {
        if (mode == 1) return hard;
        int reduction = mode == 2 ? Math.max(1, level + 1) : level;
        return Math.min(hard, Math.max(2, hard - reduction));
    }
}
