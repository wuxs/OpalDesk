package io.github.lengsukq.opaldesk.input;

/** Immutable geometry of one applied output, not a requested encoder configuration. */
public final class DisplayGeometrySnapshot {
    public final long generation;
    public final int displayId, streamWidth, streamHeight, targetWidth, targetHeight, dpi, rotation;
    public final String uniqueId;
    public final float fps;

    public DisplayGeometrySnapshot(long generation, int displayId, String uniqueId,
            int streamWidth, int streamHeight, int targetWidth, int targetHeight,
            int dpi, int rotation, float fps) {
        this.generation = generation;
        this.displayId = displayId;
        this.uniqueId = uniqueId == null ? "" : uniqueId;
        this.streamWidth = Math.max(2, streamWidth);
        this.streamHeight = Math.max(2, streamHeight);
        this.targetWidth = Math.max(2, targetWidth);
        this.targetHeight = Math.max(2, targetHeight);
        this.dpi = dpi;
        this.rotation = DisplayGeometryCore.normalizeQuarterTurns(rotation);
        this.fps = fps;
    }

    public boolean matches(int id, String uid, int sw, int sh, int tw, int th, int dpi, int rotation, float fps) {
        return displayId == id && uniqueId.equals(uid == null ? "" : uid)
                && streamWidth == Math.max(2, sw) && streamHeight == Math.max(2, sh)
                && targetWidth == Math.max(2, tw) && targetHeight == Math.max(2, th)
                && this.dpi == dpi && this.rotation == DisplayGeometryCore.normalizeQuarterTurns(rotation)
                && Float.compare(this.fps, fps) == 0;
    }

    public float mapX(float x) { return RectInputMatrix.mapAxis(x, streamWidth, targetWidth); }
    public float mapY(float y) { return RectInputMatrix.mapAxis(y, streamHeight, targetHeight); }
}
