package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.input.DisplayGeometryCore;
import io.github.lengsukq.opaldesk.input.RectInputMatrix;
import org.junit.Test;
import static org.junit.Assert.*;

public class DisplayGeometryCoreTest {
    @Test public void sharedViewportVectors() throws Exception {
        try (var stream = getClass().getResourceAsStream("/display-viewport.tsv")) {
            assertNotNull(stream);
            try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("#") || line.isBlank()) continue;
                    String[] v = line.trim().split("\\s+");
                    int sw = Integer.parseInt(v[2]), sh = Integer.parseInt(v[3]);
                    var rect = DisplayGeometryCore.containViewport(Float.parseFloat(v[0]),
                            Float.parseFloat(v[1]), (float) sw / sh);
                    assertEquals(line, Float.parseFloat(v[6]), rect.mapX(Float.parseFloat(v[4]), sw), .01f);
                    assertEquals(line, Float.parseFloat(v[7]), rect.mapY(Float.parseFloat(v[5]), sh), .01f);
                }
            }
        }
    }
    @Test public void fitContains4kPortraitAndLetterboxedFrames() {
        assertArrayEquals(new int[]{1920, 1080}, DisplayGeometryCore.fitContainedSize(1920, 1200, 3840, 2160, .35f, 3f));
        assertArrayEquals(new int[]{450, 800}, DisplayGeometryCore.fitContainedSize(1600, 800, 1080, 1920, .35f, 3f));
        assertArrayEquals(new int[]{1, 1}, DisplayGeometryCore.fitContainedSize(1, 1, 1920, 1080, .35f, 3f));
        DisplayGeometryCore.FrameSize frame = new DisplayGeometryCore.FrameSize(3840, 2160);
        assertEquals(1920f, frame.mapX(960, 1920), .001f);
        assertEquals(1080f, frame.mapY(540, 1080), .001f);
        assertEquals(3839f, frame.mapX(1920, 1920), .001f);
    }
    @Test public void nativeAndRotatedSizeAreEquivalent() {
        assertTrue(DisplayGeometryCore.matchesDimensionsIgnoringRotation(3840, 2160, 2160, 3840));
        assertFalse(DisplayGeometryCore.matchesDimensionsIgnoringRotation(0, 0, 0, 0));
        assertEquals(3, DisplayGeometryCore.normalizeQuarterTurns(-1));
        assertEquals(0, DisplayGeometryCore.sanitizeRotationDegrees(45));
        assertEquals(270, DisplayGeometryCore.sanitizeRotationDegrees(270));
    }

    @Test public void externalGeometryKeepsIntentionalOverrideAndCorrectsMirrorCollapse() {
        assertArrayEquals(new int[]{2048, 1536}, DisplayGeometryCore.resolveEffectiveDisplaySize(
                2048, 1536, 1200, 2608, 1200, 2608));
        assertArrayEquals(new int[]{1920, 1080}, DisplayGeometryCore.resolveEffectiveDisplaySize(
                2048, 1536, 1920, 1080, 1200, 2608));
        assertArrayEquals(new int[]{2160, 3840}, DisplayGeometryCore.resolveEffectiveDisplaySize(
                3840, 2160, 2160, 3840, 0, 0));
        assertArrayEquals(new int[]{1920, 1080}, DisplayGeometryCore.resolveEffectiveDisplaySize(0, 0, 0, 0, 0, 0));
    }

    @Test public void invalidDensityAndCursorSamplesAreSafe() {
        assertFalse(DisplayGeometryCore.isAnisotropicPixelDensity(Float.NaN, 300));
        assertFalse(DisplayGeometryCore.isAnisotropicPixelDensity(19, 300));
        assertTrue(DisplayGeometryCore.isAnisotropicPixelDensity(300, 330));
        assertEquals(3839f, RectInputMatrix.clampCursorAxis(5000f, 3840), 0f);
        assertEquals(0f, RectInputMatrix.clampCursorAxis(Float.NaN, 3840), 0f);
        assertEquals(0f, RectInputMatrix.clampCursorAxis(5f, 1), 0f);
        assertEquals(0f, RectInputMatrix.clampCursorAxis(5f, 0), 0f);
    }
}
