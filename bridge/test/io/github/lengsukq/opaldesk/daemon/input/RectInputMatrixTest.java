package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.input.RectInputMatrix;
import org.junit.Test;
import static org.junit.Assert.*;

public class RectInputMatrixTest {
    @Test public void adjacentRegionsHaveOneOwner() {
        assertFalse(RectInputMatrix.contains(100, 50, 0, 0, 100, 100));
        assertTrue(RectInputMatrix.contains(100, 50, 100, 0, 200, 100));
    }
    @Test public void highResolutionAndLetterboxCoordinatesMapToPixels() {
        assertEquals(1920f, RectInputMatrix.mapAxis(1060f, 100f, 1920f, 0f, 3840f), .01f);
        assertEquals(3839f, RectInputMatrix.mapAxis(1920f, 1920, 3840), .01f);
        assertEquals(0f, RectInputMatrix.mapAxis(Float.NaN, 1920, 3840), .01f);
    }
    @Test public void cropAndRelativeMotionUseSameScale() {
        assertEquals(200f, RectInputMatrix.mapCroppedY(0, 400, 1000, 200), .01f);
        assertEquals(600f, RectInputMatrix.mapCroppedY(200, 400, 1000, 200), .01f);
        assertEquals(999f, RectInputMatrix.mapCroppedY(400, 400, 1000, 200), .01f);
        assertEquals(-20f, RectInputMatrix.mapDelta(-10f, 400f, 800f), .01f);
    }
}
