package io.github.lengsukq.opaldesk.input;

/** Shared, platform-independent display geometry. No output or transport policy. */
public final class DisplayGeometryCore {
    public static final float ANISOTROPY_DPI_RATIO_THRESHOLD = 1.05f;
    private static final int MIRROR_COLLAPSE_SIZE_TOLERANCE_PX = 4;
    private static final float MIRROR_COLLAPSE_ASPECT_DIFF_THRESHOLD = 0.20f;

    private DisplayGeometryCore() {}

    /** Atomically published stream dimensions; clients use one instance per input event. */
    public static final class FrameSize {
        public final int width, height;
        public FrameSize(int width, int height) {
            this.width = Math.max(2, width);
            this.height = Math.max(2, height);
        }
        public float mapX(float x, int viewWidth) {
            return RectInputMatrix.mapAxis(x, 0f, viewWidth, 0f, width);
        }
        public float mapY(float y, int viewHeight) {
            return RectInputMatrix.mapAxis(y, 0f, viewHeight, 0f, height);
        }
    }

    /** Fit a video rectangle inside a viewport; retain caller-specific aspect limits. */
    public static int[] fitContainedSize(int viewWidth, int viewHeight, int videoWidth,
            int videoHeight, float minAspect, float maxAspect) {
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return new int[]{0, 0};
        float aspect = Math.max(minAspect, Math.min(maxAspect, (float) videoWidth / videoHeight));
        Viewport viewport = containViewport(viewWidth, viewHeight, aspect);
        return new int[]{
                Math.max(1, Math.min(viewWidth, Math.max(2, Math.round(viewport.width)))),
                Math.max(1, Math.min(viewHeight, Math.max(2, Math.round(viewport.height))))};
    }

    public static final class Viewport {
        public final float left, top, width, height;
        private Viewport(float left, float top, float width, float height) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
        }
        public float mapX(float x, int frameWidth) {
            return RectInputMatrix.mapAxis(x, left, width, 0f, frameWidth);
        }
        public float mapY(float y, int frameHeight) {
            return RectInputMatrix.mapAxis(y, top, height, 0f, frameHeight);
        }
    }

    /** Centered, aspect-fit content rectangle in logical view coordinates. */
    public static Viewport containViewport(float viewWidth, float viewHeight, float contentAspect) {
        if (!Float.isFinite(viewWidth) || !Float.isFinite(viewHeight) || !Float.isFinite(contentAspect)
                || viewWidth <= 0 || viewHeight <= 0 || contentAspect <= 0) return new Viewport(0, 0, 0, 0);
        float w = viewWidth, h = viewHeight;
        if (contentAspect > viewWidth / viewHeight) h = viewWidth / contentAspect;
        else w = viewHeight * contentAspect;
        return new Viewport((viewWidth - w) * .5f, (viewHeight - h) * .5f, w, h);
    }

    public static boolean matchesDimensionsIgnoringRotation(int w1, int h1, int w2, int h2) {
        return w1 > 0 && h1 > 0 && w2 > 0 && h2 > 0
                && ((w1 == w2 && h1 == h2) || (w1 == h2 && h1 == w2));
    }

    public static boolean isAnisotropicPixelDensity(float xDpi, float yDpi) {
        if (!Float.isFinite(xDpi) || !Float.isFinite(yDpi) || xDpi < 20f || yDpi < 20f) return false;
        return Math.max(xDpi, yDpi) / Math.min(xDpi, yDpi) > ANISOTROPY_DPI_RATIO_THRESHOLD;
    }

    public static boolean isMirroredPrimaryDisplayCollapse(
            int nativeW, int nativeH, int logicalW, int logicalH, int primaryW, int primaryH) {
        if (nativeW < 320 || nativeH < 320 || logicalW < 320 || logicalH < 320
                || primaryW < 320 || primaryH < 320) return false;
        if (!sameSize(logicalW, logicalH, primaryW, primaryH)) return false;
        if (sameSize(nativeW, nativeH, primaryW, primaryH)) return false;
        if ((nativeW >= nativeH) != (logicalW >= logicalH)) return true;
        float nativeAspect = (float) nativeW / nativeH;
        float logicalAspect = (float) logicalW / logicalH;
        return Math.abs(nativeAspect - logicalAspect) / Math.max(nativeAspect, logicalAspect)
                >= MIRROR_COLLAPSE_ASPECT_DIFF_THRESHOLD;
    }

    private static boolean sameSize(int w1, int h1, int w2, int h2) {
        return Math.abs(w1 - w2) <= MIRROR_COLLAPSE_SIZE_TOLERANCE_PX
                && Math.abs(h1 - h2) <= MIRROR_COLLAPSE_SIZE_TOLERANCE_PX;
    }

    /** Resolve logical dimensions without mistaking a collapsed mirror size for the external mode. */
    public static int[] resolveEffectiveDisplaySize(
            int modeW, int modeH, int realW, int realH, int primaryW, int primaryH) {
        if (isMirroredPrimaryDisplayCollapse(modeW, modeH, realW, realH, primaryW, primaryH)) {
            return new int[]{modeW, modeH};
        }
        if (realW >= 320 && realH >= 320) return new int[]{realW, realH};
        if (modeW >= 320 && modeH >= 320) return new int[]{modeW, modeH};
        return new int[]{1920, 1080};
    }

    /** Rotation index used by Android and the existing OpalCast protocol. */
    public static int normalizeQuarterTurns(int rotation) {
        return ((rotation % 4) + 4) % 4;
    }

    /** User setting is strict; do not silently round an unsupported degree value. */
    public static int sanitizeRotationDegrees(int degrees) {
        return degrees == 0 || degrees == 90 || degrees == 180 || degrees == 270 ? degrees : 0;
    }
}
