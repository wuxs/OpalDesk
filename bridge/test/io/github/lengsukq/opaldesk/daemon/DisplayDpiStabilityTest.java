package io.github.lengsukq.opaldesk.daemon;

import io.github.lengsukq.opaldesk.daemon.DisplayGeometryUtil.IntRect;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DisplayDpiStabilityTest {
    @Test
    public void tabletWorkspaceHasStableDensityWithRoomForChromeAndModerateScale() {
        // Reproduce 3040x1904 @ 440dpi; maximized content 2876x1706.
        IntRect max = new IntRect(0, 0, 2876, 1805);
        int base = DisplayGeometryUtil.resolveResponsiveWorkspaceDpi(3040, 1904, 440, max);
        assertEquals(341, base);
        int[] window = DisplayGeometryUtil.resolveWindowBufferSpec(max, 440, false,
                125, 440, 0,
                DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X, base);
        int[] full = DisplayGeometryUtil.resolveWindowBufferSpec(new IntRect(0, 0, 3040, 1904),
                440, true, 125, 440, 0,
                DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X, base);
        assertEquals(426, window[2]);
        assertEquals(window[2], full[2]);
        assertTrue(Math.min(window[0], window[1]) * 160L >= 640L * window[2]);
        assertEquals(440, DisplayGeometryUtil.resolveResponsiveWorkspaceDpi(2400, 1080, 440, max));
        assertEquals(440, DisplayGeometryUtil.resolveResponsiveWorkspaceDpi(1904, 3040, 440, max));
    }
    @Test
    public void responsiveDensityDependsOnCanvasAndScaleNotWindowSize() {
        for (int[] wh : new int[][]{{480, 700}, {1080, 700}, {1920, 1080}}) {
            IntRect frame = new IntRect(0, 0, wh[0], wh[1]);
            int[] nativeSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                    frame, 240, false, 80, 560, 0,
                    DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X);
            assertEquals(192, nativeSpec[2]);
            int[] compatSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                    frame, 240, false, 80, 560, 0,
                    DisplayGeometryUtil.WINDOW_SUPERSAMPLE_COMPAT);
            float nativeDp = nativeSpec[0] * 160f / nativeSpec[2];
            float compatDp = compatSpec[0] * 160f / compatSpec[2];
            assertEquals("Supersampling must preserve logical width", nativeDp, compatDp, 4f);
        }
    }

    @Test
    public void advancedAbsoluteDpiOverrideRemainsExactForCompatibility() {
        IntRect frame = new IntRect(0, 0, 640, 840);
        int[] nativeSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                frame, 240, false, 100, 560, 200,
                DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X);
        int[] compatSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                frame, 240, false, 100, 560, 200,
                DisplayGeometryUtil.WINDOW_SUPERSAMPLE_COMPAT);
        assertEquals(200, nativeSpec[2]);
        assertEquals(200, compatSpec[2]);
        assertEquals(nativeSpec[0], compatSpec[0]);
        assertEquals(nativeSpec[1], compatSpec[1]);
    }
    @Test
    public void resizingRecomputesBufferAndDensityTogether() {
        IntRect small = new IntRect(0, 0, 480, 700);
        IntRect large = new IntRect(0, 0, 1920, 1200);
        for (IntRect frame : new IntRect[]{small, large}) {
            int[] nativeSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                    frame, 240, false, 100, 560, 0,
                    DisplayGeometryUtil.WINDOW_SUPERSAMPLE_NATIVE_1X);
            int[] compatSpec = DisplayGeometryUtil.resolveWindowBufferSpec(
                    frame, 240, false, 100, 560, 0,
                    DisplayGeometryUtil.WINDOW_SUPERSAMPLE_COMPAT);
            assertEquals(240, nativeSpec[2]);
            assertEquals(nativeSpec[0] * 160f / nativeSpec[2],
                    compatSpec[0] * 160f / compatSpec[2], 4f);
            assertEquals(nativeSpec[1] * 160f / nativeSpec[2],
                    compatSpec[1] * 160f / compatSpec[2], 4f);
        }
    }
}
