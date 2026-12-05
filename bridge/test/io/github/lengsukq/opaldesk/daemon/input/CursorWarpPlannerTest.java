package io.github.lengsukq.opaldesk.daemon.input;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CursorWarpPlannerTest {

    @Test
    public void closedLoopConvergesUnderArbitraryPointerSpeedGain() {
        // Simulate OEM pointer speed gain = 2.4 px/count starting from far right (1910, 540)
        // pre-positioning to left entry edge (10, 540) on 1920x1080 display before physical rebind.
        float trueGain = 2.4f;
        float curX = 1910f;
        float curY = 540f;
        float targetX = 10f;
        float targetY = 540f;
        float estGain = CursorWarpPlanner.DEFAULT_GAIN;

        for (int iter = 0; iter < CursorWarpPlanner.MAX_CLOSED_LOOP_ITERATIONS; iter++) {
            if (CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY)) break;
            CursorWarpPlanner.StepPlan plan = CursorWarpPlanner.planClosedLoopStep(
                    curX, curY, targetX, targetY, estGain);
            assertFalse(plan.packets.isEmpty());
            for (CursorWarpPlanner.DeltaPacket p : plan.packets) {
                assertTrue(p.dx >= -CursorWarpPlanner.MAX_HID_DELTA && p.dx <= CursorWarpPlanner.MAX_HID_DELTA);
                assertTrue(p.dy >= -CursorWarpPlanner.MAX_HID_DELTA && p.dy <= CursorWarpPlanner.MAX_HID_DELTA);
            }
            float beforeX = curX;
            float beforeY = curY;
            curX = Math.max(0f, Math.min(1919f, curX + plan.totalCountsX * trueGain));
            curY = Math.max(0f, Math.min(1079f, curY + plan.totalCountsY * trueGain));
            estGain = CursorWarpPlanner.updateGainEstimate(
                    estGain, plan.totalCountsX, plan.totalCountsY,
                    beforeX, beforeY, curX, curY, 1920, 1080);
        }

        assertTrue("Closed loop must converge within tolerance; finalX=" + curX,
                CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY));
    }

    @Test
    public void closedLoopConvergesAcross4KDisplayAtMinimumPointerGain() {
        // 4K display (3840x2160) with minimum pointer gain = 0.25 px/count spanning almost full width
        float trueGain = CursorWarpPlanner.MIN_GAIN;
        float curX = 3830f;
        float curY = 2100f;
        float targetX = 10f;
        float targetY = 100f;
        float estGain = CursorWarpPlanner.DEFAULT_GAIN;

        for (int iter = 0; iter < CursorWarpPlanner.MAX_CLOSED_LOOP_ITERATIONS; iter++) {
            if (CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY)) break;
            CursorWarpPlanner.StepPlan plan = CursorWarpPlanner.planClosedLoopStep(
                    curX, curY, targetX, targetY, estGain);
            assertFalse(plan.packets.isEmpty());
            float beforeX = curX;
            float beforeY = curY;
            curX = Math.max(0f, Math.min(3839f, curX + plan.totalCountsX * trueGain));
            curY = Math.max(0f, Math.min(2159f, curY + plan.totalCountsY * trueGain));
            estGain = CursorWarpPlanner.updateGainEstimate(
                    estGain, plan.totalCountsX, plan.totalCountsY,
                    beforeX, beforeY, curX, curY, 3840, 2160);
        }

        assertTrue("4K low-gain closed loop must converge; final=(" + curX + "," + curY + ")",
                CursorWarpPlanner.isWithinTolerance(curX, curY, targetX, targetY));
    }

    @Test
    public void closedLoopIgnoresClampedAxisWhenUpdatingGain() {
        // X slammed into 0 (clamped), Y moved freely by 200px for 100 counts -> gain must reflect Y = 2.0
        float updated = CursorWarpPlanner.updateGainEstimate(
                1.0f, -500, 100,
                300f, 100f,
                0f, 300f,
                1920, 1080);
        assertEquals(2.0f, updated, 0.05f);
    }

    @Test
    public void instantEdgeEntryBurstSeparates1DSlamFromLinearPerpendicularMove() {
        // From Android's default center spawn (960, 540) to LEFT entry (10, 900) on 1920x1080
        List<CursorWarpPlanner.DeltaPacket> burst = CursorWarpPlanner.planInstantEdgeEntryBurst(
                BridgeProtocol.MOUSE_ENTRY_EDGE_LEFT, 960f, 540f, 10f, 900f, 1920, 1080, 1.0f);
        assertFalse(burst.isEmpty());
        for (CursorWarpPlanner.DeltaPacket p : burst) {
            if (Math.abs(p.dx) > CursorWarpPlanner.LINEAR_CHUNK_COUNTS) {
                assertEquals("High-speed 1D X slam must not carry perpendicular Y velocity", 0, p.dy);
            }
        }
        float x = 960f;
        float y = 540f;
        for (CursorWarpPlanner.DeltaPacket p : burst) {
            x = Math.max(0f, Math.min(1919f, x + p.dx));
            y = Math.max(0f, Math.min(1079f, y + p.dy));
        }
        assertEquals(10f, x, 1.0f);
        assertEquals(900f, y, 2.0f);

        // Unknown starting position (NaN) still lands cleanly at RIGHT entry (1909, 300)
        List<CursorWarpPlanner.DeltaPacket> unknownBurst = CursorWarpPlanner.planInstantEdgeEntryBurst(
                BridgeProtocol.MOUSE_ENTRY_EDGE_RIGHT, Float.NaN, Float.NaN, 1909f, 300f, 1920, 1080, 1.0f);
        assertFalse(unknownBurst.isEmpty());
        x = 960f;
        y = 540f;
        for (CursorWarpPlanner.DeltaPacket p : unknownBurst) {
            x = Math.max(0f, Math.min(1919f, x + p.dx));
            y = Math.max(0f, Math.min(1079f, y + p.dy));
        }
        assertEquals(1909f, x, 1.0f);
        assertEquals(300f, y, 2.0f);
    }
}
